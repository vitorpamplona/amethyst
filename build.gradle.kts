import com.android.build.gradle.tasks.GenerateResValues
import com.diffplug.gradle.spotless.SpotlessExtensionPredeclare
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnLockMismatchReport
import org.jetbrains.kotlin.gradle.targets.wasm.binaryen.BinaryenEnvSpec
import org.jetbrains.kotlin.gradle.targets.wasm.binaryen.BinaryenPlugin
import org.jetbrains.kotlin.gradle.targets.wasm.nodejs.WasmNodeJsEnvSpec
import org.jetbrains.kotlin.gradle.targets.wasm.nodejs.WasmNodeJsPlugin
import org.jetbrains.kotlin.gradle.targets.wasm.yarn.WasmYarnPlugin
import org.jetbrains.kotlin.gradle.targets.wasm.yarn.WasmYarnRootEnvSpec
import org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask
import java.util.Properties

// Local SonarQube analysis is opt-in: it activates only when `sonar.host.url`
// is present in local.properties (gitignored) AND a sonar task was requested,
// so neither developers who haven't opted in nor ordinary builds/IDE syncs of
// opted-in developers resolve or apply the scanner plugin. The Kotlin DSL
// compiles this buildscript {} section in an earlier stage that can't see the
// file's imports (hence the qualified Properties) or share code with the body,
// but it can publish values — the gate is computed once here and read below
// via the project's extra properties.
buildscript {
    val localProperties = File(rootDir, "local.properties")
    val sonarProperties =
        java.util.Properties().apply {
            if (localProperties.exists()) localProperties.inputStream().use { load(it) }
        }
    extra.set("sonarProperties", sonarProperties)
    val sonarEnabled =
        sonarProperties.getProperty("sonar.host.url") != null &&
            gradle.startParameter.taskNames.any { it.substringAfterLast(":") in setOf("sonar", "sonarqube") }
    extra.set("sonarEnabled", sonarEnabled)
    if (sonarEnabled) {
        repositories {
            gradlePluginPortal()
        }
        dependencies {
            // LGPL-3.0, build-time only — never linked into shipped artifacts.
            classpath(libs.sonarqube.gradle.plugin)
        }
    }
}

plugins {
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidLibrary) apply false
    alias(libs.plugins.jetbrainsKotlinJvm) apply false
    alias(libs.plugins.androidBenchmark) apply false
    alias(libs.plugins.diffplugSpotless)
    alias(libs.plugins.googleServices) apply false
    alias(libs.plugins.jetbrainsComposeCompiler) apply false
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.androidKotlinMultiplatformLibrary) apply false
    alias(libs.plugins.serialization)
    alias(libs.plugins.googleKsp) apply false
}

// Shared app version for all subprojects — read from gradle/libs.versions.toml.
// Android versionCode is the `appCode` entry in the same catalog (must be monotonic int).
// Desktop packageVersion inherits via project.version in desktopApp/build.gradle.kts.
val appVersion = libs.versions.app.get()

// The version name every app shows (Android's versionName, the iOS drawer footer): the catalog's
// `app`, plus the branch when it is not main/master, so a test build says which branch it is.
fun currentGitBranch(): String =
    try {
        val git =
            providers.exec {
                commandLine("git", "rev-parse", "--abbrev-ref", "HEAD")
                workingDir = rootDir
                isIgnoreExitValue = true
            }
        if (git.result.get().exitValue != 0) "unknown" else git.standardOutput.asText.get().trim()
    } catch (e: Exception) {
        println("Could not determine git branch: ${e.message}")
        "unknown"
    }

fun appVersionNameFor(baseVersion: String): String {
    val currentBranch = currentGitBranch()
    if (currentBranch == "main" || currentBranch == "master" || currentBranch == "unknown" || currentBranch == "HEAD") {
        return baseVersion
    }
    // Clean branch name for version (replace special characters), at most 20 characters.
    val cleanBranch = currentBranch.replace(Regex("[^a-zA-Z0-9\\-_]"), "-").take(20)
    return "$baseVersion-$cleanBranch"
}

extra.set("appVersionName", appVersionNameFor(appVersion))

