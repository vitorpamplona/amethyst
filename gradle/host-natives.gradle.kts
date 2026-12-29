// The native libraries of a release image that runs on one platform only, the one that builds it.
// Apply it from the module's build script and take the functions from `extra`:
//
//     apply(from = rootProject.file("gradle/host-natives.gradle.kts"))
//     @Suppress("UNCHECKED_CAST")
//     val keepHostNatives = extra["keepHostNatives"] as (File) -> Long
//     @Suppress("UNCHECKED_CAST")
//     val unpackHostNatives = extra["unpackHostNatives"] as (File, File, List<String>) -> Unit
//
// Never for a bundle without its own Java (amy-*-jvm.tar.gz), which runs on every platform.

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

val nativeFile = Regex(""".*\.(so|dylib|jnilib|dll|a)""")

/** The folders libraries name after a platform: linux-x86-64, osx_arm64, win32-aarch64, darwin, … */
val platformFolder = Regex("(linux|darwin|osx|macos|win32|windows|mingw|freebsd|openbsd|sunos|aix)([-_].+)?")

/** This machine's names among them. Gradle's own JVM is the one the image gets, x64 on Windows arm64 too. */
val hostFolder: Regex =
    run {
        val os = System.getProperty("os.name").lowercase()
        val names =
            when {
                os.startsWith("linux") -> "linux"
                os.startsWith("mac") -> "darwin|osx|macos"
                os.startsWith("windows") -> "win32|windows|mingw"
                else -> error("no release image for $os")
            }
        val cpu = if (System.getProperty("os.arch") in setOf("aarch64", "arm64")) "aarch64|arm64" else "x86-64|x86_64|x64|amd64"
        // A folder without a CPU holds one file for all of them (secp256k1's "darwin").
        Regex("($names)([-_]($cpu))?")
    }

fun isForeign(entry: String): Boolean {
    if (!nativeFile.matches(entry)) return false
    val folder = entry.split('/').dropLast(1).lastOrNull(platformFolder::matches) ?: return false
    return !hostFolder.matches(folder)
}

/**
 * Drops the other platforms' libraries from the jars in [lib], and a jar that held nothing else; returns
 * the bytes saved. A native file in no folder named after a platform stays.
 */
fun keepHostNatives(lib: File): Long {
    var saved = 0L
    for (jar in lib.listFiles { f -> f.extension == "jar" }.orEmpty()) {
        val before = jar.length()
        val copy = File(lib, "${jar.name}.tmp")
        val empty =
            ZipFile(jar).use { zip ->
                val entries = zip.entries().toList()
                if (entries.none { isForeign(it.name) }) return@use null
                val kept = entries.filterNot { isForeign(it.name) }
                check(kept.none { it.name.matches(Regex("META-INF/.*\\.SF")) }) { "${jar.name} is signed, so its libraries cannot be dropped" }
                ZipOutputStream(copy.outputStream()).use { out ->
                    for (entry in kept) {
                        out.putNextEntry(ZipEntry(entry.name).apply { time = entry.time })
                        zip.getInputStream(entry).use { it.copyTo(out) }
                        out.closeEntry()
                    }
                }
                kept.none { !it.isDirectory && !it.name.startsWith("META-INF/") }
            } ?: continue
        check(jar.delete() && (if (empty) copy.delete() else copy.renameTo(jar))) { "Could not replace $jar" }
        saved += before - (if (empty) 0 else jar.length())
    }
    return saved
}

/** Copies this platform's build of each library in [names] (without "lib" and the extension) out of the jars in [lib] into [folder]. */
fun unpackHostNatives(
    lib: File,
    folder: File,
    names: List<String>,
) {
    check((!folder.exists() || folder.deleteRecursively()) && folder.mkdirs()) { "Could not make an empty $folder" }
    val files = names.associateBy { System.mapLibraryName(it) }
    val missing = names.toMutableSet()
    for (jar in lib.listFiles { f -> f.extension == "jar" }.orEmpty()) {
        ZipFile(jar).use { zip ->
            for (entry in zip.entries()) {
                val file = entry.name.substringAfterLast('/')
                val name = files[file] ?: continue
                if (isForeign(entry.name)) continue
                check(missing.remove(name)) { "two builds of $name for this platform, the second in ${jar.name}: ${entry.name}" }
                val target = File(folder, file)
                zip.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
                check(target.length() > 0 && target.setExecutable(true, false)) { "Could not unpack $target" }
            }
        }
    }
    check(missing.isEmpty()) { "The jars in $lib hold no build of $missing for this platform" }
}

extra["keepHostNatives"] = ::keepHostNatives
extra["unpackHostNatives"] = ::unpackHostNatives
