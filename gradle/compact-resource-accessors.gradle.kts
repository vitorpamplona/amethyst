// Compact Compose resource accessors, applied from commonsUI/build.gradle.kts with
//
//     apply(from = rootProject.file("gradle/compact-resource-accessors.gradle.kts"))
//
// Compose's `generateResourceAccessorsForCommonMain` writes one `by lazy` block per resource, and
// each block builds every locale's `ResourceItem` in code: `Res.string.*` came to 11k accessors and
// 119 MB of machine code in the iOS release binary. Compose has no option to emit them otherwise,
// so this adds a last action to that task that rewrites the keyed types (strings, plurals, string
// arrays) in place: each accessor becomes a getter that calls one shared function, and the data
// moves into text tables that `CompactResourceTable` (commonsUI commonMain) decodes on first use.
// Drawables and fonts (a few dozen) stay as Compose wrote them.
//
// The same file names and `_collect…Resources` functions remain, so Compose's collector tasks and
// `Res.all…Resources` still work, and every call site (`Res.string.x`) is unchanged.
//
// Safety:
// - The parser accepts only the exact shape Compose 1.13 emits, line by line; anything else (a
//   Compose upgrade that changes it) fails the build with the file and line.
// - Compose's original files are kept in build/generated/compose/compactResourceAccessors/original,
//   and commonsUI's CompactResourceAccessorsTest (jvmTest) checks every resource the compact code
//   builds against them, textually: ids, keys, qualifiers, paths, offsets and sizes.
// - `@ResourceContentHash` is dropped. It has BINARY retention and only Compose Hot Reload reads
//   it, to reset changed `lazy` accessors; gradle.properties disables Hot Reload, and the compact
//   accessors have no `lazy` delegate for it to reset.

val accessorsTaskName = "generateResourceAccessorsForCommonMain"
val compactAccessorsDir = layout.buildDirectory.dir("generated/compose/resourceGenerator/kotlin/commonMainResourceAccessors")
val originalAccessorsDir = layout.buildDirectory.dir("generated/compose/compactResourceAccessors/original")

tasks.matching { it.name == accessorsTaskName }.configureEach {
    // Locals, so the action captures only these files and not the build script.
    val codeDir = compactAccessorsDir.get().asFile
    val originalDir = originalAccessorsDir.get().asFile
    outputs.dir(originalDir).withPropertyName("originalAccessors")
    doLast { CompactResourceAccessors.rewrite(codeDir, originalDir) }
}

tasks.withType<Test>().matching { it.name == "jvmTest" }.configureEach {
    val originalDir = originalAccessorsDir.get().asFile
    dependsOn(accessorsTaskName)
    inputs
        .dir(originalDir)
        .withPropertyName("originalAccessors")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("compose.originalAccessors", originalDir.absolutePath)
}

object CompactResourceAccessors {
    /** Characters per string literal: ASCII only, so under the JVM's 65535-byte constant limit. */
    private const val CHUNK_SIZE = 60_000

    /** Must match `CompactResourceTable.DIGITS`. */
    private const val DIGITS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz-_"

    private class Type(
        val filePrefix: String,
        val accessor: String,
        val className: String,
        val typeName: String,
    )

    // The resource types with a key, whose accessors hold one item per locale. Compose's
    // `ResourceType`: accessorName, class, typeName.
    private val types =
        listOf(
            Type("String", "string", "StringResource", "string"),
            Type("Plurals", "plurals", "PluralStringResource", "plurals"),
            Type("Array", "array", "StringArrayResource", "string-array"),
        )

    private class Item(
        val qualifiers: String,
        val path: String,
        val offset: Long,
        val size: Long,
    )

    private class Accessor(
        val visibility: String,
        val name: String,
        val items: List<Item>,
    )

    private class Chunk(
        val file: File,
        val index: Int,
        val packageName: String,
        val moduleDir: String,
        val resClass: String,
        val collector: String,
        val accessors: List<Accessor>,
    )

