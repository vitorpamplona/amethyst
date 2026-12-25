import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// `:commonsBase` is the bottom of the shared layer: what every other shared module needs and that
// needs none of them. Utilities (`util`, with its expect/actuals per platform), the user-notice
// catalog (`notices`), defaults, the NIP-46 domain types, the encrypted append log and the emoji
// coder, plus the few model and action types those name (`ImmutableListOfLists`,
// `Bolt12ZapFailure`, `ConcordPinOutcome`). It also holds the image generators and hash codecs:
// the DECK-0003 Simple Nostr Object rasterizer and default avatar (`sno`), BlurHash (`blurhash`,
// with the `PlatformImage` expect class the decoders draw into) and ThumbHash (`thumbhash`); their
// Compose half (Robohash) is `:avatarsUI`. Nothing here imports `:commons`; `:commons` exposes
// this module with `api`, so its consumers see no change.
//
// Same packages as before the split (`com.vitorpamplona.amethyst.commons.*`): no import changed.
// core/commons/plans/2026-12-12-split-commons-into-repos.md, Phase 1.
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    // For @StabilityInferred on every class, as in :commons (see the note there).
    alias(libs.plugins.jetbrainsComposeCompiler)
}

kotlin {
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
            freeCompilerArgs.addAll("-Xlambdas=class", "-Xsam-conversions=class", "-Xstring-concat=inline")
        }
    }

    android {
        namespace = "com.vitorpamplona.amethyst.commons.base"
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
        // BlurhashTest decodes real images with BitmapFactory.
        withDeviceTest {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
    }

    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain {
            dependencies {
                api(libs.quartz)
                implementation(libs.crypto)
                // `api`: paths and file systems cross into :commons (FileSystemExt, SystemFileSystem).
                api(libs.okio)
                api(libs.kotlinx.collections.immutable)
                implementation(libs.kotlinx.serialization.json)
                implementation(libs.androidx.collection)
                // @Stable / @Immutable on the shared types.
                implementation(libs.jetbrains.compose.runtime)
            }
        }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
                implementation(libs.kotlinx.coroutines.test)
            }
        }

        // Shared JVM code for both Android and Desktop
        val jvmAndroid =
            create("jvmAndroid") {
                dependsOn(commonMain.get())
            }

        jvmMain {
            dependsOn(jvmAndroid)
        }

        androidMain {
            dependsOn(jvmAndroid)
            dependencies {
                implementation(libs.androidx.core.ktx)
            }
        }

        val iosMain =
            create("iosMain") {
                dependsOn(commonMain.get())
            }
        getByName("iosArm64Main").dependsOn(iosMain)
        getByName("iosSimulatorArm64Main").dependsOn(iosMain)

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
        getByName("androidDeviceTest") {
            dependencies {
                implementation(libs.androidx.junit)
            }
        }
    }
}

tasks.withType<Test>().configureEach {
    if (name == "jvmTest") jvmArgs("-Djava.awt.headless=true")
}

// iOS purity gate — shared task, see gradle/kmp-purity.gradle.kts.
apply(from = rootProject.file("gradle/kmp-purity.gradle.kts"))
