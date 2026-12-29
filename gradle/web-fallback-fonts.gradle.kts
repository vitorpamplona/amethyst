// The fonts Compose draws emoji and other scripts with on the web, served by our own site.
//
// The canvas has no system fonts, so Compose downloads a slice of Noto whenever a text needs one it
// has none for. Its list is compiled into the Compose UI library and points at Google's servers,
// which would tell Google the address of every reader. `downloadFallbackFonts` puts the same files
// beside the app instead (about 24 MB; a page loads only the slices it needs), and WebMain.kt points
// Compose there. Each file is checked against webApp/fallback-fonts.sha256, which also stops the
// build when a Compose upgrade changed the list: run `:webApp:updateFallbackFonts` then.

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Semaphore
import java.util.zip.ZipFile

abstract class FallbackFonts : DefaultTask() {
    /** The Compose UI library, whose compiled strings name the fonts. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val composeUi: ConfigurableFileCollection

    @get:Internal
    abstract val lockFile: RegularFileProperty

    /** The font's path on the server to its SHA-256. */
    protected fun locked(): Map<String, String> =
        lockFile
            .get()
            .asFile
            .readLines()
            .filter { it.isNotBlank() }
            .associate { it.substringAfter("  ") to it.substringBefore("  ") }

    protected fun namedByCompose(): Set<String> {
        val library = composeUi.files.singleOrNull { it.name.startsWith("ui-wasm-js-") } ?: throw GradleException("Found no ui-wasm-js library in ${composeUi.files.map { it.name }}")
        val strings = ZipFile(library).use { zip -> zip.getInputStream(zip.getEntry("default/ir/strings.knt")).readBytes() }
        val names = FONT.findAll(String(strings, Charsets.ISO_8859_1)).mapTo(sortedSetOf()) { it.value }
        if (names.isEmpty()) throw GradleException("${library.name} names no fallback fonts any more: gradle/web-fallback-fonts.gradle.kts needs a new way to list them")
        return names
    }

    protected fun download(names: Collection<String>): Map<String, ByteArray> {
        // Through the proxy of the JVM's system properties, when it has one.
        val client =
            HttpClient
                .newBuilder()
                .connectTimeout(Duration.ofSeconds(30))
                .build()
        val atOnce = Semaphore(16)

        fun get(
            name: String,
            triesLeft: Int,
        ): CompletableFuture<ByteArray> =
            client
                .sendAsync(HttpRequest.newBuilder(URI(SERVER + name)).timeout(Duration.ofSeconds(60)).build(), HttpResponse.BodyHandlers.ofByteArray())
                .thenApply { if (it.statusCode() == 200) it.body() else throw GradleException("$SERVER$name answered ${it.statusCode()}") }
                .exceptionallyCompose { if (triesLeft > 0) get(name, triesLeft - 1) else CompletableFuture.failedFuture(it) }

        return names
            .map { name ->
                atOnce.acquire()
                name to get(name, triesLeft = 3).whenComplete { _, _ -> atOnce.release() }
            }.associate { (name, font) -> name to font.join() }
    }

    protected fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private companion object {
        const val SERVER = "https://fonts.gstatic.com/s/"
        val FONT = Regex("noto[a-z0-9]+/v[0-9]+/[A-Za-z0-9_.-]+(?:ttf|otf|woff2)")
    }
}

abstract class DownloadFallbackFonts : FallbackFonts() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    val lock: Provider<RegularFile> get() = lockFile

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val license: RegularFileProperty

    /** A resource folder: the fonts are in `fallback-fonts/` under it. */
    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun run() {
        val hashes = locked()
        val named = namedByCompose()
        if (named != hashes.keys) {
            throw GradleException(
                "This version of Compose uses other fallback fonts than webApp/fallback-fonts.sha256 lists " +
                    "(${(named - hashes.keys).size} new, ${(hashes.keys - named).size} gone). Run :webApp:updateFallbackFonts and commit the file.",
            )
        }
        val folder = outputDir.get().asFile.resolve("fallback-fonts")
        val missing =
            hashes.filterNot { (name, hash) ->
                val file = folder.resolve(name)
                file.exists() && sha256(file.readBytes()) == hash
            }
        download(missing.keys).forEach { (name, bytes) ->
            if (sha256(bytes) != hashes[name]) throw GradleException("$name is not the font webApp/fallback-fonts.sha256 expects")
            val file = folder.resolve(name)
            file.parentFile.mkdirs()
            file.writeBytes(bytes)
        }
        folder.walkBottomUp().filter { it.isFile && it.relativeTo(folder).invariantSeparatorsPath !in hashes }.forEach { if (!it.delete()) throw GradleException("Could not delete $it") }
        license.get().asFile.copyTo(folder.resolve("LICENSE.txt"), overwrite = true)
    }
}

abstract class UpdateFallbackFonts : FallbackFonts() {
    @TaskAction
    fun run() {
        val fonts = download(namedByCompose())
        lockFile.get().asFile.writeText(fonts.toSortedMap().map { (name, bytes) -> "${sha256(bytes)}  $name\n" }.joinToString(""))
    }
}

// Only that one library: the rest of the classpath would build the shared modules first.
val composeUiLibrary =
    configurations.named("wasmJsCompileClasspath").map { classpath ->
        classpath.incoming
            .artifactView { componentFilter { it is ModuleComponentIdentifier && it.group == "org.jetbrains.compose.ui" } }
            .files
            .filter { it.name.startsWith("ui-wasm-js-") }
    }

tasks.register<DownloadFallbackFonts>("downloadFallbackFonts") {
    group = "build"
    description = "Downloads the fonts for emoji and other scripts that the site serves"
    composeUi.from(composeUiLibrary)
    lockFile.set(layout.projectDirectory.file("fallback-fonts.sha256"))
    license.set(layout.projectDirectory.file("fallback-fonts-LICENSE.txt"))
    outputDir.set(layout.buildDirectory.dir("fallbackFonts"))
}

tasks.register<UpdateFallbackFonts>("updateFallbackFonts") {
    group = "build"
    description = "Writes the fonts this version of Compose uses to fallback-fonts.sha256"
    composeUi.from(composeUiLibrary)
    lockFile.set(layout.projectDirectory.file("fallback-fonts.sha256"))
}
