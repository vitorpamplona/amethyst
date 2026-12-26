import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJLinkTask
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask
import org.jetbrains.compose.desktop.application.tasks.AbstractJvmToolOperationTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.DataInputStream
import java.net.URI
import java.nio.file.FileSystems
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.jetbrainsKotlinJvm)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.jetbrainsComposeCompiler)
    alias(libs.plugins.serialization)
}

// RPM rejects dashes in version strings — replace with tilde (~) which RPM uses
// for prerelease ordering: 1.08.0~rc1 < 1.08.0 per RPM version comparison rules.
val appVersion: String = project.version.toString()

sourceSets {
    main {
        kotlin.srcDir("src/jvmMain/kotlin")
        // The off-screen Chromium browser subclasses JCEF's package-private base class, so it is Java.
        java.srcDir("src/jvmMain/java")
        resources.srcDir("src/jvmMain/resources")
    }
    test {
        kotlin.srcDir("src/jvmTest/kotlin")
        resources.srcDir("src/jvmTest/resources")
    }
}

// Compiled by the JDK Gradle runs on (JDK 25, BUILDING.md), as Java 21 bytecode like the other
// modules. The packages bundle that JDK; a toolchain would make CI install a second JDK just to
// compile.
java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}
tasks.withType<JavaCompile>().configureEach { options.release.set(21) }

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
        // Desktop start-up: lambdas, SAM conversions and string templates as compiled classes, not
        // invokedynamic call sites the JVM spins a class for on first use (~6k in a desktop start,
        // and the JIT time they drew starved the UI). Android's D8 already turns them into
        // classes. desktopApp/plans/2026-11-07-desktop-startup-performance.md
        freeCompilerArgs.addAll("-Xlambdas=class", "-Xsam-conversions=class", "-Xstring-concat=inline")
    }
}

// apksig reads APKs for `amy releases publish` (commons' ApkInspector); the desktop app never
// runs that, so it does not ship it. compose-rules.pro tells ProGuard not to look for it.
configurations.configureEach {
    exclude(group = "com.android.tools.build", module = "apksig")
}

// On Linux the app runs our fork of Skiko (vitorpamplona/skiko, Apache-2.0): Skiko without a graphics
// card draws the whole window again for every frame, and the fork only what changed. The code compiles
// against JetBrains'. desktopApp/plans/2026-12-25-skiko-partial-repaint.md
val useSkikoFork =
    System.getProperty("os.name") == "Linux" &&
        (providers.gradleProperty("skikoForkDir").isPresent || providers.gradleProperty("amethyst.skikoFork").orNull.toBoolean())
if (useSkikoFork) {
    val runtime = if (System.getProperty("os.arch") == "aarch64") libs.skikoFork.runtime.linux.arm64 else libs.skikoFork.runtime.linux.x64
    configurations.matching { it.name == "runtimeClasspath" || it.name == "testRuntimeClasspath" }.configureEach {
        resolutionStrategy.dependencySubstitution {
            // The classes and the native library call each other, so they only ever change together.
            substitute(module("org.jetbrains.skiko:skiko-awt")).using(module(libs.skikoFork.awt.get().toString()))
            substitute(module("org.jetbrains.skiko:skiko-awt-runtime-all")).using(module(runtime.get().toString()))
        }
    }
    // Both architectures' libraries, so that a build on either puts both in gradle/magpie.lock.
    val skikoForkModules =
        configurations.create("skikoForkModules") {
            isCanBeConsumed = false
            isTransitive = false
        }
    if (!providers.gradleProperty("skikoForkDir").isPresent) {
        dependencies.add(skikoForkModules.name, libs.skikoFork.runtime.linux.x64)
        dependencies.add(skikoForkModules.name, libs.skikoFork.runtime.linux.arm64)
    }
    val verifySkikoFork =
        tasks.register("verifySkikoFork") {
            description = "Fails when Compose moved to another Skiko version than our fork is based on."
            val fork = libs.versions.skikoFork.get()
            val compiled = configurations.compileClasspath.flatMap { it.incoming.resolutionResult.rootComponent }
            val both = skikoForkModules.incoming.resolutionResult.rootComponent
            val running = configurations.runtimeClasspath.flatMap { it.incoming.resolutionResult.rootComponent }
            doLast {
                fun modules(root: ResolvedComponentResult): Set<ModuleVersionIdentifier> {
                    val seen = mutableSetOf(root)
                    val queue = ArrayDeque(listOf(root))
                    while (queue.isNotEmpty()) {
                        queue.removeFirst().dependencies.filterIsInstance<ResolvedDependencyResult>().forEach {
                            if (seen.add(it.selected)) queue += it.selected
                        }
                    }
                    return seen.mapNotNull { it.moduleVersion }.toSet()
                }
                val official = modules(compiled.get()).singleOrNull { it.group == "org.jetbrains.skiko" && it.name == "skiko-awt" }
                check(official != null && fork.startsWith("${official.version}-")) {
                    "Compose uses Skiko ${official?.version}, but our fork (skikoFork in gradle/libs.versions.toml) is $fork. " +
                        "Release the fork for that version (its amethyst/README.md), or set amethyst.skikoFork=false in " +
                        "gradle.properties to run JetBrains' Skiko."
                }
                val unresolved = both.get().dependencies.filterIsInstance<UnresolvedDependencyResult>()
                check(unresolved.isEmpty()) { "Skiko fork $fork lacks an architecture: $unresolved" }
                val left = modules(running.get()).filter { it.group == "org.jetbrains.skiko" && it.name.startsWith("skiko-awt") }
                check(left.isEmpty()) { "The app would run JetBrains' Skiko beside our fork: $left" }
            }
        }
    tasks.named("classes") { dependsOn(verifySkikoFork) }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(libs.jetbrains.compose.material3)
    implementation(libs.jetbrains.compose.components.resources)

    // Quartz Nostr library (will use JVM target)
    implementation(libs.quartz)
    implementation(libs.cordn)
    // The secp256k1 JNI binding this app ships, declared here rather than taken from quartz so a
    // fix in its native libraries ships without a quartz release (gradle/libs.versions.toml).
    runtimeOnly(libs.secp256k1.kmp.jni.jvm)
    // The account post-quantum seed store the app module hands to commons is marmot-kmp's type.
    implementation(libs.marmot)

    // Commons library (headless) + its Compose UI half
    implementation(project(":commons"))
    implementation(project(":commonsUI"))
    // The coding-agent and device screens (and, through `api`, their headless half and clients).
    implementation(project(":codingAgentsUI"))
    // quic-kmp's QuicLog, which the app routes into Quartz's Log (QuicLogBridge).
    implementation(libs.quic)

    // The shared preference files (DataStore), as commons opens them
    implementation(libs.androidx.datastore.preferences)

    // Lifecycle ViewModel (needed to access ViewModel supertype from commons)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    // Coroutines
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.swing)

    // Networking
    implementation(libs.okhttp)
    implementation(libs.okhttpCoroutines)

    // JSON
    implementation(libs.kotlinx.serialization.json)

    // Image loading (Coil3 — explicit because commons uses implementation, not api)
    implementation(libs.coil.compose)
    implementation(libs.coil.okhttp)
    implementation(libs.coil.svg)

    // Video / audio playback — MIT, OS-native backends (MF / AVFoundation / GStreamer)
    // composemediaplayer 0.10.0 leaks kotlinx-coroutines-test as a *runtime* dependency
    // in its published POM. That jar ships a META-INF/services registration for
    // kotlinx.coroutines.CoroutineExceptionHandler -> ExceptionCollectorAsService; the
    // release ProGuard pass strips the (unreferenced) provider class but keeps the
    // services file, so the packaged dmg crashes at startup with a
    // ServiceConfigurationError the first time the coroutine exception handler loads.
    // It is test-only code that must never be on the production classpath — exclude it.
    implementation(libs.composemediaplayer) {
        exclude(group = "org.jetbrains.kotlinx", module = "kotlinx-coroutines-test")
    }
    // Audio-only playback (music, podcasts, voice notes) — MIT, same author; plays through Rodio
    // (nucleus.rodio, MIT) on every desktop OS. The video engine above needs a video track on
    // macOS and Windows and fails every audio file there. Its slf4j-simple would compete with
    // slf4j-nop below and print the library's logs, so it is left out.
    implementation(libs.composemediaplayer.audio) {
        exclude(group = "org.slf4j", module = "slf4j-simple")
    }

    // System tray icon (the NIP-46 signer keeps running with the window closed) — MIT, same author,
    // now published under dev.nucleusframework (the io.github.kdroidfilter coordinates stopped at
    // 1.3.3), with its MIT nucleus dependencies. Native trays: Win32 on Windows, an NSStatusItem on
    // macOS, StatusNotifierItem over D-Bus on Linux (the system's libsystemd, LGPL-2.1, and its
    // theme detector's libdbus-1, AFL-2.1 or GPL-2.0+, both loaded at runtime, not bundled).
    implementation(libs.composenativetray)
    // Its native loader, called directly to check the tray library loads before hiding the window.
    implementation(libs.nucleus.core.runtime)

    // Thumbnail extraction — JCodec (pure-Java H.264). LGPL FFmpeg subprocess
    // for non-H.264 / HLS fallback is invoked via plain ProcessBuilder; no
    // wrapper library needed (see VideoThumbnailCache.runFfmpegToImage).
    implementation(libs.jcodec)
    implementation(libs.jcodec.javase)

    // EXIF stripping (lossless)
    implementation(libs.commons.imaging)

    // Collections
    implementation(libs.kotlinx.collections.immutable)
    implementation(libs.androidx.collection)

    // SLF4J no-op — silence "No SLF4J providers" warnings from transitive deps
    implementation(libs.slf4j.nop)

    // Reads the X server's resources (Xft.dpi) for the fractional scale AWT ignores on X11.
    // Already shipped (nestsClient's Opus bindings); declared so desktopApp can compile against it.
    implementation(libs.jna)

    // Chromium for napplets (NIP-5D): the sandboxed web view the shared shell and shim run in. The
    // native bundle is downloaded into the data dir the first time a napplet opens, not shipped.
    implementation(libs.jcefmaven)

    // Hunspell spell checking for the composers where the OS has no checker (Linux) or it fails.
    // Lucene's pure-Java port; Apache-2.0, and its only dependency is lucene-core (Apache-2.0).
    implementation(libs.lucene.analysis.common)

    // QR code generation (ZXing core)
    implementation(libs.zxing)

    // Testing
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockk)
    testImplementation(libs.okhttp)

    // Compose UI testing (createComposeRule / onNodeWithText / etc.)
    testImplementation(libs.jetbrains.compose.ui.test.junit4)
    // Stands in for the account and navigation a dock panel is handed (Apache-2.0; test only).
    testImplementation(libs.mockk)
}

