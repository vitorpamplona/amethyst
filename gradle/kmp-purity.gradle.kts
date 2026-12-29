// iOS purity gate shared by every KMP module that targets Apple
// (`:commons`, `:commonsUI`, `:iosApp`). Apply it from the module's build
// script with
//
//     apply(from = rootProject.file("gradle/kmp-purity.gradle.kts"))
//
// It registers `verifyKmpPurity` (wired into `check`) which fails when an
// iOS-targeted source set references a JVM-only API, or declares a back-ticked
// name with a character Kotlin/Native rejects (a test name with a comma: the
// JVM compiles it, the iOS test compile does not, and only the macOS jobs
// compile the iOS tests). `verifyKmpPurity` is the fast Linux pre-check that
// runs in the lint job and the pre-push hook; the macOS iOS compile job is the
// authoritative one. Keeping the pattern table in one file means a new
// forbidden API lands in every module at once instead of drifting per copy.
// vitorpamplona/quartz keeps a copy for :quartz: make a change in both.

val verifyKmpPurity = tasks.register("verifyKmpPurity") {
    group = "verification"
    description = "Fails if iOS-targeted source sets import JVM-only deps or declare a name Kotlin/Native rejects."
    // Every source set that feeds an Apple target. Modules that don't have a
    // given directory are skipped by the exists() filter, so the list is the
    // union across modules (e.g. only :commonsUI has skikoMain today).
    val checkedDirs =
        listOf(
            "src/commonMain", "src/commonTest",
            "src/nonJvmMain", "src/nonJvmTest",
            "src/nonWebMain", "src/nonWebTest", "src/wasmJsMain",
            "src/appleMain", "src/appleTest",
            "src/nativeMain", "src/nativeTest",
            "src/iosMain", "src/iosTest",
            "src/skikoMain", "src/skikoTest",
            "src/iosArm64Main", "src/iosArm64Test",
            "src/iosSimulatorArm64Main", "src/iosSimulatorArm64Test",
            "src/linuxMain", "src/linuxTest",
            "src/linuxX64Main", "src/linuxX64Test",
            "src/macosMain", "src/macosTest",
            "src/macosArm64Main", "src/macosArm64Test",
        ).map { layout.projectDirectory.dir(it).asFile }
            .filter { it.exists() }
    // The ones the browser compiles too: kotlinx.coroutines has no Dispatchers.IO or runBlocking there.
    val webDirs =
        listOf("src/commonMain", "src/nonJvmMain", "src/skikoMain", "src/wasmJsMain")
            .map { layout.projectDirectory.dir(it).asFile }
            .toSet()
    inputs.files(checkedDirs)
    doLast {
        // Each pattern is paired with a short hint so the failure message
        // points at the canonical KMP replacement.
        val forbidden =
            listOf(
                "com.fasterxml.jackson" to "Jackson is JVM-only — use kotlinx.serialization",
                "okhttp3" to "OkHttp is JVM-only — wrap behind expect/actual or use Ktor on iOS",
                "System.currentTimeMillis" to "use TimeUtils.now()",
                "Thread.sleep" to "use kotlinx.coroutines.delay or platform-specific actual",
                "java.util.UUID" to "use kotlin.uuid.Uuid",
                "kotlin.jvm.Synchronized" to "use a KMP lock primitive (KmpLock.withLock {} in commons)",
                // The bare call, not just the annotation: `synchronized(lock) {}` resolves
                // from kotlin-stdlib-jvm with no import, so it compiles on Android/JVM and
                // only fails at the iOS compile step. Catch it here instead.
                "synchronized(" to "`synchronized` is JVM-only — use a KMP lock primitive (KmpLock.withLock {} in commons)",
                "kotlin.jvm.Volatile" to "use kotlin.concurrent.Volatile",
            )
        val forbiddenOnWeb =
            listOf(
                "import kotlinx.coroutines.IO" to "missing in the browser — import commons' util.IO (nestsClient's in nestsClient)",
                "import kotlinx.coroutines.runBlocking" to "a browser can't block — use a suspend function or LaunchedEffect",
            )
        // Kotlin/Native's "Name contains illegal characters": FirNativeIdentifierChecker.invalidChars,
        // Kotlin 2.4.21. Only a back-ticked name can hold one.
        val nativeInvalidNameChars =
            setOf(
                '.', ';', ',', '(', ')', '[', ']', '{', '}', '/', '<', '>',
                ':', '\\', '$', '&', '~', '*', '?', '#', '|', '§', '%', '@',
            )
        // Misses on purpose: an extension receiver or type parameters before the name,
        // a name on the line after its keyword, and back-ticked properties, parameters
        // and enum entries. A string literal or trailing comment that looks like such a
        // declaration is flagged too.
        val backTickedDeclaration = Regex("""\b(?:fun|class|object|interface)\s+`([^`]+)`""")
        val apiOffenders = mutableListOf<String>()
        val nameOffenders = mutableListOf<String>()
        checkedDirs.forEach { dir ->
            val patterns = if (dir in webDirs) forbidden + forbiddenOnWeb else forbidden
            dir
                .walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .forEach { file ->
                    file.readLines().forEachIndexed { idx, line ->
                        val trimmed = line.trimStart()
                        // Skip KDoc / line-comment lines — those legitimately
                        // mention forbidden names (migration notes, doc refs).
                        if (trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("/*")) {
                            return@forEachIndexed
                        }
                        // Built only for an offender: relativeTo() on every line doubled the task's time.
                        fun where() = "${file.relativeTo(rootDir)}:${idx + 1}"
                        patterns.firstOrNull { (pattern, _) -> line.contains(pattern) }?.let { (hit, hint) ->
                            apiOffenders += "${where()}: '$hit' — $hint"
                        }
                        // Last rule, as it returns early. Most lines hold no back-tick: skip the regex for them.
                        if ('`' !in line) return@forEachIndexed
                        val name = backTickedDeclaration.find(line)?.groupValues?.get(1) ?: return@forEachIndexed
                        val bad = name.filter { it in nativeInvalidNameChars }.toSet()
                        if (bad.isNotEmpty()) {
                            nameOffenders += "${where()}: `$name` holds ${bad.joinToString(" ") { "'$it'" }} — reword the name"
                        }
                    }
                }
        }
        val sections =
            listOf(
                "iOS-targeted source sets must not reference JVM-only APIs. " +
                    "Move the offending code to jvmAndroid/ or behind an expect/actual:" to apiOffenders,
                "Kotlin/Native rejects these characters in a declaration's name, though the JVM " +
                    "accepts most of them, so the iOS compile fails. Reword the name without them:" to nameOffenders,
            ).filter { (_, lines) -> lines.isNotEmpty() }
                .map { (header, lines) -> lines.joinToString("\n  ", prefix = "$header\n  ") }
        if (sections.isNotEmpty()) throw GradleException(sections.joinToString("\n"))
    }
}

tasks.named("check").configure { dependsOn(verifyKmpPurity) }
