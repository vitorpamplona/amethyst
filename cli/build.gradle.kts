import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.gradle.internal.os.OperatingSystem
import java.net.URI
import java.nio.file.FileSystems
import java.nio.file.Files

plugins {
    alias(libs.plugins.jetbrainsKotlinJvm)
    alias(libs.plugins.serialization)
    application
}

// Built by the JDK Gradle runs on (JDK 25), as Java 21 bytecode, like the other modules: no
// separate JDK 21 toolchain to install.
java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

sourceSets {
    main {
        kotlin.srcDir("src/main/kotlin")
        resources.srcDir("src/main/resources")
    }
    test {
        kotlin.srcDir("src/test/kotlin")
        resources.srcDir("src/test/resources")
    }
}

// `resources.srcDir(...)` above re-adds the default resource root, so every resource is registered
// twice (identical source + destination). Pick last-wins instead of failing the copy.
tasks.withType<ProcessResources>().configureEach {
    duplicatesStrategy = DuplicatesStrategy.INCLUDE
}

// BuzzAgentWrapperSyncTest compares the bundled buzz-agent wrappers against their
// tools/ reference copies. The reference tree lives outside this module, so without
// declaring it Gradle calls :cli:test up-to-date after a tools/-only edit — exactly the
// drift the test exists to catch.
tasks.named<Test>("test") {
    // Tests run against servers of their own on this machine, and must reach no other.
    environment("AMY_LOCAL_ONLY", "1")
    // RawEventTest names these in a --dry-run, which dials nobody.
    environment("AMY_ALLOW_HOSTS", "out.example.com,in.example.com")
    inputs
        .dir(rootProject.layout.projectDirectory.dir("tools/buzz-agent"))
        .withPropertyName("buzzAgentWrapperReference")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // LauncherPartsTest runs the launchers' shell parts.
    inputs
        .dir(layout.projectDirectory.dir("packaging/launcher"))
        .withPropertyName("launcherParts")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // RelayDialSpanBenchmark opts in; off by default (it opens thousands of local sockets).
    System.getProperty("dialSpanBench")?.let {
        systemProperty("dialSpanBench", it)
        testLogging.showStandardStreams = true
    }
    System.getProperty("dialSpanRelays")?.let { systemProperty("dialSpanRelays", it) }
}

dependencies {
    implementation(libs.quartz)
    // The secp256k1 JNI binding this app ships, declared here rather than taken from quartz so a
    // fix in its native libraries ships without a quartz release (gradle/libs.versions.toml).
    runtimeOnly(libs.secp256k1.kmp.jni.jvm)
    implementation(libs.marmot)
    implementation(libs.cordn)
    implementation(project(":commons"))
    // The MCP server behind `amy mcp` (McpStdioServer): no Compose, no dependency of its own.
    implementation(project(":agentCore"))
    // The app graph's stores (AmyPlatformFactories): already on the runtime classpath through
    // :commons (Apache-2.0), named here because amy now builds them.
    implementation(libs.androidx.datastore.preferences)
    // quic-kmp's QuicLog, which the app routes into Quartz's Log (QuicLogBridge).
    implementation(libs.quic)
    // `amy serve` embeds geode (the standalone Ktor relay built on quartz's
    // relay-server code). geode depends only on quartz, never on :amethyst.
    implementation(project(":geode"))

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.okhttpCoroutines)
    // Reads zapstore.yaml for `amy releases publish` (Apache-2.0).
    implementation(libs.snakeyaml)
    implementation(libs.slf4j.nop)

    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
    // The JVM secp256k1 JNI binding so tests can exercise real signing/verification.
    testImplementation(libs.secp256k1.kmp.jni.jvm)
}