// The per-user class archive of a package without a trained AOT cache (BUILDING.md, "Startup
// archives"): the JVM writes it at the exit of a start that found none (the first, and the first
// after an update) and maps it on the next ones. Packages are built on the OS they
// ship for, and their launcher expands the variable (JDK 25 and later; an older one would pass it on
// as it is). The app creates the folder (StartupArchive), which the JVM can't. The name carries the
// version because the JVM only rewrites a missing archive, not one whose jars changed (checked on
// JDK 21 and 25): an update then starts on a new file, and the app deletes the old one.
val perUserArchive =
    when {
        System.getProperty("os.name").startsWith("Mac") -> "\$HOME/Library/Caches/Amethyst/startup-$appVersion.jsa"
        System.getProperty("os.name").startsWith("Windows") -> "\$LOCALAPPDATA/Amethyst/startup-$appVersion.jsa"
        else -> "\$HOME/.cache/amethyst-desktop/startup-$appVersion.jsa"
    }
val perUserArchiveArgs =
    if (JavaVersion.current().isCompatibleWith(JavaVersion.VERSION_25)) {
        listOf("-XX:+AutoCreateSharedArchive", "-XX:SharedArchiveFile=$perUserArchive", "-Damethyst.startupArchive=$perUserArchive")
    } else {
        emptyList()
    }

// Previews another OS's look on this machine: `./gradlew :desktopApp:run -Damethyst.platform=MACOS
// -Damethyst.appearance=light`; `-Damethyst.login=npub1...` opens logged in with that key and
// `-Damethyst.signup=Name` signs up a new account, `-Damethyst.videoTimeline=true` logs each video's
// start step by step (VideoTimeline). Only the dev `run` gets them, never a packaged app.
// Added at execution: the Compose plugin sets the task's jvmArgs after this script configures it.
tasks.withType<JavaExec>().matching { it.name == "run" }.configureEach {
    val overrides =
        listOf(
            "amethyst.platform",
            "amethyst.appearance",
            "amethyst.accent",
            "amethyst.login",
            "amethyst.signup",
            "amethyst.videoTimeline",
            // Draws the windows off screen, for agents and the device panel (OffscreenHost); also AMETHYST_OFFSCREEN=1.
            "amethyst.offscreen",
            // The source checkouts the assistant may read (AmethystSourceCheckout); found on their own when run from one.
            "amethyst.sourceDir",
            "amethyst.quartzSourceDir",
            // ScrollBenchmark: `-Damethyst.scrollBench=<dir>` scrolls the feed, writes frame
            // timings to <dir> and exits (tools/desktop-run/scroll-bench.sh).
            "amethyst.scrollBench",
            "amethyst.scrollBench.waitSeconds",
            "amethyst.scrollBench.notches",
            "amethyst.scrollBench.intervalMs",
            "amethyst.scrollBench.at",
            "amethyst.scrollBench.measure",
            "amethyst.scrollBench.screen",
        )
    val dockIcon = project.file("src/jvmMain/resources/icon.icns")
    val videoPlayerDir = layout.buildDirectory.dir("macVideoPlayer")
    // AppCDS: the JVM keeps the classes a run loaded in this archive and maps them on the next start
    // instead of loading and verifying them again. It cut the window's first frame from ~3.3 s to
    // ~0.9 s and the settled home feed from ~5.6 s to ~3.4 s (desktopApp/plans/2026-11-07-desktop-startup-performance.md). A
    // rebuilt jar invalidates it; the JVM then runs without it and writes a new one when it exits.
    val cdsArchive = layout.buildDirectory.file("appcds/run.jsa")
    dependsOn("buildMacVideoPlayer")
    doFirst {
        // Nothing expands $HOME outside a package's launcher; the dev run keeps its own archive.
        setJvmArgs(jvmArgs.orEmpty().filterNot { it in perUserArchiveArgs })
        overrides.forEach { key -> System.getProperty(key)?.let { jvmArgs("-D$key=$it") } }
        // AutoCreateSharedArchive came with Java 19: an older JVM would refuse to start on it.
        if (javaVersion.isCompatibleWith(JavaVersion.VERSION_19)) {
            val cdsDir = cdsArchive.get().asFile.parentFile
            check(cdsDir.isDirectory || cdsDir.mkdirs()) { "Could not create $cdsDir" }
            jvmArgs("-XX:+AutoCreateSharedArchive", "-XX:SharedArchiveFile=${cdsArchive.get().asFile.absolutePath}")
        }
        // macOS: names the Dock's entry for the plain JVM `run` starts (the packaged app takes its
        // name from its Info.plist). The app switcher still says "java": it reads the name of the
        // bundle the binary sits in, and the JDK's java is its own bundle.
        if (System.getProperty("os.name").startsWith("Mac")) {
            jvmArgs("-Xdock:name=Amethyst", "-Xdock:icon=${dockIcon.absolutePath}")
            // The video player without the audio tap (see native/macos-video-player), from where it
            // is built: $APPDIR means nothing outside a package. Added last, so this one wins.
            jvmArgs("-Djava.library.path=${videoPlayerDir.get().asFile.absolutePath}")
        }
    }
}

// --- macOS video player without the audio tap (see native/macos-video-player/README.md) ---
// ComposeMediaPlayer's own native player crashes in its audio tap; this builds the vendored source
// with the tap removed, and the app's resources carry it. macOS only: Windows and Linux play
// through other engines, without that tap.
abstract class BuildMacVideoPlayer
    @Inject
    constructor(
        private val exec: ExecOperations,
    ) : DefaultTask() {
        @get:InputDirectory
        @get:PathSensitive(PathSensitivity.RELATIVE)
        abstract val sources: DirectoryProperty

        // The ComposeMediaPlayer version the app depends on: the vendored source must be that one's.
        @get:Input
        abstract val libraryVersion: Property<String>

        @get:Input
        abstract val jdkHome: Property<String>

        @get:OutputDirectory
        abstract val output: DirectoryProperty

        @TaskAction
        fun build() {
            val dir = sources.get().asFile
            val vendored = File(dir, "VERSION").readText().trim()
            check(vendored == libraryVersion.get()) {
                "native/macos-video-player is ComposeMediaPlayer $vendored, the app depends on ${libraryVersion.get()}: " +
                    "update it or drop it (see its README)"
            }
            val out = output.get().asFile.apply { mkdirs() }
            val target = "arm64-apple-macosx14.0"
            val bridge = File(temporaryDir, "jni_bridge.o")
            val jdk = jdkHome.get()
            exec.exec {
                commandLine(
                    "clang", "-c", "-arch", "arm64", "-target", target,
                    "-I$jdk/include", "-I$jdk/include/darwin",
                    File(dir, "jni_bridge.c").path, "-o", bridge.path,
                )
            }
            exec.exec {
                commandLine(
                    "swiftc", "-emit-library", "-module-name", "NativeVideoPlayer", "-target", target,
                    "-o", File(out, "libNativeVideoPlayer.dylib").path,
                    File(dir, "NativeVideoPlayer.swift").path, bridge.path,
                    "-O", "-whole-module-optimization",
                )
            }
        }
    }

val isMacHost = System.getProperty("os.name").startsWith("Mac")

val buildMacVideoPlayer =
    tasks.register<BuildMacVideoPlayer>("buildMacVideoPlayer") {
        sources.set(layout.projectDirectory.dir("native/macos-video-player"))
        libraryVersion.set(libs.versions.composemediaplayer.get())
        jdkHome.set(System.getProperty("java.home"))
        output.set(layout.buildDirectory.dir("macVideoPlayer"))
        onlyIf { isMacHost }
    }

// The app's resources, plus the player built above under macos/ (the folder Compose adds on macOS).
val syncAppResources =
    tasks.register<Sync>("syncAppResources") {
        from(layout.projectDirectory.dir("src/jvmMain/appResources"))
        if (isMacHost) {
            from(buildMacVideoPlayer.flatMap { it.output }) { into("macos") }
        }
        into(layout.buildDirectory.dir("appResources"))
    }

// X11LockKeysTest reads the same JDK package the app does.
if (System.getProperty("os.name") == "Linux") {
    tasks.withType<Test>().configureEach { jvmArgs("--add-opens=java.desktop/sun.awt.X11=ALL-UNNAMED") }
}

tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(syncAppResources) }

