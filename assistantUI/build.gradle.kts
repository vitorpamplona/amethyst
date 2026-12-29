import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// `:assistantUI` is the Amethyst assistant's screen (AssistantScreen) and its dock panel, on top of
// `:assistant`: the chat that runs on Android on the user's own AI key, and the wording of its
// approval cards, which the desktop's coding chats (`:codingAgentsUI`) show too. Strings stay in
// `:commonsUI`'s Res. See commons/plans/2026-12-07-assistant-everywhere.md.
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.jetbrainsComposeCompiler)
    alias(libs.plugins.composeMultiplatform)
}

// Off by default: see BUILDING.md, "The web target".
val webTarget = providers.gradleProperty("amethyst.web").map(String::toBoolean).getOrElse(false)

kotlin {
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
            // Desktop start-up, as in `:commonsUI`'s jvm target: desktopApp/plans/2026-11-07-desktop-startup-performance.md
            freeCompilerArgs.addAll("-Xlambdas=class", "-Xsam-conversions=class", "-Xstring-concat=inline")
        }
    }
    android {
        namespace = "com.vitorpamplona.amethyst.assistant.ui"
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
                api(project(":assistant"))
                api(project(":commonsUI"))
                implementation(libs.quartz)
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.json)
                implementation(libs.coil.compose)
                implementation(libs.jetbrains.compose.ui)
                implementation(libs.jetbrains.compose.foundation)
                implementation(libs.jetbrains.compose.runtime)
                implementation(libs.jetbrains.compose.material3)
                implementation(libs.jetbrains.compose.components.resources)
                implementation(libs.androidx.lifecycle.viewmodel)
                implementation(libs.androidx.lifecycle.runtime.compose)
                implementation(libs.markdown.ui)
                implementation(libs.markdown.ui.material3)
            }
        }
        jvmTest {
            dependencies {
                implementation(libs.kotlin.test)
                implementation(libs.kotlinx.coroutines.test)
                implementation(compose.desktop.currentOs)
            }
        }
    }
}