allprojects {
    version = appVersion

    // The browser build's tools come from the sites settings.gradle.kts names, not from repositories
    // Kotlin's plugin adds to the project.
    plugins.withType<WasmNodeJsPlugin> { the<WasmNodeJsEnvSpec>().downloadBaseUrl.set(provider { null }) }
    plugins.withType<WasmYarnPlugin> {
        the<WasmYarnRootEnvSpec>().apply {
            downloadBaseUrl.set(provider { null })
            // The npm packages in the page that holds the user's keys are those of the committed
            // kotlin-js-store/wasm/yarn.lock, and a build that would take others stops.
            yarnLockMismatchReport.set(YarnLockMismatchReport.FAIL)
            reportNewYarnLock.set(true)
            yarnLockAutoReplace.set(false)
            ignoreScripts.set(true)
        }
    }
    plugins.withType<BinaryenPlugin> { the<BinaryenEnvSpec>().downloadBaseUrl.set(provider { null }) }

    configurations.configureEach {
        resolutionStrategy.cacheChangingModulesFor(0, "seconds")
    }

    apply(plugin = "com.diffplug.spotless")

    if (project === rootProject) {
        // Declaring a format on `spotlessPredeclare` is what turns predeclaration on (resolving
        // the formatter deps from the root project's repositories); the old
        // `spotless { predeclareDeps() }` switch is deprecated and did nothing more.
        configure<SpotlessExtensionPredeclare> {
            kotlin {
                ktlint("1.8.0")
            }
        }
    } else {
        spotless {
            kotlin {
                target("src/**/*.kt")
                // Third-party sources vendored verbatim keep their own license header and
                // formatting. Stamping our MIT header onto someone else's Apache-2.0 file
                // would misstate its provenance, and reformatting it would make the next
                // re-vendor a merge conflict instead of a copy.
                targetExclude("src/main/java/zxingcpp/**/*.kt")

                ktlint("1.8.0")
                licenseHeaderFile(
                    rootProject.file(".spotless/copyright.kt"),
                    "@file:|package|import|class|object|sealed|open|interface|abstract ",
                )
            }

            kotlinGradle {
                target("*.gradle.kts")
            }
        }
    }
}

// Compiler warnings are errors in every compilation (all targets, tests included), on by default so
// local builds, the pre-push hook and CI share one set of compiler arguments (flipping it
// recompiles everything). `-PwarningsAsErrors=false` turns it off locally while iterating.
val warningsAsErrors =
    providers
        .gradleProperty("warningsAsErrors")
        .map { it.toBoolean() }
        .orElse(true)

subprojects {
    tasks.withType<KotlinCompilationTask<*>>().configureEach {
        compilerOptions.allWarningsAsErrors.set(warningsAsErrors)
    }
    tasks.withType<JavaCompile>().configureEach {
        if (warningsAsErrors.get()) options.compilerArgs.add("-Werror")
    }

    // mockk attaches its agent at runtime, which appends to the boot class path, and a JVM on the
    // default class-data-sharing archive then prints "Sharing is only supported for boot loader
    // classes because bootstrap classpath has been appended" in every test run that mocks.
    // Test JVMs gain nothing measurable from CDS, so they run without it.
    tasks.withType<Test>().configureEach {
        jvmArgs("-Xshare:off")
        // JDK 21 and later warn when an agent attaches to a running JVM, which is how mockk loads its own.
        jvmArgs("-XX:+EnableDynamicAgentLoading")
        // JDK 24 and later warn in every test run that a class path library loads native code
        // (secp256k1, Skiko, JNA, SQLite) or calls sun.misc.Unsafe's memory methods (mockk's
        // ByteBuddy). Both are the libraries' own design, so tests allow them, as desktopApp does
        // for the app. Tests run on the JDK Gradle runs on; JDK 21 has no
        // --sun-misc-unsafe-memory-access.
        if (JavaVersion.current().isCompatibleWith(JavaVersion.VERSION_24)) {
            jvmArgs("--enable-native-access=ALL-UNNAMED", "--sun-misc-unsafe-memory-access=allow")
        }
        // macOS: a test that starts AWT (Compose, ImageIO, a JFrame) would make its JVM an app with
        // a Dock icon and an app switcher entry, and bring it to the front, taking the focus from
        // whatever the person is typing in. A UI element keeps AWT working without any of that.
        // Ignored on other systems.
        systemProperty("apple.awt.UIElement", "true")
        // No test runs the developer's `gh`, signed in as them: GitHubPullRequests.find() finds
        // none, so code that looks it up behaves as if it isn't installed, at once and offline. A
        // test that exercises `gh` passes its own and stubs GitHubPullRequests.runGh. The opt-in
        // live container tests (AGENT_CONTAINER_LIVE=1) are the exception: they check the GitHub
        // proxy with the real login.
        if (providers.environmentVariable("AGENT_CONTAINER_LIVE").orNull != "1") {
            environment("AMETHYST_NO_GH", "1")
        }
        // Benchmarks measure, they don't check: they cost ~5 min of every run (RichTextParserBenchmark
        // alone ~95 s) and catch nothing a test doesn't. Opt in with `-Pbenchmarks`, e.g.
        // `./gradlew :commons:jvmTest -Pbenchmarks --tests "*RichTextParserBenchmark"`.
        // A `--tests` filter that names a benchmark opts in too, so the documented commands still run.
        // Task names don't count: the pre-push hook and CI request tasks named after the benchmark
        // build type (`:amethyst:assembleBenchmark`) beside the tests.
        val requestedArgs = gradle.startParameter.taskNames
        val benchmarkRequested =
            project.hasProperty("benchmarks") ||
                requestedArgs.any { it.startsWith("--tests=") && "Bench" in it } ||
                requestedArgs.zipWithNext().any { (option, value) -> option == "--tests" && "Bench" in value }
        if (!benchmarkRequested) {
            filter {
                excludeTestsMatching("*Benchmark")
                excludeTestsMatching("*BenchmarkTest")
                excludeTestsMatching("*Bench")
            }
        }
    }

    afterEvaluate {
        // The Kotlin Multiplatform plugin never registers a plain `test` task: it creates one
        // task per target (jvmTest, androidUnitTest, linuxX64Test, ...) plus the `allTests`
        // aggregate. A root `./gradlew test` therefore runs `test` only in the Java/Android
        // modules that own one and *silently* skips every KMP module - Gradle only errors when
        // no project at all has the task, and four of them do, so it exits 0 looking healthy.
        // That hid ~8k tests (quartz, commons, commonsUI, quic, nestsClient), which
        // is most of this repo's suite. Register the alias so the documented command means what
        // it says.
        //
        // It maps to jvmTest, not allTests, on purpose: allTests also drags in androidUnitTest
        // and the native targets, half of which cannot run on a given host (macosArm64Test on
        // Linux) and all of which change what `test` costs. jvmTest is exactly what the
        // pre-push hook and CI already run for these modules, so the alias matches the coverage
        // they expect rather than inventing a third definition of "the tests".
        //
        // The flip side: a KMP module's non-JVM targets stay outside `test` (CI names the ones
        // it runs, like :commonsUI:testAndroidHostTest). quartz, whose androidHostTest suite was
        // the reason this is not allTests, now lives in vitorpamplona/quartz.
        if (plugins.hasPlugin("org.jetbrains.kotlin.multiplatform") &&
            tasks.findByName("test") == null &&
            tasks.findByName("jvmTest") != null
        ) {
            tasks.register("test") {
                group = "verification"
                description = "Runs the JVM unit tests for this Kotlin Multiplatform module."
                dependsOn("jvmTest")
            }
        }

        // Formatting is not part of the build. spotlessApply used to hang off every module's
        // preBuild, which put ktlint in front of every compile (about 3 min of a cold build) and
        // had the build rewrite its own sources while it ran. The pre-commit hook and CI's lint
        // job run spotlessCheck, and the agents' hooks run spotlessApply; by hand it is
        // `./gradlew spotlessApply`.
    }
}

