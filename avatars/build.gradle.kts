import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// `:avatars` is the headless half of the image generators and hash codecs: the DECK-0003 Simple
// Nostr Object rasterizer and default avatar (`sno`), BlurHash (`blurhash`, with the
// `PlatformImage` expect class the decoders draw into) and ThumbHash (`thumbhash`). It sits below
// the core and imports none of it: `:commons` exposes it with `api`, so no consumer changed. No
// Compose and no `:commonsBase`, so `amy` or a bot can use the codecs alone. The Compose half
// (Robohash) is `:avatarsUI`. Next stop: the `avatars-kmp` repo.
//
// Same packages as before the split (`com.vitorpamplona.amethyst.commons.*`): no import changed.
// commons/plans/2026-12-12-split-commons-into-repos.md, Phase 1.
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
}

kotlin {
    compilerOptions {
        // PlatformImage is an expect class.
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
            freeCompilerArgs.addAll("-Xlambdas=class", "-Xsam-conversions=class", "-Xstring-concat=inline")
        }
    }

    android {
        namespace = "com.vitorpamplona.amethyst.avatars"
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
                // `api`: the sno rasterizer takes quartz's SnoPayload.
                api(libs.quartz)
                // LruCache (KMP) for the cosine tables.
                implementation(libs.androidx.collection)
            }
        }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
            }
        }

        androidMain {
            dependencies {
                // Bitmap.scale in the Android PlatformImage.
                implementation(libs.androidx.core.ktx)
            }
        }

        // The default hierarchy template is off (gradle.properties): the iOS actuals' source set.
        val iosMain =
            create("iosMain") {
                dependsOn(commonMain.get())
            }
        getByName("iosArm64Main").dependsOn(iosMain)
        getByName("iosSimulatorArm64Main").dependsOn(iosMain)

        getByName("androidHostTest") {
            dependencies {
                implementation(libs.junit)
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
