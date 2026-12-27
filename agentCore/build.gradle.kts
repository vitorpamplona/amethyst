import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// What every coding agent the app drives has in common (the events, tools, approvals and
// transcripts of `claudeCodeClient` and `codexClient`), and what the Amethyst assistant needs to
// run on any of them. Kept free of Amethyst and Nostr types.
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.serialization)
}

// Off by default: see BUILDING.md, "The web target".
val webTarget = providers.gradleProperty("amethyst.web").map(String::toBoolean).getOrElse(false)

// Multiplatform so the Amethyst assistant can run on Android on the user's AI key: the protocol
// types (events, tools, approvals, transcripts) are shared; starting processes, containers,
// walking file trees and shrinking images with java.awt are the desktop's (jvmMain). iOS runs the
// assistant too, so commonMain stays free of JDK types: a path is an AgentFile (java.io.File on the
// JVM and Android, jvmAndroid) and I/O errors are okio's IOException (java.io's on the JVM).
kotlin {
    compilerOptions {
        // AgentFile is an expect class (java.io.File on the JVM and Android).
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
        }
    }
    android {
        namespace = "com.vitorpamplona.agents"
        compileSdk {
            version =
                release(libs.versions.android.compileSdk.get().toInt()) {
                    minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
                }
        }
        minSdk =
            libs.versions.android.minSdk
                .get()
                .toInt()
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
        }
    }

    iosArm64()
    iosSimulatorArm64()

    // The browser, only with -Pamethyst.web=true (BUILDING.md, "The web target").
    if (webTarget) {
        @OptIn(ExperimentalWasmDsl::class)
        wasmJs { browser() }
    }

    sourceSets {
        commonMain {
            dependencies {
                implementation(libs.kotlin.stdlib)
                // Apache-2.0, already in commons: IOException in common code.
                api(libs.okio)
                api(libs.kotlinx.coroutines.core)
                api(libs.kotlinx.serialization.json)
            }
        }
        val jvmAndroid =
            create("jvmAndroid") {
                dependsOn(commonMain.get())
            }
        jvmMain.get().dependsOn(jvmAndroid)
        androidMain.get().dependsOn(jvmAndroid)
        // A path only, where no agent program runs: iOS and the web.
        val nonJvmMain =
            create("nonJvmMain") {
                dependsOn(commonMain.get())
            }
        val iosMain =
            create("iosMain") {
                dependsOn(nonJvmMain)
            }
        getByName("iosArm64Main").dependsOn(iosMain)
        getByName("iosSimulatorArm64Main").dependsOn(iosMain)
        if (webTarget) getByName("wasmJsMain").dependsOn(nonJvmMain)
        jvmTest {
            dependencies {
                implementation(libs.kotlin.test)
            }
        }
    }
}