compose.desktop {
    application {
        mainClass = "com.vitorpamplona.amethyst.desktop.app.AmethystDesktopKt"
        jvmArgs += "--add-opens=java.base/java.nio=ALL-UNNAMED"
        // Lets the app name its X11 windows "Amethyst" (WM_CLASS), which the Linux desktop entries
        // declare as StartupWMClass. A no-op on macOS and Windows, and on native Wayland, where
        // WaylandDisplay names the window through its app_id instead.
        jvmArgs += "--add-opens=java.desktop/sun.awt.X11=ALL-UNNAMED"
        // Lets the app ask a Wayland compositor whether it draws the window's title bar
        // (WaylandDisplay.preferServerSideDecorations), and read the touchscreen, which the runtime
        // doesn't (WaylandTouch, through members that are not public: hence opens). Only the JetBrains Runtime has the package,
        // and a JDK without it warns at every start, so only builds on JBR (the JDK Gradle runs on,
        // which is the one the packages bundle) get it.
        if (File(System.getProperty("java.home"), "lib/libawt_wlawt.so").isFile) {
            jvmArgs += "--add-opens=java.desktop/sun.awt.wl=ALL-UNNAMED"
        }

        // Chromium (JCEF) for napplets reads the AWT peer of the window it draws into: sun.awt
        // everywhere, sun.lwawt on macOS (packages are built on the OS they ship for).
        jvmArgs += "--add-exports=java.desktop/sun.awt=ALL-UNNAMED"
        if (System.getProperty("os.name").startsWith("Mac")) {
            jvmArgs += "--add-exports=java.desktop/sun.lwawt=ALL-UNNAMED"
            jvmArgs += "--add-exports=java.desktop/sun.lwawt.macosx=ALL-UNNAMED"
        }

        jvmArgs += "-Xmx2g"
        // Skiko's FrameWatcher calls System.gc() every 30 s while frames draw; with G1 that is a
        // stop-the-world full collection, measured at 117-373 ms on the UI thread, sometimes
        // inside a scroll. This makes the explicit call start a concurrent cycle instead.
        jvmArgs += "-XX:+ExplicitGCInvokesConcurrent"

        // Start all of the compiler's threads right away, so that CompilerThreads finds those that are
        // to give way to the app.
        if (System.getProperty("os.name") == "Linux") jvmArgs += "-XX:-UseDynamicNumberOfCompilerThreads"

        // What our Skiko can do (useSkikoFork): repaint only what changed where the pixels go through the
        // CPU, and use the graphics card on Wayland (WaylandDisplay.kt). To turn them off in a package:
        // _JAVA_OPTIONS=-Dskiko.rendering.software.partialRepaint=false and SKIKO_RENDER_API=SOFTWARE
        if (useSkikoFork) {
            jvmArgs += "-Dskiko.rendering.software.partialRepaint=true"
            jvmArgs += "-Damethyst.skiko.waylandGpu=true"
        }

        // JDK 24 and later warn at every start, and will refuse in a later release, when a class
        // path library loads native code (JNA, secp256k1, Skiko, SQLite) or calls sun.misc.Unsafe's
        // memory methods (DataStore's protobuf). Both are the libraries' own design, so the app
        // allows them. The packages and `run` use the JDK Gradle runs on; JDK 21 has no
        // --sun-misc-unsafe-memory-access.
        if (JavaVersion.current().isCompatibleWith(JavaVersion.VERSION_24)) {
            jvmArgs += "--enable-native-access=ALL-UNNAMED"
            jvmArgs += "--sun-misc-unsafe-memory-access=allow"
        }

        // The per-user class archive (see perUserArchive). trainReleaseAotCache swaps it for the
        // trained AOT cache in the images it trains.
        jvmArgs += perUserArchiveArgs

        // The shared app reads its version from here (there is no BuildConfig on desktop).
        jvmArgs += "-Damethyst.version=$appVersion"

        // ComposeMediaPlayer loads its native player from java.library.path before the one in its
        // jar: point it at the resources, which carry the build without the audio tap. Only the
        // macOS package (each package is built on its own OS); the dev run overrides it below.
        if (isMacHost) jvmArgs += "-Djava.library.path=\$APPDIR/resources"

        // Forward overrides from the gradle invocation to the launched app's JVM, so
        // `./gradlew :desktopApp:run -Damethyst.dataDir=/tmp/amy` keeps a test profile apart, and
        // `-Damethyst.agentsDir` its coding-agent workstreams (tools/desktop-run passes both).
        listOf("amethyst.dataDir", "amethyst.agentsDir", "amethyst.debug", "amethyst.update.devCheck", "amethyst.update.pretendVersion").forEach { key ->
            System.getProperty(key)?.let { jvmArgs += "-D$key=$it" }
        }

        nativeDistributions {
            appResourcesRootDir.set(syncAppResources.map { project.layout.buildDirectory.dir("appResources").get() })
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb, TargetFormat.Rpm)
            // The packaged app's jlinked runtime has only these modules; `:desktopApp:run` uses the
            // full JDK, so a missing one shows only in the package, as a NoClassDefFoundError
            // (#5052). verifyRuntimeModules (below) fails packaging when the jars use one the list
            // lacks; a module loaded by name or as a service it cannot see.
            modules(
                "java.instrument",   // Runtime instrumentation (agent/profiler hooks)
                "java.management",   // java.lang.management (ScrollBenchmark's GC and thread counters)
                "java.net.http",     // HttpClient (coding-agent proxies, device drivers)
                "java.prefs",        // java.util.prefs (desktop persistence)
                "java.sql",          // JDBC metadata (Jackson, SQLite driver)
                "jdk.net",           // dbus-java's unix sockets (Linux keyring): peer credentials
                "jdk.security.auth", // JAAS authentication callbacks
                "jdk.unsupported",   // sun.misc.Unsafe (secp256k1-kmp-jni-jvm, JNA)
                "jdk.localedata",    // CLDR data for the shared app's date and number formatters
                "jdk.httpserver",    // Loopback relay that streams Tor-routed video through OkHttp
            )

            packageName = "Amethyst"
            packageVersion = appVersion
            description = "Nostr client for desktop"
            vendor = "Amethyst Contributors"

            macOS {
                bundleID = "com.vitorpamplona.amethyst.desktop"
                iconFile.set(project.file("src/jvmMain/resources/icon.icns"))

                // LaunchServices hands a clicked nostr:/amethyst: link to the running app as an
                // AWT OpenURIEvent (DesktopDeepLinks.installMacOsOpenUriHandler) — but only for
                // schemes the packaged Info.plist declares here.
                infoPlist {
                    extraKeysRawXml = """
                        <key>CFBundleURLTypes</key>
                        <array>
                            <dict>
                                <key>CFBundleURLName</key>
                                <string>Nostr</string>
                                <key>CFBundleURLSchemes</key>
                                <array>
                                    <string>nostr</string>
                                    <string>amethyst</string>
                                    <!-- NIP-46: an app's offer to pair with Amethyst's signer. -->
                                    <string>nostrconnect</string>
                                </array>
                            </dict>
                        </array>
                    """.trimIndent()
                }

                // --- Developer ID code signing + notarization ---
                // Required for Homebrew's main cask (unsigned casks rejected after
                // 2026-09-01) and to clear macOS Gatekeeper without the right-click
                // dance. Gated on the signing-identity env var so local dev builds
                // and PR CI keep producing plain UNSIGNED DMGs exactly as before —
                // signing only kicks in when the release workflow exports these
                // (which it does only when the Apple secrets are present):
                //
                //   AMETHYST_MAC_SIGN_IDENTITY  "Developer ID Application: NAME (TEAMID)"
                //   AMETHYST_NOTARY_APPLE_ID    Apple ID email of the notary account
                //   AMETHYST_NOTARY_PASSWORD    app-specific password for that Apple ID
                //   AMETHYST_NOTARY_TEAM_ID     10-char Apple Developer Team ID
                //
                // The Developer ID Application certificate must already be in the
                // build host's keychain (CI imports it from a base64 .p12 secret).
                // Compose ships default hardened-runtime entitlements that permit
                // the JVM's JIT, so no custom entitlements file is needed.
                val macSignIdentity = System.getenv("AMETHYST_MAC_SIGN_IDENTITY")
                if (!macSignIdentity.isNullOrBlank()) {
                    signing {
                        sign.set(true)
                        identity.set(macSignIdentity)
                        // Compose's MacSigner maps the identity to a certificate via
                        // `security find-certificate`, which doesn't reliably resolve
                        // the CI-imported cert through the keychain search list (fails
                        // with "Could not find certificate ... in keychain []"). When
                        // the workflow exports the throwaway keychain path, point the
                        // lookup straight at it. Empty/unset on local builds — Compose
                        // then falls back to the default search list as before.
                        System.getenv("AMETHYST_MAC_SIGN_KEYCHAIN")
                            ?.takeIf { it.isNotBlank() }
                            ?.let { keychain.set(it) }
                    }
                    notarization {
                        appleID.set(System.getenv("AMETHYST_NOTARY_APPLE_ID"))
                        password.set(System.getenv("AMETHYST_NOTARY_PASSWORD"))
                        teamID.set(System.getenv("AMETHYST_NOTARY_TEAM_ID"))
                    }
                }
            }

            windows {
                iconFile.set(project.file("src/jvmMain/resources/icon.ico"))
                menuGroup = "Amethyst"
                upgradeUuid = "A1B2C3D4-E5F6-7890-ABCD-EF1234567890"
                // AUMID persistence for Windows Toast notifications — without a
                // Start Menu shortcut the AUMID isn't registered and toasts
                // disappear from Windows Settings → Notifications after reboot.
                menu = true
                shortcut = true
            }

            linux {
                iconFile.set(project.file("src/jvmMain/resources/icon.png"))
                // Asks jpackage for the desktop entry. Compose 1.13 builds the .deb and .rpm from the
                // app image (--app-image), and JDK 25's jpackage then writes no entry unless told to:
                // the release .deb came out without one and scripts/fix-deb-desktop-entry.sh failed.
                shortcut = true
                menuGroup = "Network"
                appCategory = "Network"
                debMaintainer = "vitor@vitorpamplona.com"
                // SPDX compound expression. Bundled components:
                //   MIT                  — Amethyst + kdroidFilter ComposeMediaPlayer
                //   LGPL-2.1-or-later    — FFmpeg (LGPL build, bundled per OS for thumbnail fallback) +
                //                          GStreamer (Linux runtime dep, system-installed)
                //   BSD-2-Clause         — JCodec
                //   Apache-2.0           — Jaffree + many transitive Java libraries
                rpmLicenseType = "MIT AND LGPL-2.1-or-later AND BSD-2-Clause AND Apache-2.0"
                // RPM version: replace dashes with tilde (1.08.0~rc1 < 1.08.0 per RPM ordering).
                rpmPackageVersion = appVersion.replace("-", "~")
            }
        }

        // Compose Multiplatform 1.11.0 wired ProGuard 7.7.0 into the release
        // build. The Android (mobile) module already solved the same class of
        // problems with `-dontobfuscate` plus global `-keepnames` / `-keep enum`
        // rules (see `amethyst/proguard-rules.pro`). We mirror that strategy in
        // `compose-rules.pro` so the desktop release survives JNI callbacks
        // (secp256k1-kmp, sqlite-bundled, jkeychain, kdroidFilter native)
        // and reflection-heavy libraries (Jackson, JNA) without renaming.
        //
        // Shrink and optimize stay ON. One ProGuard optimize sub-pass is
        // disabled in `compose-rules.pro` to avoid a generated okio bridge
        // whose declared return type the JVM verifier rejects (R8 doesn't hit
        // this — it generates bridges differently from ProGuard).
        buildTypes.release.proguard {
            version.set("7.9.1") // Kotlin 2.3 metadata support
            configurationFiles.from(project.file("compose-rules.pro"))
            // No maxHeapSize: Compose 1.13.0 passes it as "-Xmx:<size>", which no JVM accepts, so
            // ProGuard could not start at all. The release workflow gives the macOS leg's ProGuard
            // its heap through JAVA_TOOL_OPTIONS instead (create-release.yml).
        }
    }
}

// --- The packaged runtime ---
//
// jlink and jpackage run from the JDK Gradle runs on, and the runtime image bundles that JDK. Linux
// packages must be built on the JetBrains Runtime: only its AWT draws natively on Wayland
// (WLToolkit, lib/libawt_wlawt.so; see platform/WaylandDisplay.kt). CI installs it with
// actions/setup-java (`distribution: jetbrains`); a build on a stock JDK still works, X11 and
// XWayland only.
//
// Compose marks the tasks' JDK @Internal, so the build cache restored a runtime image jlinked on
// Temurin into a JetBrains Runtime build. The JDK's release file (vendor and version) keys it now.
tasks.withType<AbstractJvmToolOperationTask>().configureEach {
    inputs.property("jdkRelease", javaHome.map { File(it, "release").takeIf(File::isFile)?.readText().orEmpty() })
}
tasks.withType<AbstractJLinkTask>().configureEach {
    val jdk = javaHome
    doFirst {
        if (System.getProperty("os.name").startsWith("Linux") && !File(jdk.get(), "lib/libawt_wlawt.so").isFile) {
            logger.warn("w: ${jdk.get()} has no Wayland toolkit: this runtime draws through X11/XWayland only. Build Linux packages on the JetBrains Runtime.")
        }
    }
}

