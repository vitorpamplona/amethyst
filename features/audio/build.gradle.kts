import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// `:features:audio` is the headless half of the listening features: music (tracks, kind 36787,
// and playlists, kind 34139), podcasts as a place to browse and publish (the Episodes and Podcasts
// feeds, a show's feed, bookmarked podcasts, trailers, the V4V split editor), and the drss.io
// reader (chapters, clip watch, history, per-show settings). It sits on top of the core
// (`:commons`) and plugs into it through `MusicFeature`, `PodcastsFeature` and `DrssFeature`
// (`AmethystFeature`s); the core never imports it. The Compose half is `:features:audioUI`.
//
// Podcast and drss notes render in every feed, so their parsing (quartz), the episode and show
// cards and the player stay in the core, behind its `EpisodeControl` port.
//
// Same targets and source-set shape as `:commons`, and the same packages
// (`com.vitorpamplona.amethyst.commons.music`, `…podcasts`, `…drss`, `…relayClient.*`), so the
// move changed no import.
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
        namespace = "com.vitorpamplona.amethyst.features.audio"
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
                // The features' ViewModels, as in :commons.
                implementation(libs.androidx.lifecycle.viewmodel)
                implementation(libs.kotlinx.collections.immutable)
                implementation(libs.androidx.collection)
                // drss's list and show settings.
                implementation(libs.kotlinx.serialization.json)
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

tasks.withType<Test>().configureEach {
    if (name == "jvmTest") jvmArgs("-Djava.awt.headless=true")
}

// iOS purity gate — shared task, see gradle/kmp-purity.gradle.kts.
apply(from = rootProject.file("gradle/kmp-purity.gradle.kts"))