// Second half of the opt-in local SonarQube support gated above in buildscript {}.
// All sonar.* entries in local.properties are forwarded as system properties, so
// `./gradlew sonar` behaves exactly like passing them via -Dsonar.xxx=... on the
// command line. sonar.projectKey/projectName default to the root project name
// ("Amethyst") and only need overriding in local.properties if desired.
val sonarEnabled = extra["sonarEnabled"] as Boolean
if (sonarEnabled) {
    val sonarProperties = extra["sonarProperties"] as Properties
    apply(plugin = "org.sonarqube")

    sonarProperties
        .stringPropertyNames()
        .filter { it.startsWith("sonar.") }
        .forEach { System.setProperty(it, sonarProperties.getProperty(it)) }

    // The scanner's sonarResolver task reads AGP's generated-res-values provider
    // but doesn't depend on the task that produces it — wire it up in every
    // module that has both (today only :amethyst enables resValues, but the
    // scanner defect is module-agnostic).
    subprojects {
        tasks.named { it == "sonarResolver" }.configureEach {
            dependsOn(tasks.withType<GenerateResValues>())
        }
    }
}

// Installs .git-hooks/dispatch.sh as the pre-commit and pre-push hooks. The dispatcher runs the
// checkout's own .git-hooks/<hook>, so every worktree runs its branch's version of the hooks.
val installGitHook = tasks.register<Copy>("installGitHook") {
    val dotGit = File(rootProject.rootDir, ".git")
    val hooksDir: File = if (dotGit.isFile) {
        // Git worktree: .git is a file with "gitdir: <path>". Git reads hooks from the main
        // repository's .git/hooks, which the worktree's gitdir names in its `commondir` file;
        // a hook copied into the worktree's own gitdir never runs. Both paths may be relative
        // (`git worktree add --relative-paths`): to the worktree, and to the gitdir. A relative
        // java.io.File would resolve against the Gradle daemon's working directory instead.
        val gitDir = rootProject.rootDir.resolve(dotGit.readText().trim().removePrefix("gitdir: ")).normalize()
        val commonDir = File(gitDir, "commondir").takeIf { it.isFile }?.let { gitDir.resolve(it.readText().trim()).normalize() } ?: gitDir
        File(commonDir, "hooks")
    } else {
        File(dotGit, "hooks")
    }
    val dispatcher = File(rootProject.rootDir, ".git-hooks/dispatch.sh")
    from(dispatcher) { rename { "pre-commit" } }
    from(dispatcher) { rename { "pre-push" } }
    into(hooksDir)
    filePermissions { unix("0777") }
}
tasks.getByPath(":amethyst:preBuild").dependsOn(installGitHook)