// amy is headless. It compiles against zero Compose UI (the Compose deps are
// `implementation` in :commons, so they never reach the CLI compile classpath —
// verified), yet they still ride the *runtime* classpath into the shipped image:
// ~29 MB of Compose desktop render stack, including skiko's native .dylibs that
// needlessly enlarge the macOS notarization surface. None of it is reachable
// from a CLI command, so drop the whole UI layer from the runtime image. Keep
// `androidx.compose.runtime` — snapshot state + the @Stable/@Immutable
// annotations ARE CLI-safe and used by commons models/state holders (see
// commons/ARCHITECTURE.md §1). A regression here is caught by the "no Compose UI
// in the amy image" assertion in .github/workflows/create-release.yml.
configurations.named("runtimeClasspath") {
    // skiko (native renderer + its .dylibs) and the Compose UI bytecode layer.
    // NB: Compose Multiplatform publishes UI under org.jetbrains.compose.* — only
    // `runtime` relocates to androidx.compose.runtime, which we deliberately keep.
    exclude(group = "org.jetbrains.skiko")
    exclude(group = "org.jetbrains.compose.ui")
    exclude(group = "org.jetbrains.compose.foundation")
    exclude(group = "org.jetbrains.compose.material")
    exclude(group = "org.jetbrains.compose.material3")
    exclude(group = "org.jetbrains.compose.animation")
}

/** Said on stderr: the JVM's own messages go to stdout by default, which is the result's. */
val exitWhenOutOfMemory = listOf("-XX:+ExitOnOutOfMemoryError", "-XX:+DisplayVMOutputToStderr")

application {
    mainClass.set("com.vitorpamplona.amethyst.cli.MainKt")
    applicationName = "amy"
    // amy is a non-interactive CLI — never spawn AWT GUI threads. Defensive
    // against transitive deps that touch ImageIO / Toolkit during image
    // upload (see commons/.../service/upload/ImageReencoder.kt). Belt-and-
    // braces with the runtime System.setProperty in Main.kt.
    //
    // Out of memory, amy ends with exit code 3 and a line on stderr. A JVM that goes on after losing a
    // thread to it can hang without an answer, and not even react to SIGTERM.
    //
    // secp256k1 and SQLite load native libraries, which JDK 24+ reports in four WARNING lines on
    // stderr, where --json promises one JSON object. JDK 21 takes this flag too.
    applicationDefaultJvmArgs = listOf("-Djava.awt.headless=true", "--enable-native-access=ALL-UNNAMED") + exitWhenOutOfMemory
}

// The shell parts the launchers share: the installDist script, the release image's and /usr/bin/amy of
// the Linux packages. Each file says what it is for.
val launcherParts = layout.projectDirectory.dir("packaging/launcher")

fun launcherPart(name: String): String = launcherParts.file("$name.sh").asFile.readText().trimEnd()

// JEP 400 pins `file.encoding` to UTF-8 but leaves `sun.jnu.encoding`, which decodes the command
// line, to the OS locale. The JVM reads it before any -D flag, so only the environment Java starts in
// can change it: under a C locale `marmot message react "$gid" "$id" "🍕"` signed four U+FFFD, and
// Whitenoise answered "Invalid reaction content".
tasks.named<CreateStartScripts>("startScripts") {
    val classArchive = launcherPart("class-archive").replace("@VERSION@", project.version.toString())
    inputs.property("version", project.version.toString())
    inputs.dir(launcherParts).withPropertyName("launcherParts").withPathSensitivity(PathSensitivity.RELATIVE)
    doLast {
        fun String.insertAfterLine(
            start: String,
            text: String,
        ): String {
            val at = if (startsWith(start)) 0 else indexOf("\n$start") + 1
            check(at > 0 || startsWith(start)) { "Gradle's start script has no line \"$start\" any more; update cli/build.gradle.kts" }
            val end = indexOf('\n', at) + 1
            return substring(0, end) + text + substring(end)
        }
        unixScript.writeText(
            unixScript
                .readText()
                .insertAfterLine("#!", "\n${launcherPart("utf8-locale")}\n")
                .insertAfterLine("DEFAULT_JVM_OPTS=", "\n${launcherPart("quiet-unsafe")}\n\n$classArchive\n"),
        )
        windowsScript.writeText(
            windowsScript.readText().insertAfterLine(
                "@if \"%DEBUG%\"==\"\" @echo off",
                "rem UTF-8 output in the console. The arguments still come in the system's own code page.\r\n" +
                    "chcp 65001 > NUL 2>&1\r\n",
            ),
        )
    }
}