// --- The runtime's own class archive (BUILDING.md, "Startup archives") ---
//
// A JDK maps the classes of its own start from lib/server/classes.jsa instead of parsing them, and
// the JVM writes an app's class archive only on top of it. jlink makes it only with bin/java in the
// image, which Compose strips, so the runtime images shipped without one. Dumped here instead, with
// the JDK's launcher dropped into the image for the moment: the JVM and the modules it archives are
// the image's own. It is dumped with the app's module options: an app archive on top of one made
// without them makes the JVM drop its archived module graph and say so on stderr at every start.
tasks.withType<AbstractJLinkTask>().configureEach {
    val jdk = javaHome
    val image = destinationDir
    doLast {
        val moduleOptions =
            compose.desktop.application.jvmArgs.filter { arg ->
                listOf("--add-opens=", "--add-exports=", "--enable-native-access=").any(arg::startsWith)
            }
        val imageDir = image.get().asFile
        val exe = if (System.getProperty("os.name").startsWith("Windows")) "java.exe" else "java"
        val bin = File(imageDir, "bin")
        val madeBin = !bin.exists()
        check(bin.isDirectory || bin.mkdirs()) { "Could not create $bin" }
        val java = File(bin, exe)
        File(jdk.get(), "bin/$exe").copyTo(java, overwrite = true)
        check(java.setExecutable(true)) { "Could not make $java executable" }
        val output =
            try {
                val process = ProcessBuilder(listOf(java.absolutePath, "-Xshare:dump") + moduleOptions).redirectErrorStream(true).start()
                val text = process.inputStream.bufferedReader().readText()
                check(process.waitFor() == 0) { "$java -Xshare:dump failed:\n$text" }
                text
            } finally {
                check(java.delete()) { "Could not delete $java" }
                if (madeBin) check(bin.delete()) { "Could not delete $bin" }
            }
        val archive = imageDir.walkTopDown().firstOrNull { it.name == "classes.jsa" }
        check(archive != null) { "-Xshare:dump wrote no classes.jsa into $imageDir:\n$output" }
        logger.lifecycle("Runtime class archive: $archive (${archive.length() / 1024 / 1024} MB)")
    }
}

// --- The runtime's modules ---
//
// jdeps reads the app's jars and fails packaging when one needs a JDK module the image lacks
// (gradle/jlink-runtime-modules.gradle.kts, #5052). Each image is checked before the packages built
// from it: the release image before the release packages. Both check the jars before ProGuard,
// which only removes code.
apply(from = rootProject.file("gradle/jlink-runtime-modules.gradle.kts"))

@Suppress("UNCHECKED_CAST")
val missingRuntimeModules = extra["missingRuntimeModules"] as (String, File, Iterable<File>, File) -> Map<String, Set<String>>

/**
 * Modules jdeps finds that the app runs without: Lucene's SIMD path falls back to scalar code, and
 * error_prone's annotations name javax.lang.model types that nothing loads at run time.
 */
val optionalRuntimeModules = setOf("jdk.incubator.vector", "java.compiler")

/** `verifyRuntimeModules` for `createRuntimeImage`, `verifyReleaseRuntimeModules` for the release one. */
fun registerRuntimeModulesCheck(variant: String) =
    tasks.register("verify${variant}RuntimeModules") {
        group = "verification"
        description = "Fail if a jar the desktop app ships needs a JDK module create${variant}RuntimeImage leaves out."
        val runtimeImage = tasks.named<AbstractJLinkTask>("create${variant}RuntimeImage")
        val image = runtimeImage.flatMap { it.destinationDir }
        val jdk = runtimeImage.flatMap { it.javaHome }
        val jars: FileCollection = files(tasks.named("jar"), configurations.getByName("runtimeClasspath"))
        inputs.file(image.map { it.file("release") }).withPropertyName("runtimeRelease")
        inputs.files(jars).withPropertyName("jars").withNormalizer(ClasspathNormalizer::class.java)
        val marker = layout.buildDirectory.file("verify-${variant.lowercase()}runtime-modules.ok")
        outputs.file(marker)
        doLast {
            val jdeps = File(jdk.get(), if (System.getProperty("os.name").startsWith("Windows")) "bin/jdeps.exe" else "bin/jdeps").absolutePath
            val missing = missingRuntimeModules(jdeps, image.get().asFile, jars, temporaryDir) - optionalRuntimeModules
            if (missing.isNotEmpty()) {
                throw GradleException(
                    "The packaged app's runtime lacks JDK modules its jars use; add them to modules(...) in nativeDistributions:\n" +
                        missing.entries.joinToString("\n") { (module, users) -> "  $module  (used by ${users.joinToString(", ")})" },
                )
            }
            marker.get().asFile.writeText("every JDK module the desktop jars use is in the runtime\n")
        }
    }

// --- Arti, the built-in Tor ---
//
// The desktop runs Tor in-process: Arti built from tools/arti-build into one JNI library per OS
// and CPU, committed under src/jvmMain/appResources/<os>-<arch>/ (the folder Compose packages into
// that platform's app only, and that ArtiNative loads it from). A package built without its
// platform's library would be whole except for Tor, so packaging fails instead, as Android's
// verifyArtiAbis does for an ABI split without one. A dev `run` without it starts with the
// built-in Tor off (DesktopTor.hasBuiltInTor).
val composeHostOs =
    System.getProperty("os.name").let { os ->
        when {
            os.startsWith("Mac") -> "macos"
            os.startsWith("Windows") -> "windows"
            else -> "linux"
        }
    }
val composeHostArch = if (System.getProperty("os.arch") in setOf("aarch64", "arm64")) "arm64" else "x64"
val hostArtiLibrary =
    layout.projectDirectory.file("src/jvmMain/appResources/$composeHostOs-$composeHostArch/${System.mapLibraryName("arti_android")}")

val verifyDesktopArti =
    tasks.register("verifyDesktopArti") {
        group = "verification"
        description = "Fail if the package being built has no Arti library for this OS and CPU."
        val library = hostArtiLibrary.asFile
        doLast {
            if (!library.isFile) {
                throw GradleException(
                    "No Arti library for $composeHostOs-$composeHostArch at $library: the package would ship without Tor.\n" +
                        "Build it on this platform with tools/arti-build/build-arti-desktop.sh, or take it from the " +
                        "build-arti-desktop workflow's artifacts (tools/arti-build/README.md, \"Desktop\").",
                )
            }
        }
    }

val verifyRuntimeModules = registerRuntimeModulesCheck("")
val verifyReleaseRuntimeModules = registerRuntimeModulesCheck("Release")
tasks.withType<AbstractJPackageTask>().configureEach {
    dependsOn(if ("Release" in name) verifyReleaseRuntimeModules else verifyRuntimeModules)
    dependsOn(verifyDesktopArti)
}

// --- GStreamer in the .rpm (Linux) ---
//
// The media player (kdroidFilter) drives the system GStreamer from a native library it unpacks
// from its jar when the first video plays, so neither jpackage nor rpmbuild sees it and the .rpm
// required no GStreamer: on a system without it every video said "Failed to create native
// player". Neither jpackage nor the Compose DSL can add a Requires. jpackage does take its spec
// from --resource-dir when a <package>.spec is there, but the Compose task empties that directory
// right before it runs jpackage, and deletes its inputs after. So the rpm tasks finish by
// repackaging the matching app image (createDistributable's, the same content) with the
// task's own package options and a resource dir holding jpackage's template, read from the JDK it
// packages with, plus these lines. The .deb gets the same packages from
// scripts/add-deb-gstreamer-deps.sh in CI. The same resource dir also adds StartupWMClass to the
// desktop entry (scripts/fix-deb-desktop-entry.sh does that for the .deb).
//
// base: playbin, appsink, volume; good: HTTP, MP4, HLS, audio output; libav/openh264: H.264 and
// AAC decoding. The boolean forms take Fedora's or openSUSE's name; the decoders are weak
// deps, since a distribution may keep them in a separate repository.
val rpmGStreamerDeps =
    """
    Requires: (gstreamer1-plugins-base or gstreamer-plugins-base)
    Requires: (gstreamer1-plugins-good or gstreamer-plugins-good)
    Recommends: (gstreamer1-plugin-libav or gstreamer-plugins-libav)
    Recommends: gstreamer1-plugin-openh264
    """.trimIndent()

// jpackage's template sets Autoreq: 0 (rpm would otherwise require the bundled runtime's own
// sonames, which Autoprov: 0 leaves unprovided) and fills in the system libraries itself, but it can
// only name their packages on an rpm-based host. Built on Ubuntu, the .rpm required none of them
// and only got them through what the GStreamer packages happen to pull in. These are the sonames
// the launcher, the bundled runtime and skiko link (DT_NEEDED) that the package doesn't ship, the
// same set the .deb gets from dpkg-shlibdeps; soname requires resolve on both distributions.
// The arm64 skiko also links libEGL (see scripts/add-deb-libegl-dep.sh). The arch is the packaging
// host's: jpackage only packages for the machine it runs on.
val rpmLibraryDeps =
    (
        listOf(
            "libasound.so.2", "libfontconfig.so.1", "libGL.so.1", "libstdc++.so.6", "libX11.so.6",
            "libXext.so.6", "libXi.so.6", "libXrender.so.1", "libXtst.so.6",
        ) + (if (System.getProperty("os.arch") == "aarch64") listOf("libEGL.so.1") else emptyList())
    ).joinToString("\n") { "Requires: $it()(64bit)" }

// The JetBrains Runtime's Wayland toolkit: what lib/libawt_wlawt.so links, and libxkbcommon, which it
// opens with dlopen. Only a runtime that has it needs them (scripts/add-deb-wayland-deps.sh, likewise).
val rpmWaylandDeps =
    listOf("libwayland-client.so.0", "libwayland-cursor.so.0", "libxkbcommon.so.0").joinToString("\n") { "Requires: $it()(64bit)" }

// Compose lays out text with the system's fonts and throws "Could not load font" when fontconfig
// has none, which is how a minimal openSUSE install comes: fontconfig there requires no font.
// Debian's fontconfig pulls in DejaVu, so the .deb needs no such line; this asks for the same font
// by Fedora's or openSUSE's name. Not the generic font(:lang=en): zypper satisfied that with the X11
// bitmap fonts, which fontconfig doesn't list, and an alternative that generic leaves the pick to
// the solver.
val rpmFontDeps = "Requires: (dejavu-sans-fonts or dejavu-fonts)"

