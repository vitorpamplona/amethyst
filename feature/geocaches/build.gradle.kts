import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// `:feature:geocaches` is the headless half of geocaching (NIP-CC): the Nearby, Hunts, Finds and
// Mine feed filters, the relay subscriptions behind them, and the ViewModels of the new-cache,
// new-hunt and log-a-find forms. It sits on top of the core (`:commons`) and plugs into it through
// `GeocachesFeature` (an `AmethystFeature`); the core never imports it. The Compose half is
// `:feature:geocachesUI`; the assistant's feed tool reads its filters too.
//
// Same targets and source-set shape as `:commons`, and the same packages
// (`com.vitorpamplona.amethyst.commons.geocaches`, `...relayClient.geocaches`), so the move changed
// no import.
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    // For @StabilityInferred on every class, as in :commons (see the note there).
    alias(libs.plugins.jetbrainsComposeCompiler)
}

kotlin {
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
            freeCompilerArgs.addAll("-Xlambdas=class", "-Xsam-conversions=class", "-Xstring-concat=inline")
        }
    }

    android {
        namespace = "com.vitorpamplona.amethyst.feature.geocaches"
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
        withHostTest {
            isReturnDefaultValues = true
        }
    }

    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain {
            dependencies {
                api(project(":commons"))
                api(libs.quartz)
                implementation(libs.jetbrains.compose.runtime)
                implementation(libs.androidx.lifecycle.viewmodel)
                implementation(libs.kotlinx.collections.immutable)
            }
        }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
                implementation(libs.kotlinx.coroutines.test)
            }
        }

        getByName("jvmTest") {
            dependencies {
                implementation(libs.secp256k1.kmp.jni.jvm)
            }
        }

        getByName("androidHostTest") {
            dependencies {
                implementation(libs.junit)
                implementation(libs.secp256k1.kmp.jni.jvm)
            }
        }
    }
}

// iOS purity gate — shared task, see gradle/kmp-purity.gradle.kts.
apply(from = rootProject.file("gradle/kmp-purity.gradle.kts"))