// Since Compose Multiplatform 1.12 the JetBrains `runtime-desktop` artifact is a class-less
// redirect stub (manifest + license) whose real classes come from
// androidx.compose.runtime:runtime-desktop — and both jars are named
// `runtime-desktop-<ver>.jar`, so installDist/distZip failed on the duplicate lib/ entry.
// Excluding the module from resolution would also drop the androidx jar it pulls in, so only
// the stub's file is left out of the copy; the start script names the androidx jar either way.
distributions.named("main") {
    contents {
        eachFile {
            if (file.invariantSeparatorsPath.contains("/org.jetbrains.compose.runtime/runtime-desktop/")) exclude()
        }
    }
}

// ---------------------------------------------------------------------------
// Native distribution (jlink + jpackage)
//
// Produces a self-contained `amy` bundle with a minimal jlink'd JRE embedded —
// no JDK required on the user machine. Outputs land under cli/build/:
//   - amy-image/amy/        portable, flat directory (bin/ + lib/ + runtime/)
//                           tar this up on every OS → amy-<ver>-<fam>-<arch>.tar.gz
//   - jpackage/amy_*.deb    Debian/Ubuntu package (Linux runners only)
//   - jpackage/amy-*.rpm    Fedora/RHEL package (Linux runners only)
//
// We deliberately build our own app-image instead of using `jpackage --type
// app-image`, because on macOS jpackage produces an `.app` bundle (with the
// binary buried at Contents/MacOS/amy) — awful UX for a CLI. The flat tree we
// build matches the Linux jpackage layout on every OS.
//
// Packaging for release is wired in .github/workflows/create-release.yml.
// See cli/plans/archive/2026-04-21-cli-distribution.md for the overall plan.
// ---------------------------------------------------------------------------

val appVersion: String = project.version.toString()

// RPM rejects dashes in version strings — replace with tilde (~), which RPM
// treats as prerelease-lower-than: 1.08.0~rc1 < 1.08.0.
val rpmVersion: String = appVersion.replace("-", "~")

val mainJarName: String = "cli-$appVersion.jar"
val mainClassName: String = "com.vitorpamplona.amethyst.cli.MainKt"

// Minimal JDK module set for amy. Keep this tight — every module adds
// megabytes to the bundle. jlink does NOT notice a missing module: amy's jars
// are not modular, so a class from an absent module only fails at run time
// (NoClassDefFoundError). `verifyAmyRuntimeModules` below runs jdeps over the
// shipped jars and fails the image build instead. Modules jdeps cannot see
// (loaded by name or as a service) are listed here by hand: java.naming,
// java.net.http, java.sql (the SQLite JDBC driver), jdk.crypto.ec (TLS).
val jlinkModules: String = listOfNotNull(
    "java.base",
    // AWT/ImageIO: image re-encoding and metadata for uploads (dm send-file).
    "java.desktop",
    // kotlinx-coroutines' debug agent (AgentPremain); tiny, and keeps the check exact.
    "java.instrument",
    "java.logging",
    // ManagementFactory: Context sizes its socket pool from the fd limit.
    "java.management",
    "java.naming",
    "java.net.http",
    // java.util.prefs: PreferencesIndexRelays, built by every Context.
    "java.prefs",
    "java.sql",
    "java.xml",
    "jdk.crypto.ec",
    // com.sun.net.httpserver: StaticSiteServe (nsite/napplet serve).
    "jdk.httpserver",
    // UnixOperatingSystemMXBean: the fd limit itself.
    "jdk.management",
    // dbus-java, the Linux Secret Service keyring: unix-socket options and SASL auth.
    "jdk.net",
    "jdk.security.auth",
    "jdk.unsupported",
    // The Windows-ROOT key store (SystemTrust): a module only Windows JDKs have.
    "jdk.crypto.mscapi".takeIf { System.getProperty("os.name").startsWith("Windows", ignoreCase = true) },
).joinToString(",")

fun javaToolBin(name: String): Provider<String> =
    javaToolchains.launcherFor {
        // The JDK Gradle runs on (JDK 25): its runtime is the one the image bundles.
        languageVersion.set(JavaLanguageVersion.current())
    }.map {
        val exe = if (OperatingSystem.current().isWindows) "$name.exe" else name
        it.metadata.installationPath.file("bin/$exe").asFile.absolutePath
    }

