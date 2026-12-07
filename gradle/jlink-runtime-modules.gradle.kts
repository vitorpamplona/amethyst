// The JDK-module check shared by the modules that ship a jlinked runtime (`:cli`'s amy,
// `:desktopApp`). Apply it from the module's build script and take the function from `extra`:
//
//     apply(from = rootProject.file("gradle/jlink-runtime-modules.gradle.kts"))
//     @Suppress("UNCHECKED_CAST")
//     val missingRuntimeModules = extra["missingRuntimeModules"] as (String, File, Iterable<File>, File) -> Map<String, Set<String>>
//
// jlink cannot tell that a non-modular jar needs a module it was not given, so a gap only shows
// when the shipped app reaches the missing class, as a NoClassDefFoundError: amy v1.18.0 without
// java.management, the desktop app v1.22.0 without java.net.http (#5052). Each module runs this
// from a task before it packages. jdeps reads bytecode, so a module loaded by name or as a service
// stays the module's own list to get right.

import java.io.File
import java.lang.module.ModuleFinder
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * [jar] itself, or, when it has a module-info.class, a copy in [dir] without it. The copy keeps
 * only what jdeps reads, the classes and the manifest (which marks a jar multi-release): the
 * desktop app's Tor jar is 62 MB of native binaries.
 */
fun withoutModuleInfo(
    jar: File,
    dir: File,
): File {
    ZipFile(jar).use { zip ->
        if (zip.entries().asSequence().none { it.name.endsWith("module-info.class") }) return jar
        check(dir.mkdirs()) { "Could not create $dir" }
        val copy = File(dir, jar.name)
        ZipOutputStream(copy.outputStream()).use { out ->
            // Some merged jars hold an entry name twice; a zip stream refuses the second.
            val written = HashSet<String>()
            for (entry in zip.entries()) {
                val name = entry.name
                val read = (name.endsWith(".class") && !name.endsWith("module-info.class")) || name == "META-INF/MANIFEST.MF"
                if (!read || !written.add(name)) continue
                out.putNextEntry(ZipEntry(name))
                zip.getInputStream(entry).use { it.copyTo(out) }
                out.closeEntry()
            }
        }
        return copy
    }
}

/**
 * The JDK modules (`java.*`, `jdk.*`) that the jars among [classpath] use and the jlinked
 * [runtimeImage] lacks, each with the names of the jars that use it. [jdeps] is that tool's path;
 * [scratch] is emptied and holds copies of the jars it has to rewrite.
 */
fun missingRuntimeModules(
    jdeps: String,
    runtimeImage: File,
    classpath: Iterable<File>,
    scratch: File,
): Map<String, Set<String>> {
    // Every jlinked image has a release file: MODULES="java.base java.desktop …", JAVA_VERSION="25.0.1".
    val release = File(runtimeImage, "release").readLines().associate { it.substringBefore('=') to it.substringAfter('=').trim('"') }
    val present = release.getValue("MODULES").split(' ').toSet()
    // "25.0.1", or "26-ea" on an early-access JDK: --multi-release wants the feature number alone.
    val javaFeature = release.getValue("JAVA_VERSION").takeWhile(Char::isDigit)

    // jdeps resolves a jar with a module-info (okhttp3, commons-imaging) as a module and fails on
    // the first `requires` it cannot find, and a module path doesn't help because many of the other
    // jars have no valid automatic module name. The apps run everything from the class path anyway,
    // so analyse copies without module-info: then one jdeps run over all of them works, instead of
    // one JVM per jar. Each copy gets a directory: two jars on a class path can share a file name.
    check(!scratch.exists() || scratch.deleteRecursively()) { "Could not clear $scratch" }
    val analysed = classpath.filter { it.extension == "jar" }.mapIndexed { i, jar -> withoutModuleInfo(jar, File(scratch, "$i")) }
    // Only dependencies on the JDK's own packages: left to resolve every jar against every other,
    // jdeps took 100 s over the desktop app's jars instead of 3. The JDK's packages lie under
    // java, javax, jdk, sun, but also org.w3c, org.xml, …: the prefixes come from its modules.
    val jdkPackages =
        ModuleFinder.ofSystem().findAll()
            .flatMap { it.descriptor().packages() }
            .map { it.split('.').take(2).joinToString(".") }
            .toSortedSet()
            .joinToString("|", "^(", ")\\..*") { Regex.escape(it) }
    val process =
        ProcessBuilder(listOf(jdeps, "-s", "--ignore-missing-deps", "--multi-release", javaFeature, "-e", jdkPackages) + analysed.map { it.absolutePath })
            .redirectErrorStream(true)
            .start()
    val lines = process.inputStream.bufferedReader().readLines()
    if (process.waitFor() != 0) throw GradleException("jdeps failed:\n" + lines.joinToString("\n"))

    // `-s` prints one `<jar> -> <module>` line per module each jar uses.
    val missing = sortedMapOf<String, MutableSet<String>>()
    for (line in lines) {
        val jar = line.substringBefore("->", "").trim()
        val module = line.substringAfter("->", "").trim()
        if ((module.startsWith("java.") || module.startsWith("jdk.")) && module !in present) {
            missing.getOrPut(module) { sortedSetOf() }.add(jar)
        }
    }
    return missing
}

extra["missingRuntimeModules"] = ::missingRuntimeModules
