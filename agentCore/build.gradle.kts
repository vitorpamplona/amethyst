import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// What every coding agent the app drives has in common (the events, tools, approvals and
// transcripts of `claudeCodeClient` and `codexClient`), and what the Amethyst assistant needs to
// run on any of them. Kept free of Amethyst and Nostr types.
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.serialization)
}

// Multiplatform so the Amethyst assistant can run on Android on the user's AI key: the protocol
// types (events, tools, approvals, transcripts) are shared; starting processes, containers,
// walking file trees and shrinking images with java.awt are the desktop's (jvmMain).
kotlin {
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

    sourceSets {
        commonMain {
            dependencies {
                implementation(libs.kotlin.stdlib)
                api(libs.kotlinx.coroutines.core)
                api(libs.kotlinx.serialization.json)
            }
        }
        jvmTest {
            dependencies {
                implementation(libs.kotlin.test)
            }
        }
    }
}