/** The bundled JDK 25's options: headless, and none of its warnings about native code and Unsafe (see `application`). */
val bundledJvmOptions =
    listOf(
        "-Djava.awt.headless=true",
        "--enable-native-access=ALL-UNNAMED",
        "--sun-misc-unsafe-memory-access=allow",
    ) + exitWhenOutOfMemory

/**
 * How the image runs with its AOT cache. The cache may hold no machine code, which could be for another
 * CPU than the user's (#5069; desktopApp/build.gradle.kts, "The trained AOT cache"). The JVM prints
 * its log on stdout by default, into the JSON: its warnings go to stderr, and those about a cache that
 * doesn't fit nowhere, since amy then only starts slower.
 */
val aotOptions =
    listOf(
        "-XX:+UnlockDiagnosticVMOptions",
        "-XX:-AOTAdapterCaching",
        "-XX:-AOTStubCaching",
        "-Xlog:disable",
        "-Xlog:all=warning,aot*=off,cds*=off:stderr",
    )

/** The folder in lib/ that holds secp256k1 and SQLite unpacked, so no command writes them to /tmp (`NativeLibrary.useUnpacked`). */
val nativeDirName = "native"

val jlinkRuntimeDir = layout.buildDirectory.dir("jlink-runtime")
val amyImageRoot = layout.buildDirectory.dir("amy-image")
val amyImageDir = layout.buildDirectory.dir("amy-image/amy")
val installLibDir = layout.buildDirectory.dir("install/amy/lib")
val jpackageOutDir = layout.buildDirectory.dir("jpackage")

val jlinkRuntime =
    tasks.register<Exec>("jlinkRuntime") {
        group = "distribution"
        description = "Build a minimal JRE for amy via jlink."

        outputs.dir(jlinkRuntimeDir)

        val jlinkBin = javaToolBin("jlink")
        val outDir = jlinkRuntimeDir
        val modules = jlinkModules

        doFirst {
            // jlink refuses to write into an existing directory.
            outDir.get().asFile.deleteRecursively()
            executable = jlinkBin.get()
            args(
                "--add-modules", modules,
                "--no-header-files",
                "--no-man-pages",
                "--strip-debug",
                // JDK 21+: --compress <int> is deprecated; use zip-<level>.
                "--compress", "zip-6",
            )
            // The JDK's own classes, already parsed: a signing command starts ~0.1 s sooner for 15 MB
            // of download. On Linux the AOT cache holds them too (amyImage), so the image skips this.
            if (!OperatingSystem.current().isLinux) args("--generate-cds-archive")
            args("--output", outDir.get().asFile.absolutePath)
        }
    }

apply(from = rootProject.file("gradle/jlink-runtime-modules.gradle.kts"))

@Suppress("UNCHECKED_CAST")
val missingRuntimeModules = extra["missingRuntimeModules"] as (String, File, Iterable<File>, File) -> Map<String, Set<String>>

apply(from = rootProject.file("gradle/host-natives.gradle.kts"))

@Suppress("UNCHECKED_CAST")
val keepHostNatives = extra["keepHostNatives"] as (File) -> Long

@Suppress("UNCHECKED_CAST")
val unpackHostNatives = extra["unpackHostNatives"] as (File, File, List<String>) -> Unit

// jlink cannot tell that a non-modular jar needs a module it was not given, so a
// gap only shows when a command reaches the missing class: v1.18.0 shipped without
// java.management and every command that opened a Context died with
// NoClassDefFoundError. This runs jdeps over every jar the image ships and fails
// when one needs a module the jlink'd runtime does not contain.
val verifyAmyRuntimeModules =
    tasks.register("verifyAmyRuntimeModules") {
        group = "verification"
        description = "Fail if a jar shipped with amy needs a JDK module its jlink'd runtime lacks."

        dependsOn(tasks.named("installDist"), jlinkRuntime)
        inputs.dir(installLibDir)
        inputs.dir(jlinkRuntimeDir)
        // A marker, so an unchanged lib/ and runtime skip the jdeps run as UP-TO-DATE.
        val marker = layout.buildDirectory.file("verifyAmyRuntimeModules/ok")
        outputs.file(marker)

        val jdepsBin = javaToolBin("jdeps")
        val libDir = installLibDir
        val runtimeDir = jlinkRuntimeDir

        doLast {
            val jars = libDir.get().asFile.listFiles().orEmpty().toList()
            val missing = missingRuntimeModules(jdepsBin.get(), runtimeDir.get().asFile, jars, temporaryDir)
            if (missing.isNotEmpty()) {
                throw GradleException(
                    "amy's jlink runtime lacks modules its jars use; add them to jlinkModules:\n" +
                        missing.entries.joinToString("\n") { (module, users) -> "  $module  (used by ${users.joinToString(", ")})" },
                )
            }
            marker.get().asFile.writeText("every JDK module the amy jars use is in the runtime\n")
        }
    }