    private val hashLine = Regex("""@delegate:ResourceContentHash\(-?[0-9_]+\)""")
    private val itemLine = Regex("""        ResourceItem\(setOf\(((?:[A-Za-z]+Qualifier(?:\("[A-Za-z0-9]*"\)|\.[A-Z]+), )*)\), "\$\{MD\}([^"\\$]+)", (-?[0-9]+), (-?[0-9]+)\),""")
    private val identifier = Regex("[A-Za-z_][A-Za-z0-9_]*")

    fun rewrite(
        codeDir: File,
        originalDir: File,
    ) {
        if (!codeDir.isDirectory) throw GradleException("Compose resource accessors not found in $codeDir: did Compose move them?")
        if (originalDir.exists() && !originalDir.deleteRecursively()) throw GradleException("Could not clean $originalDir")
        codeDir.copyRecursively(originalDir)

        val files = codeDir.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") }.toList()
        for (type in types) {
            val chunkName = Regex("${type.filePrefix}([0-9]+)\\.([A-Za-z0-9]+)\\.kt")
            val chunks =
                files
                    .mapNotNull { file -> chunkName.matchEntire(file.name)?.let { file to it } }
                    .map { (file, match) -> parse(file, type, match.groupValues[1].toInt(), match.groupValues[2]) }
                    .sortedBy { it.index }
            if (chunks.isEmpty()) continue
            if (chunks.map { it.index } != chunks.indices.toList()) {
                throw GradleException("Unexpected ${type.filePrefix} accessor files in $codeDir: ${chunks.map { it.file.name }}")
            }
            write(type, chunks)
        }
    }

    private fun parse(
        file: File,
        type: Type,
        index: Int,
        sourceSet: String,
    ): Chunk {
        val text = file.readText()
        if (!text.endsWith("}\n")) fail(file, 0, "the file does not end with the collector function")
        val lines = text.removeSuffix("\n").split("\n")
        var at = 0

        fun line(): String = lines.getOrNull(at) ?: fail(file, at, "the file ends early")

        fun expect(regex: Regex): MatchResult = regex.matchEntire(line())?.also { at++ } ?: fail(file, at, "expected /${regex.pattern}/, found: ${line()}")

        fun expectLine(exact: String) {
            if (line() != exact) fail(file, at, "expected `$exact`, found: ${line()}")
            at++
        }

        expectLine("@file:OptIn(InternalResourceApi::class)")
        expectLine("")
        val packageName = expect(Regex("package ([a-z0-9_.]+)")).groupValues[1]
        expectLine("")
        while (line().startsWith("import ")) {
            expect(Regex("import (kotlin|kotlin\\.collections|org\\.jetbrains\\.compose\\.resources)\\.[A-Za-z]+"))
        }
        expectLine("")
        val moduleDir = expect(Regex("private const val MD: String = \"([^\"\\\\$]*)\"")).groupValues[1]
        expectLine("")

        val accessors = mutableListOf<Accessor>()
        var resClass: String? = null
        // KotlinPoet wraps a declaration past 100 columns at any space, continuing with 4 spaces.
        val declaration = Regex("(public|internal) val ([A-Za-z_][A-Za-z0-9_]*)\\.${type.accessor}\\.([A-Za-z_][A-Za-z0-9_]*): ${type.className} by lazy \\{")
        val continuation = Regex("    [^ ].*")
        while (line() != "@InternalResourceApi") {
            if (hashLine.matches(line())) at++
            val start = at
            var joined = line()
            at++
            while (!joined.endsWith("lazy {") && continuation.matches(line())) {
                joined += " " + line().trim()
                at++
            }
            val decl = declaration.matchEntire(joined) ?: fail(file, start, "expected /${declaration.pattern}/, found: $joined")
            val name = decl.groupValues[3]
            if (resClass != null && resClass != decl.groupValues[2]) fail(file, at - 1, "a second Res class name")
            resClass = decl.groupValues[2]
            expectLine("      ${type.className}(\"${type.typeName}:$name\", \"$name\", setOf(")
            val items = mutableListOf<Item>()
            while (line() != "      ))") {
                val item = expect(itemLine)
                items += Item(item.groupValues[1], item.groupValues[2], item.groupValues[3].toLong(), item.groupValues[4].toLong())
            }
            at++
            expectLine("    }")
            expectLine("")
            if (items.isEmpty()) fail(file, at, "$name has no items")
            accessors += Accessor(decl.groupValues[1], name, items)
        }
        if (resClass == null) fail(file, at, "no accessors")

        at++
        val collector = "_collect${sourceSet.replaceFirstChar { it.uppercase() }}${type.filePrefix}${index}Resources"
        expectLine("internal fun $collector(map: MutableMap<String, ${type.className}>) {")
        for (accessor in accessors) {
            expectLine("  map.put(\"${accessor.name}\", $resClass.${type.accessor}.${accessor.name})")
        }
        expectLine("}")
        if (at != lines.size) fail(file, at, "unexpected text after the collector function")

        return Chunk(file, index, packageName, moduleDir, resClass, collector, accessors)
    }

