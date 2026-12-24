import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.api.tasks.testing.logging.TestLogEvent
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.time.Duration

// `:codingAgents` is the headless half of the desktop's coding-agent and device screens: the Claude
// Code and Codex sessions (claudecode/), their containers and git workspaces, and the Android
// devices and iOS simulators beside a chat (devices/). Desktop only: Android can't run the CLIs,
// and `amy` doesn't drive them. It used to live in `:commons`'s jvmMain, which made every
// `:commons` consumer (the CLI included) compile against and ship the agent and device clients.
// Its Compose screens are in `:codingAgentsUI`. Packages are unchanged by the move.
plugins {
    alias(libs.plugins.jetbrainsKotlinJvm)
    // For the same reason `:commons` keeps it: @StabilityInferred on these classes lets the
    // screens in `:codingAgentsUI` treat them as stable.
    alias(libs.plugins.jetbrainsComposeCompiler)
    alias(libs.plugins.serialization)
}

sourceSets {
    main {
        kotlin.srcDir("src/jvmMain/kotlin")
        resources.srcDir("src/jvmMain/resources")
    }
    test {
        kotlin.srcDir("src/jvmTest/kotlin")
    }
}

// Java 21 bytecode on the JDK Gradle runs on, like `:desktopApp`.
java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
        // Desktop start-up, as in `:commons`'s jvm target: desktopApp/plans/2026-11-07-desktop-startup-performance.md
        freeCompilerArgs.addAll("-Xlambdas=class", "-Xsam-conversions=class", "-Xstring-concat=inline")
    }
}

dependencies {
    // Account, the git models, the relay client: everything this code builds on.
    api(project(":commons"))
    // The Amethyst assistant's tools, cards, transcript and key backend, shared with Android.
    api(project(":assistant"))

    // Drives the user's installed Claude Code and Codex CLIs (claudecode/). `api` because the
    // sessions' state hands out their types.
    api(project(":claudeCodeClient"))
    api(project(":codexClient"))
    // The Android devices beside a coding chat: adb, the emulator's gRPC screen and input.
    api(project(":androidDeviceClient"))
    // The iOS simulators beside it, on a Mac: simctl, and idb's companion over gRPC.
    api(project(":iosSimulatorClient"))

    implementation(libs.quartz)
    // The messages tools read the account's Marmot groups (MarmotManager); `:commons` keeps both
    // bindings as `implementation`.
    implementation(libs.marmot)
    implementation(libs.cordn)
    implementation(libs.crypto)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.jetbrains.compose.runtime)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.okio)
    // The certificate authority the agent containers' proxy signs api.github.com with, so it can
    // add the user's token to gh's calls (claudecode/containers/AgentCertificates). Apache-2.0,
    // OkHttp's own; was `:commons`'s jvmMain dependency.
    implementation(libs.okhttp.tls)
    // Lists the headlines of the agent's front page (ObserverToolServer.sectionsOf); already
    // `:commons`'s jvmAndroid dependency (MIT).
    implementation(libs.jsoup)

    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp)
    // A real GRASP server for the Nostr merge tests.
    testImplementation(project(":geode"))
    // Tests that sign events with a real key.
    testImplementation(libs.secp256k1.kmp.jni.jvm)
}

tasks.withType<Test>().configureEach {
    jvmArgs("-Djava.awt.headless=true")
    // These tests run real git, real GRASP servers and real processes, so a stuck one waits forever.
    // On CI's slow macOS runner one did, and the job was cancelled at its 60 minutes with no report
    // and no name: the whole suite runs in about 5 minutes locally and under 26 there. Failing the
    // task first leaves the reports to upload, and logging each test's start names the one stuck.
    timeout.set(Duration.ofMinutes(35))
    testLogging {
        events(TestLogEvent.STARTED, TestLogEvent.FAILED, TestLogEvent.SKIPPED)
        exceptionFormat = TestExceptionFormat.FULL
    }
}