// Flat app-image: bin/amy launcher + lib/*.jar + runtime/ (the jlink'd JRE).
// Cross-platform — the release workflow archives this on every OS (tar.gz on
// unix, zip on Windows). We write BOTH a POSIX `amy` shell launcher AND a
// Windows `amy.bat` launcher into `bin/` unconditionally so the same tree is
// runnable on any target after extraction, regardless of which OS built it.
// (The bundled jlink runtime is host-native — you still need to unzip a
// Windows-built image on Windows to actually launch it — but the launcher
// scripts themselves are host-agnostic, which keeps the layout uniform and
// makes ad-hoc cross-machine inspection painless.)
val amyImage =
    tasks.register<Sync>("amyImage") {
        group = "distribution"
        description = "Assemble a portable amy app-image (bin/ + lib/ + runtime/)."

        dependsOn(tasks.named("installDist"), jlinkRuntime, verifyAmyRuntimeModules)

        into(amyImageDir)

        // jars from installDist
        from(installLibDir) {
            into("lib")
        }
        // jlink'd JRE
        from(jlinkRuntimeDir) {
            into("runtime")
        }

        val mainJar = mainJarName
        val mainClass = mainClassName
        val launcherInputs = launcherParts
        val trainScript = rootProject.layout.projectDirectory.file("scripts/train-amy-aot-cache.sh")
        inputs.dir(launcherInputs).withPropertyName("launcherParts").withPathSensitivity(PathSensitivity.RELATIVE)
        inputs.file(trainScript).withPropertyName("trainScript").withPathSensitivity(PathSensitivity.RELATIVE)
        inputs.property("jvmOptions", bundledJvmOptions + aotOptions)
        inputs.file(rootProject.file("gradle/host-natives.gradle.kts")).withPropertyName("hostNatives").withPathSensitivity(PathSensitivity.RELATIVE)
        // Windows launcher. Uses %~dp0 (drive+path of this .bat, always ending in
        // a backslash) so it resolves the app root without depending on CWD, then
        // execs the bundled JRE against lib\*. `chcp 65001` pins the console to
        // UTF-8 for what amy prints; the arguments still come in the system's ANSI code page, so
        // characters outside it are lost before amy sees them. CRLF line endings so cmd.exe
        // parses it correctly.
        //
        // The `for %%i in (...) do set DIR=%%~fi` trick canonicalises `\bin\..`
        // out of DIR to the parent directory — same idiom Gradle's own
        // installDist .bat uses to resolve APP_HOME. Java tolerates the `..`
        // segment but canonicalising once here keeps every classpath entry and
        // error message clean (and matches the loose-directory layout users see
        // after unzipping the release archive).
        val windowsLauncher =
            "@echo off\r\n" +
                "chcp 65001 > NUL 2>&1\r\n" +
                "setlocal\r\n" +
                "set \"DIR=%~dp0..\"\r\n" +
                "for %%i in (\"%DIR%\") do set \"DIR=%%~fi\"\r\n" +
                "\"%DIR%\\runtime\\bin\\java.exe\" ${bundledJvmOptions.joinToString(" ")} \"-Damy.native.dir=%DIR%\\lib\\$nativeDirName\" -cp \"%DIR%\\lib\\*\" $mainClass %*\r\n"

        doLast {
            val binDir = amyImageDir.get().asFile.resolve("bin")
            binDir.mkdirs()
            val libDir = amyImageDir.get().asFile.resolve("lib")
            // This platform's libraries only, before the jars are listed and the AOT cache is trained on
            // them. The jars keep their own copy of the two unpacked ones, for a lib/ without the folder.
            val saved = keepHostNatives(libDir)
            // SQLite has no build for macOS on Intel, where no release image is made.
            val intelMac = OperatingSystem.current().isMacOsX && System.getProperty("os.arch") == "x86_64"
            unpackHostNatives(libDir, libDir.resolve(nativeDirName), listOfNotNull("secp256k1-jni", "sqliteJni".takeIf { !intelMac }))
            logger.lifecycle("Left out ${saved / 1048576} MB of other platforms' native libraries")
            // The main jar first and the rest by name, as jpackage orders them in its .cfg: the
            // Linux packages then use the same AOT cache.
            val jars = listOf(mainJar) + libDir.list().orEmpty().filter { it.endsWith(".jar") && it != mainJar }.sorted()
            val unix = binDir.resolve("amy")
            unix.writeText(
                launcherPart("amy")
                    .replace("@RESOLVE_LINKS@", launcherPart("resolve-links"))
                    .replace("@UTF8_LOCALE@", launcherPart("utf8-locale"))
                    .replace("@JARS@", jars.joinToString(" "))
                    .replace("@MAIN_CLASS@", mainClass)
                    .replace("@AOT_OPTIONS@", aotOptions.joinToString(" ") { "'$it'" })
                    .replace("@JVM_OPTIONS@", bundledJvmOptions.joinToString(" "))
                    .plus("\n"),
            )
            unix.setExecutable(true, false)
            val windows = binDir.resolve("amy.bat")
            windows.writeText(windowsLauncher)

            // On Linux only. macOS signs the libraries inside the jars after this task, which changes
            // the jars and would void the cache; a Windows zip's unpacked times depend on the tool.
            if (OperatingSystem.current().isLinux) {
                val training =
                    ProcessBuilder("bash", trainScript.asFile.absolutePath, amyImageDir.get().asFile.absolutePath)
                        .redirectErrorStream(true)
                        .start()
                val output = training.inputStream.bufferedReader().readText()
                check(training.waitFor() == 0) { "Could not train amy's AOT cache:\n$output" }
                logger.lifecycle(output.trim().lines().last())
            }
        }
    }