// jpackage's .rpm registers the menu entry from %post with `xdg-desktop-menu install` and removes
// it from %preun. On a system without /usr/share/desktop-directories (a minimal openSUSE) that
// exits 3: %post only warns, but a failed %preun aborts the erase, so the package could not be
// removed. And RPM runs the old package's %preun after the new one's %post, so every upgrade
// unregistered the entry the new version had just registered. Like the .deb
// (scripts/fix-deb-desktop-entry.sh), the spec now ships the entry as a file the package owns and
// drops those calls. Two scriptlets cover upgrades from a version that still has them:
//  - %pre creates /usr/share/desktop-directories, so the old %preun can't fail and abort the upgrade.
//  - %posttrans, which runs after the old %preun, puts the entry back where that %preun deleted it
//    (it removes the copy in the first writable of /usr/local/share and /usr/share).
fun rpmSpec(
    template: String,
    requires: String,
): String {
    fun String.edit(
        pattern: String,
        change: (String) -> String,
    ): String {
        val match = Regex(pattern, RegexOption.MULTILINE).find(this)
        checkNotNull(match) { "jpackage's spec template no longer matches /$pattern/; update rpmSpec()" }
        return replaceRange(match.range, change(match.value))
    }
    // Shell variables in the scriptlets below; `$` would otherwise start a Kotlin template.
    val entry = "${'$'}entry"
    val name = "${'$'}{entry##*/}"
    return template
        .edit("^Autoreq: 0$") { "$it\n$requires" }
        // The package must not own the system directories the filesystem package does. Built
        // without an rpm database, jpackage falls back to its own list of them, but echoes it on
        // one line, which `comm` then never matches, so the .rpm owned /opt. One per line, plus the
        // directories the menu entry goes into.
        .edit("^%define default_filesystem .*$") { "$it /usr/share /usr/share/applications" }
        .edit("^\\{ rpm -ql filesystem \\|\\| echo %\\{default_filesystem}; }") {
            "{ rpm -ql filesystem || echo %{default_filesystem} | tr ' ' '\\n'; }"
        }
        .edit("^cp -r %\\{_sourcedir}APPLICATION_DIRECTORY/\\* %\\{buildroot}APPLICATION_DIRECTORY$") {
            """
            $it
            for entry in %{buildroot}APPLICATION_DIRECTORY/lib/*.desktop; do
              install -p -D -m 644 "$entry" "%{buildroot}%{_datadir}/applications/$name"
            done
            # `cp -r` gave the jars new times; the trained AOT cache is only valid with these.
            find %{buildroot}APPLICATION_DIRECTORY/lib/app -maxdepth 1 -name '*.jar' -exec touch -d @0 {} +
            """.trimIndent()
        }.edit("^DESKTOP_COMMANDS_INSTALL\n") { "" }
        .edit("^DESKTOP_COMMANDS_UNINSTALL\n") { "" }
        .edit("^%pre\npackage_type=rpm$") { "$it\nif [ \"${'$'}1\" -gt 1 ]; then mkdir -p /usr/share/desktop-directories; fi" }
        .edit("^%clean$") {
            """
            %posttrans
            for entry in APPLICATION_DIRECTORY/lib/*.desktop; do
              [ -e "%{_datadir}/applications/$name" ] || install -p -m 644 "$entry" "%{_datadir}/applications/$name"
            done

            $it
            """.trimIndent()
        }
}

// --- The menu icon in the .deb and .rpm (Linux) ---
//
// Built from an app image with --linux-shortcut, JDK 25's jpackage ignores --icon and writes its
// default 32x32 Java icon as lib/<app name>.png, the file the desktop entry points at: the 1.22.0
// .deb and .rpm showed it in the menu and dock. It takes the icon from --resource-dir when that
// directory holds <app name>.png, so both package formats get one holding ours. The app image
// itself (the AppImage, the portable archive) is built with the right icon.
val linuxIconFile = project.file("src/jvmMain/resources/icon.png")

/** Copies the icon into [dir] under the name jpackage looks for, `<app name>.png`. */
fun copyLinuxIcon(
    dir: File,
    appName: String,
) {
    linuxIconFile.copyTo(File(dir, "$appName.png"), overwrite = true)
}

// The .deb runs jpackage from the Compose task, which passes no --resource-dir for an app-image
// package; free args reach jpackage after the task's own.
listOf("packageDeb", "packageReleaseDeb").forEach { debTask ->
    tasks.withType<AbstractJPackageTask>().matching { it.name == debTask }.configureEach {
        val iconResources = layout.buildDirectory.dir("compose/tmp/$debTask-icon-resources")
        val appName = packageName
        inputs.file(linuxIconFile)
        freeArgs.addAll(iconResources.map { listOf("--resource-dir", "\"${it.asFile.absolutePath}\"") })
        doFirst {
            val dir = iconResources.get().asFile.apply { deleteRecursively(); mkdirs() }
            copyLinuxIcon(dir, appName.get())
        }
    }
}

// What an app image already holds; jpackage refuses these next to --app-image.
val appImageOptions =
    setOf(
        "--input", "--runtime-image", "--main-jar", "--main-class", "--java-options", "--arguments",
        "--resource-dir", "--app-content", "--add-launcher", "--add-modules", "--module", "--module-path",
        "--jlink-options",
    )

listOf("packageRpm" to "main", "packageReleaseRpm" to "main-release").forEach { (rpmTask, buildType) ->
    tasks.withType<AbstractJPackageTask>().matching { it.name == rpmTask }.configureEach {
        dependsOn(if (buildType == "main") "createDistributable" else "createReleaseDistributable")
        val packagingJdk = javaHome
        val appName = packageName
        val rpmPackageName = linuxPackageName.orElse(packageName.map { it.lowercase() })
        val composeArgs = layout.buildDirectory.file("compose/tmp/$rpmTask.args.txt")
        val ourArgs = layout.buildDirectory.file("compose/tmp/$rpmTask.gstreamer.args.txt")
        val specDir = layout.buildDirectory.dir("compose/tmp/$rpmTask-rpm-resources")
        val appImages = layout.buildDirectory.dir("compose/binaries/$buildType/app")
        val skip = appImageOptions
        doLast {
            val jdk = packagingJdk.get()
            val waylandDeps = if (File(jdk, "lib/libawt_wlawt.so").isFile) listOf(rpmWaylandDeps) else emptyList()
            val deps = (listOf(rpmGStreamerDeps, rpmLibraryDeps, rpmFontDeps) + waylandDeps).joinToString("\n")
            val (template, desktopTemplate) =
                FileSystems.newFileSystem(URI.create("jrt:/"), mapOf("java.home" to jdk)).use { jrt ->
                    val resources = "/modules/jdk.jpackage/jdk/jpackage/internal/resources"
                    Files.readString(jrt.getPath("$resources/template.spec")) to
                        Files.readString(jrt.getPath("$resources/template.desktop"))
                }
            val resources = specDir.get().asFile.apply { deleteRecursively(); mkdirs() }
            File(resources, "${rpmPackageName.get()}.spec").writeText(rpmSpec(template, deps))
            // Docks and app switchers match the window's WM_CLASS ("Amethyst", set in AmethystDesktop.kt)
            // to the desktop entry's StartupWMClass, which jpackage's template lacks. jpackage takes
            // <app name>.desktop from the resource dir in its place and still fills in its fields.
            // StartupWMClass so docks match the window (AmethystDesktop.kt); MimeType + %u so
            // the desktop offers the app for nostr:/amethyst:/nostrconnect: links and passes the URI to the
            // launcher (DesktopDeepLinks.extractFromArgs). The template's DESKTOP_MIMES line becomes an
            // empty MimeType= when the app declares no file associations; it goes, so the entry holds
            // one MimeType key, ours.
            val desktopEntry =
                desktopTemplate
                    .lines()
                    .filterNot { it.trim() == "DESKTOP_MIMES" }
                    .joinToString("\n")
                    .trimEnd()
                    .replace(Regex("^Exec=(\\S.*)$", RegexOption.MULTILINE)) { "Exec=${it.groupValues[1]} %u" }
                    .plus("\nStartupWMClass=Amethyst\nMimeType=x-scheme-handler/nostr;x-scheme-handler/amethyst;x-scheme-handler/nostrconnect;\n")
            File(resources, "${appName.get()}.desktop").writeText(desktopEntry)
            // The menu icon; see "The menu icon in the .deb and .rpm" above.
            copyLinuxIcon(resources, appName.get())

            // The task's own options, one per line with quoted values, minus the app-image ones.
            val lines = composeArgs.get().asFile.readLines()
            val args = mutableListOf<String>()
            var i = 0
            while (i < lines.size) {
                val takesValue = i + 1 < lines.size && !lines[i + 1].startsWith("--")
                if (lines[i] !in skip) {
                    args += lines[i]
                    if (takesValue) args += lines[i + 1]
                }
                i += if (takesValue) 2 else 1
            }
            val appImage = appImages.get().dir(appName.get()).asFile
            check(appImage.isDirectory) { "No app image at $appImage to repackage the .rpm from" }
            args += listOf("--app-image", "\"${appImage.absolutePath}\"", "--resource-dir", "\"${resources.absolutePath}\"")

            val dest = File(args[args.indexOf("--dest") + 1].trim('"'))
            dest.listFiles { f -> f.name.endsWith(".rpm") }?.forEach { it.delete() }
            val argFile = ourArgs.get().asFile.apply { writeText(args.joinToString("\n")) }
            val process =
                ProcessBuilder(File(jdk, "bin/jpackage").absolutePath, "@${argFile.absolutePath}")
                    .redirectErrorStream(true)
                    .start()
            val output = process.inputStream.bufferedReader().readText()
            check(process.waitFor() == 0) { "jpackage could not repackage the .rpm with its dependencies:\n$output" }
            logger.lifecycle("Repackaged ${dest.listFiles { f -> f.name.endsWith(".rpm") }?.joinToString { it.name }} with its dependencies")
        }
    }
}

// --- The trained AOT cache (BUILDING.md, "Startup archives") ---
//
// An AOT cache made from a training run holds the classes a start loads, already linked, and the
// JIT's profiles of it: measured on a packaged build, the logged-in window showed in ~1.8 s against
// ~2.4 s with the per-user archive and ~8.2 s with neither. It is valid with the runtime and the jars
// it was trained on, so each OS and CPU needs its own, and wherever the app is copied as long as each
// jar keeps its size and modification time. Its jars are stamped to a fixed time first, and each
// package gives its installed jars that same time:
//  - The tarball, the AppImage and the Flatpak bundle carry the trained image's own files (OSTree
//    stores every file at time 0, and the AppImage step stamps its copy).
//  - .deb: packaged before the training; scripts/add-deb-aot-cache.sh adds the cache in release CI.
//  - .rpm: packaged from the trained image; the spec stamps the jars (rpmSpec).
//  - .dmg: packaged from the trained image, signed again; jpackage's post-image script stamps the jars.
//  - .msi: packaged from a trained copy of the image, so the portable .zip, whose unpacked times
//    depend on the tool, keeps the per-user archive. A cabinet stores local times without a zone, so
//    the installed jars would only match on a PC in the build machine's zone: the installer
//    runs the app with --stamp-jars to set them.
// scripts/check-package-aot-cache.sh proves each finished package in release CI.
//
// The cache holds no machine code. With an AOT cache, JDK 25 also stores the adapters it generated
// (AOTAdapterCaching, on by default) and loads them on any CPU without checking its features: a cache
// built on a CI runner with AVX-512 starts with all 2,473 entries under -XX:UseAVX=1. On a CPU
// that lacks the runner's instructions, 1.22.1's AppImage died with SIGILL in ~AdapterBlob, at
// start or when a call first needed a new adapter (#5069). The flags go into every run: the create
// step then stores no code, and the shipped launcher loads none from any cache. The classes and the
// JIT profiles, the part that speeds up the start, stay.
//
// Release CI runs it (under xvfb-run on Linux), logged in read-only with -Pamethyst.aotTrainingLogin (an npub;
// a default key otherwise) so the start goes through the home feed, and the run then scrolls the feed
// (ScrollBenchmark, without its measuring) and exits. -Pamethyst.aotTrainingSeconds sets how long
// the feed loads before the scroll; -Pamethyst.aotTrainingScroll=false trains the start alone, for
// -Pamethyst.aotTrainingSeconds and then an exit.
val isWindowsHost = System.getProperty("os.name").startsWith("Windows")

