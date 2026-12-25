import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// `:avatarsUI` is the Compose half of the avatar generators: Robohash, the default avatar drawn
// from a pubkey's hash out of ~100 vector parts (`ImageVector`s, so it needs Compose UI). It
// imports nothing of `:commons` or `:commonsUI`, nor of `:commonsBase`; `:commonsUI` exposes it with
// `api`, so no consumer changed. The headless codecs are `:commonsBase`.
//
// Same package as before the split (`com.vitorpamplona.amethyst.commons.robohash`): no import
// changed. core/commons/plans/2026-12-12-split-commons-into-repos.md, Phase 1.
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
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
        namespace = "com.vitorpamplona.amethyst.avatars.ui"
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

    sourceSets {
        commonMain {
            dependencies {
                // Hex and Log.
                implementation(libs.quartz)
                // sha256 of the seed.
                implementation(libs.crypto)
                // `api`: the parts are ImageVectors painted with SolidColors.
                api(libs.jetbrains.compose.runtime)
                api(libs.jetbrains.compose.ui)
                implementation(libs.jetbrains.compose.foundation)
                implementation(libs.jetbrains.compose.ui.tooling.preview)
                // LruCache (KMP) for the assembled robots.
                implementation(libs.androidx.collection)
            }
        }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
            }
        }
    }
}

// iOS purity gate — shared task, see gradle/kmp-purity.gradle.kts.
apply(from = rootProject.file("gradle/kmp-purity.gradle.kts"))