/** What /usr/bin/amy of the .deb and .rpm runs, written for the packaging tasks. */
val linuxWrapper =
    tasks.register("linuxWrapper") {
        val template = layout.projectDirectory.file("packaging/linux/amy")
        val wrapper = layout.buildDirectory.file("linux-wrapper/amy")
        inputs.file(template)
        inputs.dir(launcherParts)
        outputs.file(wrapper)
        doLast {
            val file = wrapper.get().asFile
            file.writeText(template.asFile.readText().replace("@UTF8_LOCALE@", launcherPart("utf8-locale")))
            check(file.setExecutable(true, false)) { "Could not make $file executable" }
        }
    }

/**
 * jpackage's spec template with what amy's .rpm adds: /usr/bin/amy, and the jar times the AOT cache was
 * trained with, which jpackage's copy resets. The template also asks for a list of system
 * directories that the package must not own, and without an rpm database (Ubuntu) echoes them on one
 * line, which `comm` never matches; desktopApp's rpmSpec has the same repair.
 */
fun amyRpmSpec(
    template: String,
    wrapper: File,
): String {
    fun String.edit(
        line: String,
        change: String,
    ): String {
        check(lines().count { it == line } == 1) { "jpackage's spec template no longer has one line \"$line\"; update amyRpmSpec()" }
        return replace("\n$line\n", "\n$change\n")
    }
    val copy = "cp -r %{_sourcedir}APPLICATION_DIRECTORY/* %{buildroot}APPLICATION_DIRECTORY"
    val systemDirs = "{ rpm -ql filesystem || echo %{default_filesystem}; } | sort > %{filesystem_filelist}"
    return template
        .edit(
            copy,
            """
            $copy
            find %{buildroot}APPLICATION_DIRECTORY/lib/app -maxdepth 1 -name '*.jar' -exec touch -d @0 {} +
            install -D -m 755 "${wrapper.absolutePath}" %{buildroot}/usr/bin/amy
            """.trimIndent(),
        ).edit(systemDirs, systemDirs.replace("echo %{default_filesystem};", "echo %{default_filesystem} | tr ' ' '\\n';"))
}