/** The jars' time in a trained image. A cabinet can't store a time before 1980: 2000-01-01T12:00Z. */
val trainedJarMillis = if (isWindowsHost) 946_728_000_000L else 0L

/** Where the image is trained: Compose's own app folder, or a copy of it on Windows (see above). */
val trainedAppsDir = layout.buildDirectory.dir(if (isWindowsHost) "aot-image" else "compose/binaries/main-release/app")

val trainReleaseAotCache = tasks.register("trainReleaseAotCache") {
    group = "compose desktop"
    description = "Train an AOT cache into createReleaseDistributable's image (on Linux, needs a display)."
    dependsOn("createReleaseDistributable")
    // The .deb gets the cache from scripts/add-deb-aot-cache.sh.
    mustRunAfter("packageReleaseDeb")

    val composeAppsDir = layout.buildDirectory.dir("compose/binaries/main-release/app")
    val trainedDir = trainedAppsDir
    val jarMillis = trainedJarMillis
    val onMac = isMacHost
    val onWindows = isWindowsHost
    val macIdentity = providers.environmentVariable("AMETHYST_MAC_SIGN_IDENTITY")
    val macKeychain = providers.environmentVariable("AMETHYST_MAC_SIGN_KEYCHAIN")
    val workDir = layout.buildDirectory.dir("aot-training")
    val login =
        providers.gradleProperty("amethyst.aotTrainingLogin")
            .orElse("npub1gcxzte5zlkncx26j68ez60fzkvtkm9e0vrwdcvsjakxf9mu9qewqlfnj5z")
    val seconds = providers.gradleProperty("amethyst.aotTrainingSeconds").map(String::toLong).orElse(45L)
    // The training run also scrolls the home feed (ScrollBenchmark: down, back up, down again), so
    // the cache holds the scroll path's classes and method profiles too: without them the first
    // scroll of every start ran ~9 s of JIT compilation (desktopApp/plans/2026-11-20-desktop-scroll-benchmark.md, "The AOT cache, trained on scrolling").
    val scroll = providers.gradleProperty("amethyst.aotTrainingScroll").map(String::toBoolean).orElse(true)
    val dropped = perUserArchiveArgs
    val noAotCode = listOf("-XX:+UnlockDiagnosticVMOptions", "-XX:-AOTAdapterCaching", "-XX:-AOTStubCaching")

    doLast {
        val onLinux = !onMac && !onWindows
        check(!onLinux || !System.getenv("DISPLAY").isNullOrBlank()) { "trainReleaseAotCache starts the app: run it under xvfb-run" }
        val app = File(trainedDir.get().asFile, if (onMac) "Amethyst.app" else "Amethyst")
        if (onWindows) {
            check(!app.exists() || app.deleteRecursively()) { "Could not delete $app" }
            File(composeAppsDir.get().asFile, "Amethyst").copyRecursively(app)
        }
        val appDir = File(app, if (onMac) "Contents/app" else if (onWindows) "app" else "lib/app")
        val launcher = File(app, if (onMac) "Contents/MacOS/Amethyst" else if (onWindows) "Amethyst.exe" else "bin/Amethyst")
        // Under Xvfb there is only software rendering; elsewhere the app picks what users get.
        val rendering = if (onLinux) mapOf("SKIKO_RENDER_API" to "SOFTWARE") else emptyMap()
        val cfg = File(appDir, "Amethyst.cfg")
        val cache = File(appDir, "amethyst.aot")
        val config = File(appDir, "amethyst.aotconf")
        val work = workDir.get().asFile
        check((!work.exists() || work.deleteRecursively()) && work.mkdirs()) { "Could not make an empty $work" }

        appDir.listFiles { f -> f.name.endsWith(".jar") }.orEmpty().forEach {
            check(it.setLastModified(jarMillis)) { "Could not stamp $it" }
        }
        listOf(cache, config).forEach { check(!it.exists() || it.delete()) { "Could not delete $it" } }

        // The launcher's options, without the per-user archive this image trades for the cache.
        val original = cfg.readText()
        val base = original.lines().filter(String::isNotEmpty).filterNot { line -> dropped.any { line == "java-options=$it" } }
        fun writeCfg(vararg options: String) =
            cfg.writeText((base + (noAotCode + options).map { "java-options=$it" }).joinToString("\n", postfix = "\n"))

        fun launch(
            step: String,
            env: Map<String, String>,
            timeoutSeconds: Long,
        ) {
            val log = File(work, "$step.log")
            val process =
                ProcessBuilder(launcher.absolutePath)
                    .redirectErrorStream(true)
                    .redirectOutput(log)
                    .also { it.environment().putAll(env) }
                    .start()
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                // On Windows the launcher runs the app in a child process.
                process.descendants().forEach { it.destroyForcibly() }
                process.destroyForcibly()
                error("AOT $step did not exit in $timeoutSeconds s; see $log")
            }
            check(process.exitValue() == 0) { "AOT $step exited ${process.exitValue()}:\n${log.readText().takeLast(4000)}" }
        }

        try {
            // 1. Record: a start logged in, through the home feed, then a normal exit. With scrolling,
            // the feed gets the same time to load, then the benchmark scrolls it and exits the app
            // itself; the exit timer only stops a run that hangs.
            val scrollDir = File(work, "scroll")
            val recordOptions =
                if (scroll.get()) {
                    listOf(
                        "-Damethyst.scrollBench=${scrollDir.absolutePath}",
                        "-Damethyst.scrollBench.waitSeconds=${seconds.get()}",
                        // Scroll as a user does: none of the benchmark's measuring, whose classes
                        // and call sites would otherwise go into the cache's profile.
                        "-Damethyst.scrollBench.measure=false",
                        "-Damethyst.exitAfterSeconds=${seconds.get() + 180}",
                    )
                } else {
                    listOf("-Damethyst.exitAfterSeconds=${seconds.get()}")
                }
            writeCfg(
                "-XX:AOTMode=record",
                "-XX:AOTConfiguration=\$APPDIR/amethyst.aotconf",
                "-Damethyst.dataDir=${File(work, "profile").absolutePath}",
                *recordOptions.toTypedArray(),
            )
            launch("record", mapOf("AMETHYST_LOGIN" to login.get()) + rendering, seconds.get() + 300)
            check(config.isFile) { "The training run recorded nothing: no $config" }
            if (scroll.get()) {
                // A scroll that failed still leaves a valid cache of the start: worth a warning, not a
                // failed release. The work folder is deleted below, so the warning carries the error.
                val done = File(scrollDir, "done.txt")
                val error = File(scrollDir, "error.txt")
                if (done.isFile) {
                    logger.lifecycle("AOT training scrolled the feed: ${done.readText().trim()}")
                } else {
                    val why = if (error.isFile) ":\n" + error.readLines().take(15).joinToString("\n") else " (no $done, no error.txt)"
                    logger.warn("w: the AOT training run did not scroll the feed, so the cache covers the start only$why")
                }
            }

            // 2. Create: the launcher's JVM assembles the cache and exits without starting the app.
            writeCfg("-XX:AOTMode=create", "-XX:AOTConfiguration=\$APPDIR/amethyst.aotconf", "-XX:AOTCache=\$APPDIR/amethyst.aot")
            launch("create", emptyMap(), 600)
            check(cache.isFile) { "No AOT cache at $cache" }
        } finally {
            // The cache, or on a failed run the launcher as it was. With no archive to write, the app
            // uses the archive's property to delete the ~140 MB ones earlier versions left in the
            // user's cache folder (StartupArchive).
            if (cache.isFile) {
                writeCfg("-XX:AOTCache=\$APPDIR/amethyst.aot", *dropped.filter { it.startsWith("-Damethyst.startupArchive=") }.toTypedArray())
            } else {
                cfg.writeText(original)
            }
            check(!config.exists() || config.delete()) { "Could not delete $config" }
        }

        if (onMac) {
            // The cache and the launcher's options are resources the bundle's signature covers: sign it
            // again, with the release's identity or ad hoc as jpackage does for an unsigned build.
            // Everything nested in it is unchanged and keeps its own signature.
            val identity = macIdentity.orNull?.takeIf(String::isNotBlank)
            val keychain = macKeychain.orNull?.takeIf(String::isNotBlank)
            val command =
                buildList {
                    addAll(listOf("/usr/bin/codesign", "--force", "--preserve-metadata=identifier,entitlements,flags,runtime"))
                    if (identity != null) add("--timestamp")
                    if (identity != null && keychain != null) addAll(listOf("--keychain", keychain))
                    addAll(listOf("--sign", identity ?: "-", app.absolutePath))
                }
            listOf(command, listOf("/usr/bin/codesign", "--verify", "--deep", "--strict", app.absolutePath)).forEach {
                val process = ProcessBuilder(it).redirectErrorStream(true).start()
                val output = process.inputStream.bufferedReader().readText()
                check(process.waitFor() == 0) { "${it.take(2)} failed on the trained $app:\n$output" }
            }
        }

        // 3. Check: a start that must map the cache (AOTMode=on fails the JVM otherwise) and loads no
        // machine code from it (see noAotCode).
        launch(
            "check",
            mapOf(
                "_JAVA_OPTIONS" to
                    "-XX:AOTMode=on -Xlog:aot+codecache+init=info " +
                    "-Damethyst.exitAfterSeconds=5 -Damethyst.dataDir=${File(work, "check").absolutePath}",
            ) + rendering,
            120,
        )
        val loadedCode = Regex("Loaded ([1-9][0-9]*) AOT code entries").find(File(work, "check.log").readText())
        check(loadedCode == null) {
            "The AOT cache holds machine code (${loadedCode?.value}), which may not run on a user's CPU (#5069)"
        }
        logger.lifecycle("AOT cache: $cache (${cache.length() / 1024 / 1024} MB)")
        if (!work.deleteRecursively()) logger.warn("w: could not delete $work")
    }
}

listOf("packageReleaseRpm", "packageReleaseDmg", "packageReleaseMsi").forEach { task ->
    tasks.matching { it.name == task }.configureEach { mustRunAfter(trainReleaseAotCache) }
}

// The .dmg: jpackage copies the image, then runs <app name>-post-image.sh from the resource dir on the
// copy. The Compose task passes no --resource-dir for an app-image package, so a free arg adds it.
tasks.withType<AbstractJPackageTask>().matching { it.name == "packageReleaseDmg" }.configureEach {
    val resources = layout.buildDirectory.dir("compose/tmp/packageReleaseDmg-aot-resources")
    val appName = packageName
    freeArgs.addAll(resources.map { listOf("--resource-dir", "\"${it.asFile.absolutePath}\"") })
    doFirst {
        val dir = resources.get().asFile.apply { deleteRecursively(); mkdirs() }
        File(dir, "${appName.get()}-post-image.sh").writeText(
            """
            #!/bin/bash
            # The AOT cache is only valid with the jar times it was trained on; the copy changed them.
            set -euo pipefail
            export TZ=UTC
            find "${'$'}JpAppImageDir" -path '*/Contents/app/*.jar' -exec touch -t 197001010000 {} +
            """.trimIndent() + "\n",
        )
    }
}