    private fun fail(
        file: File,
        line: Int,
        message: String,
    ): Nothing =
        throw GradleException(
            "Compose's resource accessors changed shape, so gradle/compact-resource-accessors.gradle.kts cannot " +
                "compact them: ${file.name}:${line + 1}: $message",
        )

    private fun width(max: Long): Int {
        var width = 1
        var limit = 64L
        while (max >= limit) {
            width++
            limit *= 64
        }
        return width
    }

    private fun StringBuilder.number(
        value: Long,
        width: Int,
    ) {
        require(value >= 0)
        val digits = CharArray(width)
        var rest = value
        for (i in width - 1 downTo 0) {
            digits[i] = DIGITS[(rest % 64).toInt()]
            rest /= 64
        }
        check(rest == 0L)
        append(digits)
    }

    private fun literals(text: String): String =
        text.chunked(CHUNK_SIZE).ifEmpty { listOf("") }.joinToString(",\n") { "    \"$it\"" }

    private fun write(
        type: Type,
        chunks: List<Chunk>,
    ) {
        val first = chunks.first()
        if (chunks.any { it.packageName != first.packageName || it.moduleDir != first.moduleDir || it.resClass != first.resClass }) {
            throw GradleException("${type.filePrefix} accessor files disagree on package, Res class or module directory")
        }
        val accessors = chunks.flatMap { it.accessors }
        accessors.forEach { if (!identifier.matches(it.name)) throw GradleException("Unexpected resource name ${it.name}") }

        // Distinct (qualifiers, path) pairs, and the distinct lists of them resources use.
        val variants = LinkedHashMap<Pair<String, String>, Int>()
        val variantSets = LinkedHashMap<List<Int>, Int>()
        val resourceSets =
            accessors.map { accessor ->
                val set = accessor.items.map { variants.getOrPut(it.qualifiers to it.path) { variants.size } }
                variantSets.getOrPut(set) { variantSets.size }
            }

        val totalItems = accessors.sumOf { it.items.size }.toLong()
        val totalKeys = accessors.sumOf { it.name.length }.toLong()
        val setWidth = width(variantSets.size.toLong())
        val itemStartWidth = width(totalItems)
        val keyStartWidth = width(totalKeys)
        val offsetWidth = width(accessors.maxOf { a -> a.items.maxOf { it.offset + 1 } })
        val sizeWidth = width(accessors.maxOf { a -> a.items.maxOf { it.size + 1 } })

        val index = StringBuilder()
        val items = StringBuilder()
        val keys = StringBuilder()
        var itemStart = 0L
        accessors.forEachIndexed { i, accessor ->
            index.number(resourceSets[i].toLong(), setWidth)
            index.number(itemStart, itemStartWidth)
            index.number(keys.length.toLong(), keyStartWidth)
            keys.append(accessor.name)
            for (item in accessor.items) {
                if (item.offset < -1 || item.size < -1) throw GradleException("Negative offset or size in ${accessor.name}")
                items.number(item.offset + 1, offsetWidth)
                items.number(item.size + 1, sizeWidth)
            }
            itemStart += accessor.items.size
        }
        // The end marker: where the last resource's items and key end.
        index.number(0, setWidth)
        index.number(itemStart, itemStartWidth)
        index.number(keys.length.toLong(), keyStartWidth)

        val compact = "_compact${type.filePrefix}"
        var globalIndex = 0
        for (chunk in chunks) {
            val qualifierClasses =
                if (chunk.index == 0) {
                    variants.keys
                        .flatMap { (qualifiers, _) -> Regex("([A-Za-z]+Qualifier)").findAll(qualifiers).map { it.groupValues[1] } }
                        .plus("Qualifier")
                        .toSortedSet()
                } else {
                    sortedSetOf()
                }
            val imports =
                (listOf("kotlin.OptIn", "kotlin.String", "kotlin.collections.MutableMap") +
                    (qualifierClasses + "InternalResourceApi" + type.className).sorted().map { "org.jetbrains.compose.resources.$it" })
                    .joinToString("\n") { "import $it" }

            val out = StringBuilder()
            out.append("@file:OptIn(InternalResourceApi::class)\n\n")
            out.append("package ${chunk.packageName}\n\n")
            out.append("$imports\n\n")
            out.append("// Compacted from Compose's generated accessors by gradle/compact-resource-accessors.gradle.kts;\n")
            out.append("// Compose's own version of this file is in build/generated/compose/compactResourceAccessors/original.\n\n")
            if (chunk.index == 0) {
                out.append("private const val MD: String = \"${chunk.moduleDir}\"\n\n")
                out.append("private val TABLE: CompactResourceTable =\n")
                out.append("  CompactResourceTable(\n")
                out.append("    variantQualifiers = arrayOf<Set<Qualifier>>(\n")
                variants.keys.forEach { (qualifiers, _) -> out.append("      setOf($qualifiers),\n") }
                out.append("    ),\n")
                out.append("    variantPaths = arrayOf(\n")
                variants.keys.forEach { (_, path) -> out.append("      \"\${MD}$path\",\n") }
                out.append("    ),\n")
                out.append("    variantSets = arrayOf(\n")
                variantSets.keys.forEach { set -> out.append("      intArrayOf(${set.joinToString(", ")}),\n") }
                out.append("    ),\n")
                out.append("    index = arrayOf(\n${literals(index.toString())},\n    ),\n")
                out.append("    items = arrayOf(\n${literals(items.toString())},\n    ),\n")
                out.append("    keys = arrayOf(\n${literals(keys.toString())},\n    ),\n")
                out.append("    chunkSize = $CHUNK_SIZE,\n")
                out.append("    setWidth = $setWidth,\n")
                out.append("    itemStartWidth = $itemStartWidth,\n")
                out.append("    keyStartWidth = $keyStartWidth,\n")
                out.append("    offsetWidth = $offsetWidth,\n")
                out.append("    sizeWidth = $sizeWidth,\n")
                out.append("  )\n\n")
                out.append("private val CACHE: Array<${type.className}?> = arrayOfNulls(${accessors.size})\n\n")
                out.append("internal fun $compact(index: Int): ${type.className} =\n")
                out.append("  CACHE[index] ?: TABLE.key(index).let { key ->\n")
                out.append("    ${type.className}(\"${type.typeName}:\" + key, key, TABLE.items(index))\n")
                out.append("  }.also { CACHE[index] = it }\n\n")
            }
            val from = globalIndex
            for (accessor in chunk.accessors) {
                out.append("${accessor.visibility} val ${chunk.resClass}.${type.accessor}.${accessor.name}: ${type.className}\n")
                out.append("  get() = $compact(${globalIndex++})\n\n")
            }
            out.append("@InternalResourceApi\n")
            out.append("internal fun ${chunk.collector}(map: MutableMap<String, ${type.className}>) {\n")
            out.append("  for (index in $from until $globalIndex) {\n")
            out.append("    val resource = $compact(index)\n")
            out.append("    map.put(resource.key, resource)\n")
            out.append("  }\n")
            out.append("}\n")
            chunk.file.writeText(out.toString())
        }
    }
}