fun registerJpackage(
    taskName: String,
    type: String,
    extraArgs: List<String> = emptyList(),
) = tasks.register<Exec>(taskName) {
    group = "distribution"
    description = "Run jpackage --type $type for amy."

    // The image's lib/, not installDist's: it holds the AOT cache trained on those same jars.
    dependsOn(amyImage, linuxWrapper)

    inputs.dir(amyImageDir)
    inputs.dir(jlinkRuntimeDir)
    outputs.dir(jpackageOutDir)

    val jpackageBin = javaToolBin("jpackage")
    val image = amyImageDir
    val inDir = amyImageDir.map { it.dir("lib") }
    val wrapper = linuxWrapper.map { it.outputs.files.singleFile }
    val resourceDir = layout.buildDirectory.dir("jpackage-resources")
    val finishDeb = rootProject.layout.projectDirectory.file("scripts/finish-amy-deb.sh")
    inputs.file(finishDeb)
    val runtimeDir = jlinkRuntimeDir
    val outDir = jpackageOutDir
    val versionArg = if (type == "rpm") rpmVersion else appVersion
    val extra = extraArgs

    doFirst {
        outDir.get().asFile.mkdirs()
        val resources = resourceDir.get().asFile
        check((!resources.exists() || resources.deleteRecursively()) && resources.mkdirs()) { "Could not make an empty $resources" }
        if (type == "rpm") {
            val jdk = File(jpackageBin.get()).parentFile.parentFile
            val template =
                FileSystems.newFileSystem(URI.create("jrt:/"), mapOf("java.home" to jdk.absolutePath)).use {
                    Files.readString(it.getPath("/modules/jdk.jpackage/jdk/jpackage/internal/resources/template.spec"))
                }
            resources.resolve("amy.spec").writeText(amyRpmSpec(template, wrapper.get()))
        }
        executable = jpackageBin.get()
        args(
            "--type", type,
            "--name", "amy",
            "--app-version", versionArg,
            "--vendor", "Amethyst Contributors",
            "--description", "Amethyst CLI — a non-interactive Nostr client.",
            "--input", inDir.get().asFile.absolutePath,
            "--runtime-image", runtimeDir.get().asFile.absolutePath,
            "--main-jar", mainJarName,
            "--main-class", mainClassName,
            "--resource-dir", resources.absolutePath,
            "--dest", outDir.get().asFile.absolutePath,
        )
        (bundledJvmOptions + aotOptions + "-XX:AOTCache=\$APPDIR/amy.aot" + "-Damy.native.dir=\$APPDIR/$nativeDirName").forEach { args("--java-options", it) }
        args(extra)
    }

    if (type == "deb") {
        doLast {
            val deb = outDir.get().asFile.listFiles { f -> f.name.startsWith("amy_$appVersion") && f.name.endsWith(".deb") }.orEmpty().single()
            val finish =
                ProcessBuilder("bash", finishDeb.asFile.absolutePath, image.get().asFile.absolutePath, deb.absolutePath, wrapper.get().absolutePath)
                    .redirectErrorStream(true)
                    .start()
            val output = finish.inputStream.bufferedReader().readText()
            check(finish.waitFor() == 0) { "Could not finish $deb:\n$output" }
            logger.lifecycle(output.trim())
        }
    }
}

// .deb for Debian/Ubuntu. Installs under /opt/amy/ with /opt/amy/bin/amy as
// the launcher, and /usr/bin/amy to run it. We intentionally do NOT request --linux-shortcut (no .desktop
// entry for a CLI).
registerJpackage(
    "jpackageDeb",
    "deb",
    extraArgs = listOf(
        "--linux-package-name", "amy",
        "--linux-deb-maintainer", "vitor@vitorpamplona.com",
    ),
)

// .rpm for Fedora/RHEL/openSUSE.
registerJpackage(
    "jpackageRpm",
    "rpm",
    extraArgs = listOf(
        "--linux-package-name", "amy",
        "--linux-rpm-license-type", "MIT",
    ),
)