/** jpackage's main.wxs, plus the step that gives the installed jars the time the AOT cache expects. */
fun msiSource(
    template: String,
    launcher: String,
    jarMillis: Long,
): String {
    val sequence = Regex("^[ \\t]*<InstallExecuteSequence>", RegexOption.MULTILINE)
    check(sequence.findAll(template).count() == 1) { "jpackage's main.wxs no longer has one <InstallExecuteSequence>; update msiSource()" }
    // As the installer's own account, which may write to Program Files; also on a repair, which
    // writes the files again. Without it the app still runs, just starts slower: never fail an install.
    val action =
        """
            <CustomAction Id="AmethystStampJars" Directory="INSTALLDIR" Execute="deferred" Impersonate="no" Return="ignore"
              ExeCommand="&quot;[INSTALLDIR]$launcher&quot; --stamp-jars=$jarMillis" />

            <InstallExecuteSequence>
              <Custom Action="AmethystStampJars" After="InstallFiles">NOT (REMOVE="ALL")</Custom>
        """.trimIndent().prependIndent("    ")
    return template.replace(sequence, Regex.escapeReplacement(action))
}

// The .msi, when the same build trains: packaged from the trained copy, with the step above.
// After Compose has configured the task: it sets the task's image itself, and would undo ours.
if (isWindowsHost && gradle.startParameter.taskNames.any { it.substringAfterLast(':') == "trainReleaseAotCache" }) {
    afterEvaluate {
        tasks.named<AbstractJPackageTask>("packageReleaseMsi") {
            dependsOn(trainReleaseAotCache)
            appImage.set(trainedAppsDir)
            val resources = layout.buildDirectory.dir("compose/tmp/packageReleaseMsi-aot-resources")
            val appName = packageName
            val packagingJdk = javaHome
            val jarMillis = trainedJarMillis
            freeArgs.addAll(resources.map { listOf("--resource-dir", "\"${it.asFile.absolutePath.replace('\\', '/')}\"") })
            doFirst {
                val template =
                    FileSystems.newFileSystem(URI.create("jrt:/"), mapOf("java.home" to packagingJdk.get())).use { jrt ->
                        Files.readString(jrt.getPath("/modules/jdk.jpackage/jdk/jpackage/internal/resources/main.wxs"))
                    }
                val dir = resources.get().asFile.apply { deleteRecursively(); mkdirs() }
                File(dir, "main.wxs").writeText(msiSource(template, "${appName.get()}.exe", jarMillis))
            }
        }
    }
}

// --- AppImage packaging (Linux) ---
//
// Compose Multiplatform's TargetFormat.AppImage is known-broken in 1.10.x (CMP-7101).
// Instead: wrap `createReleaseDistributable` output with `appimagetool`, which
// just packages an AppDir as-is. We deliberately avoid `linuxdeploy` here —
// linuxdeploy auto-walks every binary in the AppDir with ldd to bundle deps,
// but jpackage already ships a self-contained tree we don't want it touching
// (the bundled JRE has libjvm.so under usr/lib/runtime/lib/server/ while sibling
// libs use $ORIGIN RPATH — ldd can't resolve without help).
// appimagetool sidesteps that — it only embeds the AppDir into a SquashFS,
// runtime-prepended, signed AppImage. AppRun handles LD_LIBRARY_PATH at launch.
//
// kdroidFilter (video/audio) links against system GStreamer at runtime — the
// AppImage does not bundle GStreamer; the host system must have it installed.
//
// Build inputs live in desktopApp/packaging/appimage/:
//   - AppRun              shell launcher
//   - amethyst.desktop    XDG desktop entry
//   - amethyst.png        512x512 icon
//
// appimagetool binary is fetched by CI (SHA-verified) into
// desktopApp/packaging/appimage/ as appimagetool-<arch>.AppImage.
// The arch is selected at task-execution time from the host JVM's os.arch, so
// the same task builds the correct AppImage on both x86_64 and aarch64 hosts.
// BUILDING.md documents local-dev fetch.
val createReleaseAppImage = tasks.register<Exec>("createReleaseAppImage") {
    group = "compose desktop"
    description = "Package createReleaseDistributable output into a Linux AppImage via appimagetool."
    dependsOn("createReleaseDistributable")
    // Release CI trains the image's AOT cache first, when it asks for both.
    mustRunAfter(trainReleaseAotCache)

    // AppImage's ARCH env accepts the Linux kernel arch names: x86_64 / aarch64
    // / armhf / i686. jpackage produces host-native binaries, so mirror the
    // host JVM arch. Do not read the property inside doFirst — it needs to be
    // resolved at configuration time so outputs.file() below is stable.
    val hostArch = when (val a = System.getProperty("os.arch").lowercase()) {
        "amd64", "x86_64" -> "x86_64"
        "aarch64", "arm64" -> "aarch64"
        else -> a
    }

    val distDir = layout.buildDirectory.dir("compose/binaries/main-release/app/Amethyst")
    val appDir = layout.buildDirectory.dir("appimage/Amethyst.AppDir")
    // Named as the release asset (scripts/asset-name.sh), because the .zsync file appimagetool
    // writes next to it points at the AppImage by this file name.
    val outFile = layout.buildDirectory.file("appimage/amethyst-desktop-$appVersion-$hostArch.AppImage")
    // Update information (AppImage spec): AppImageUpdate, AppImageLauncher and Gear Lever find
    // the newest release's .zsync on GitHub and download only the blocks that changed. The .zsync
    // is written only when zsyncmake is installed (CI installs the zsync package).
    val updateInformation = "gh-releases-zsync|vitorpamplona|amethyst|latest|amethyst-desktop-*-$hostArch.AppImage.zsync"
    val toolRoot = layout.projectDirectory.dir("packaging/appimage")
    val appimagetool = toolRoot.file("appimagetool-$hostArch.AppImage")

    inputs.dir(distDir)
    inputs.dir(toolRoot)
    outputs.file(outFile)

    doFirst {
        val dir = appDir.get().asFile
        dir.deleteRecursively()
        dir.mkdirs()
        copy {
            from(distDir) { into("usr") }
            from(toolRoot.file("AppRun")) {
                rename { "AppRun" }
                filePermissions { unix("0755") }
            }
            from(toolRoot.file("amethyst.desktop"))
            from(toolRoot.file("amethyst.png"))
            into(dir)
        }
        // A trained AOT cache matches its jars by modification time, which the copy reset.
        val appJars = File(dir, "usr/lib/app")
        if (File(appJars, "amethyst.aot").isFile) {
            appJars.listFiles { f -> f.name.endsWith(".jar") }.orEmpty().forEach {
                check(it.setLastModified(0)) { "Could not stamp $it" }
            }
        }
        // DirIcon is used by desktop integrations (file managers, AppImageLauncher)
        val dirIcon = File(dir, ".DirIcon")
        if (dirIcon.exists()) dirIcon.delete()
        Files.createSymbolicLink(dirIcon.toPath(), File("amethyst.png").toPath())

        if (!appimagetool.asFile.canExecute()) {
            appimagetool.asFile.setExecutable(true)
        }
    }

    commandLine(
        appimagetool.asFile.absolutePath,
        "-u",
        updateInformation,
        appDir.get().asFile.absolutePath,
        outFile.get().asFile.absolutePath,
    )
    environment("ARCH", hostArch)
    // Bypass FUSE requirement on CI runners (ubuntu-latest lacks libfuse.so.2).
    // AppImage standard env var: extracts + runs without mounting.
    environment("APPIMAGE_EXTRACT_AND_RUN", "1")
}

// ============================================================================
// Native lib regression guard
// ============================================================================
// `pt.davidafsilva.apple:jkeychain` ships its `osxkeychain.so` native library
// as a resource at the JAR root, and `OSXKeychain.loadSharedObject()` reaches
// it with `getResourceAsStream("/osxkeychain.so")`. If a future ProGuard
// upgrade, dep swap, or build-config change strips this resource from the
// release distributable, every macOS user is forced back to the login screen
// on every cold boot (the Keychain backend can't load, `SecureKeyStorage`
// falls back to its password-prompted encrypted file, which never prompts
// in a GUI cold boot → keys silently null → bunker / nsec / NWC unrecoverable).
//
// As of the current build the resource DOES survive ProGuard (it ships in the
// proguarded jkeychain-1.1.0-*.jar with all 117 KB intact), so this task is
// a regression guard, not a workaround. It's wired onto every release task so
// it fails the build immediately if the .so disappears.
val verifyJkeychainNativeSurvivesProguard = tasks.register("verifyJkeychainNativeSurvivesProguard") {
    description = "Fail the release build if osxkeychain.so is stripped from proguarded output (would break macOS Keychain at runtime)"
    group = "verification"
    dependsOn("proguardReleaseJars")
    val proguardDir = layout.buildDirectory.dir("compose/tmp/main-release/proguard")
    inputs.dir(proguardDir).withPropertyName("proguardOutput").withPathSensitivity(PathSensitivity.RELATIVE)
    val marker = layout.buildDirectory.file("verify-jkeychain-native.ok")
    outputs.file(marker)
    doLast {
        val dir = proguardDir.get().asFile
        require(dir.isDirectory) { "ProGuard output dir missing: $dir" }
        val jars = dir.listFiles { f -> f.extension == "jar" } ?: emptyArray()
        require(jars.isNotEmpty()) { "No proguarded jars under $dir" }
        val foundIn = jars.firstOrNull { jar ->
            val zip = ZipFile(jar)
            try {
                val entries = zip.entries()
                var found = false
                while (entries.hasMoreElements()) {
                    if (entries.nextElement().name == "osxkeychain.so") {
                        found = true
                        break
                    }
                }
                found
            } finally {
                zip.close()
            }
        }
        require(foundIn != null) {
            "REGRESSION: osxkeychain.so missing from every proguarded jar in $dir.\n" +
                "OSXKeychain.loadSharedObject() calls getResourceAsStream(\"/osxkeychain.so\") — if this\n" +
                "resource is not at classpath root in the release distributable, every macOS user is\n" +
                "forced to re-log-in on every cold boot of the release DMG."
        }
        marker.get().asFile.writeText("verified osxkeychain.so survived ProGuard in ${foundIn.name}\n")
        println("verifyJkeychainNativeSurvivesProguard: osxkeychain.so present in ${foundIn.name}")
    }
}

// ProGuard rewrites the classes of every jar it processes, so a signed jar's
// digests (META-INF/*.SF) stop matching and the JVM refuses its classes with a
// SecurityException. at.favre.lib:hkdf is signed and the Linux keyring needs it
// to open its Secret Service session (secret-service's TransportEncryption):
// with its classes refused, java-keyring found no Linux backend at all. The
// signatures cannot survive shrinking, so drop them from the output jars.
tasks.matching { it.name == "proguardReleaseJars" }.configureEach {
    val proguardDir = layout.buildDirectory.dir("compose/tmp/main-release/proguard")
    doLast {
        val signature = Regex("META-INF/[^/]+\\.(SF|RSA|DSA|EC)|META-INF/SIG-[^/]+")
        proguardDir.get().asFile.listFiles { f -> f.extension == "jar" }?.forEach { jar ->
            val stale = ZipFile(jar).use { zip -> zip.entries().toList().map { it.name }.filter { signature.matches(it) } }
            if (stale.isNotEmpty()) {
                FileSystems.newFileSystem(jar.toPath()).use { fs -> stale.forEach { Files.delete(fs.getPath(it)) } }
                println("Dropped the jar signature of ${jar.name}: ${stale.joinToString()}")
            }
        }
    }
}

// The Linux keyring's D-Bus transport is found through ServiceLoader, so a
// shrink with no keep rule empties its jar and every Linux release silently
// stops using the OS keyring (see compose-rules.pro). Guard it like the .so.
val verifyDbusTransportSurvivesProguard = tasks.register("verifyDbusTransportSurvivesProguard") {
    description = "Fail the release build if ProGuard strips dbus-java's socket transport (would break the Linux keyring at runtime)"
    group = "verification"
    dependsOn("proguardReleaseJars")
    val proguardDir = layout.buildDirectory.dir("compose/tmp/main-release/proguard")
    inputs.dir(proguardDir).withPropertyName("proguardOutput").withPathSensitivity(PathSensitivity.RELATIVE)
    val marker = layout.buildDirectory.file("verify-dbus-transport.ok")
    outputs.file(marker)
    doLast {
        val required = "org/freedesktop/dbus/transport/jre/NativeTransportProvider.class"
        val jars = proguardDir.get().asFile.listFiles { f -> f.extension == "jar" } ?: emptyArray()
        val foundIn = jars.firstOrNull { jar -> ZipFile(jar).use { it.getEntry(required) != null } }
        require(foundIn != null) {
            "REGRESSION: $required missing from every proguarded jar.\n" +
                "dbus-java loads it through ServiceLoader; without it java-keyring finds no Linux backend\n" +
                "and the app silently stops keeping private keys in the OS keyring."
        }
        marker.get().asFile.writeText("verified $required survived ProGuard in ${foundIn.name}\n")
    }
}

// A native library that binds its methods from JNI_OnLoad with RegisterNatives fails to load if
// any method in its table is missing from the class, and the JVM then unloads it. Shrink strips
// a native declaration nothing in Java calls, so the library breaks in the release build only:
// ComposeMediaPlayer's DLL registers WindowsNativeBridge.nGetPlaybackSpeed, which no Kotlin code
// calls, and with it stripped the v1.18.0 Windows release had no video or audio at all ("Video
// playback unavailable"). A class ProGuard keeps must keep every native it declared.
val verifyJniNativesSurviveProguard = tasks.register("verifyJniNativesSurviveProguard") {
    description = "Fail the release build if ProGuard strips a native method from a class it keeps (breaks RegisterNatives libraries at load)"
    group = "verification"
    dependsOn("proguardReleaseJars")
    val proguardDir = layout.buildDirectory.dir("compose/tmp/main-release/proguard")
    val originalJars: FileCollection = configurations.getByName("runtimeClasspath")
    inputs.dir(proguardDir).withPropertyName("proguardOutput").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.files(originalJars).withPropertyName("originalJars").withNormalizer(ClasspathNormalizer::class.java)
    val marker = layout.buildDirectory.file("verify-jni-natives.ok")
    outputs.file(marker)
    doLast {
        val shrunkJars = proguardDir.get().asFile.listFiles { f -> f.extension == "jar" }.orEmpty().toList()
        require(shrunkJars.isNotEmpty()) { "No proguarded jars under ${proguardDir.get().asFile}" }
        // Every class ProGuard kept, natives or not: a kept class that lost all of them still breaks.
        val keptClasses = HashSet<String>()
        shrunkJars.forEach { jar -> ZipFile(jar).use { zip -> zip.entries().asSequence().forEach { keptClasses += it.name } } }
        val shrunk = nativeMethodsByClass(shrunkJars, keptClasses)
        require(shrunk.isNotEmpty()) { "No native methods found in the proguarded jars under ${proguardDir.get().asFile}" }
        // A class ProGuard dropped whole is never loaded, so nothing registers natives on it.
        val original = nativeMethodsByClass(originalJars.filter { it.extension == "jar" }.files.toList(), keptClasses)
        val stripped = original.flatMap { (cls, methods) -> (methods - shrunk[cls].orEmpty()).map { "${cls.removeSuffix(".class")}.$it" } }
        require(stripped.isEmpty()) {
            "REGRESSION: ProGuard stripped native methods from classes it kept:\n" +
                stripped.sorted().joinToString("\n") { "  $it" } + "\n" +
                "A library that binds its natives with RegisterNatives fails to load without them.\n" +
                "Check the -keepclassmembers native rule in desktopApp/compose-rules.pro."
        }
        val count = shrunk.values.sumOf { it.size }
        marker.get().asFile.writeText("verified $count native methods in ${shrunk.size} classes survived ProGuard\n")
        println("verifyJniNativesSurviveProguard: $count native methods in ${shrunk.size} classes kept")
    }
}

// Gate every release-packaging task on the verification so a stripped .so
// never reaches a release artifact.
listOf(
    "packageReleaseDmg",
    "packageReleaseMsi",
    "packageReleaseDeb",
    "packageReleaseRpm",
    "packageReleaseDistributionForCurrentOS",
    "packageReleaseUberJarForCurrentOS",
    "createReleaseDistributable",
    "createReleaseDistributableImpl", // does the work since Compose 1.13; the one above only wraps it
    "runReleaseDistributable",
).forEach { name ->
    tasks.matching { it.name == name }.configureEach {
        dependsOn(verifyJkeychainNativeSurvivesProguard)
        dependsOn(verifyDbusTransportSurvivesProguard)
        dependsOn(verifyJniNativesSurviveProguard)
    }
}

/**
 * Each class entry in [jars] that is in [only] and declares native methods, mapped to them as
 * `name(descriptor)`. A class in two jars counts once, from the first, as ProGuard keeps only that one.
 */
fun nativeMethodsByClass(
    jars: List<File>,
    only: Set<String>,
): Map<String, Set<String>> {
    val seen = HashSet<String>()
    val result = HashMap<String, Set<String>>()
    jars.forEach { jar ->
        ZipFile(jar).use { zip ->
            zip.entries().asSequence()
                .filter { it.name.endsWith(".class") && !it.name.startsWith("META-INF/") && it.name in only && seen.add(it.name) }
                .forEach { entry ->
                    val natives = zip.getInputStream(entry).use { readNativeMethods(DataInputStream(it.buffered())) }
                    if (natives.isNotEmpty()) result[entry.name] = natives.toSet()
                }
        }
    }
    return result
}

/** The `name(descriptor)` of each ACC_NATIVE method in one class file (JVMS 4.1). */
fun readNativeMethods(input: DataInputStream): List<String> {
    if (input.readInt() != 0xCAFEBABE.toInt()) return emptyList()
    input.skipNBytes(4) // minor + major version
    val poolSize = input.readUnsignedShort()
    val utf8 = arrayOfNulls<String>(poolSize)
    var i = 1
    while (i < poolSize) {
        when (val tag = input.readUnsignedByte()) {
            1 -> utf8[i] = input.readUTF()
            7, 8, 16, 19, 20 -> input.skipNBytes(2)
            15 -> input.skipNBytes(3)
            3, 4, 9, 10, 11, 12, 17, 18 -> input.skipNBytes(4)
            5, 6 -> {
                input.skipNBytes(8)
                i++ // longs and doubles take two pool slots
            }
            else -> throw GradleException("Unknown constant pool tag $tag")
        }
        i++
    }
    input.skipNBytes(6) // access flags, this class, super class
    input.skipNBytes(2L * input.readUnsignedShort()) // interfaces
    fun skipMembers(collect: MutableList<String>?) {
        repeat(input.readUnsignedShort()) {
            val access = input.readUnsignedShort()
            val name = utf8[input.readUnsignedShort()]
            val descriptor = utf8[input.readUnsignedShort()]
            repeat(input.readUnsignedShort()) {
                input.skipNBytes(2)
                input.skipNBytes(input.readInt().toLong() and 0xFFFFFFFFL)
            }
            if (collect != null && access and 0x0100 != 0) collect += "$name$descriptor"
        }
    }
    skipMembers(null) // fields
    return ArrayList<String>().also { skipMembers(it) }
}

// macOS notarization: the bundled jars (secp256k1, jna, sqlite-bundled, skiko,
// jkeychain, kdroidFilter mediaplayer) carry Mach-O natives that Compose's
// .app codesign never reaches — codesign doesn't descend into jars, but Apple's
// notary service does and rejects any unsigned Mach-O ("Invalid"). Sign those
// natives inside the *proguarded* jars (the exact artifacts Compose then copies
// into the .app) so the subsequent bundle signing seals already-signed code.
// Runs only on macOS with the Developer ID identity exported — a no-op on every
// other leg and on unsigned local/PR builds.
val signMacJarNatives = tasks.register("signMacJarNatives") {
    description = "Codesign macOS Mach-O natives embedded in bundled jars before the .app is sealed + notarized"
    group = "build"
    dependsOn("proguardReleaseJars")
    val proguardDir = layout.buildDirectory.dir("compose/tmp/main-release/proguard")
    val script = rootProject.file("scripts/sign-macos-jar-natives.sh")
    val identity = providers.environmentVariable("AMETHYST_MAC_SIGN_IDENTITY")
    val isMac = System.getProperty("os.name").lowercase().contains("mac")
    onlyIf { isMac && !identity.orNull.isNullOrBlank() }
    doLast {
        val proc =
            ProcessBuilder("bash", script.absolutePath, proguardDir.get().asFile.absolutePath)
                .redirectErrorStream(true)
                .also { it.environment()["SIGN_IDENTITY"] = identity.get() }
                .start()
        proc.inputStream.bufferedReader().forEachLine { println(it) }
        val code = proc.waitFor()
        if (code != 0) throw GradleException("sign-macos-jar-natives.sh failed with exit code $code")
    }
}

// Must run after ProGuard writes the jars and before Compose assembles + signs
// the .app. Since Compose 1.13, createReleaseDistributable is only a wrapper: the
// jars are copied into the .app by createReleaseDistributableImpl, so the signing
// hangs off that. (Wired onto the wrapper alone, it ran after the copy, and the
// v1.22.0 DMG failed notarization on an unsigned jkeychain osxkeychain.so.)
tasks.matching { it.name == "createReleaseDistributableImpl" || it.name == "createReleaseDistributable" }.configureEach {
    dependsOn(signMacJarNatives)
}
