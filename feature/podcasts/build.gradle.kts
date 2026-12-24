import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// `:feature:podcasts` is the headless half of podcasts as a place to browse and publish: the
// Episodes and Podcasts feed filters, one show's feed, bookmarked podcasts, their relay
// subscriptions, trailer audio, the V4V split editor's state and RFC 2822 dates. It sits on top of
// the core (`:commons`) and plugs into it through `PodcastsFeature` (an `AmethystFeature`); the
// core never imports it. The Compose half is `:feature:podcastsUI`.
//
// Podcast notes render in every feed, so their parsing (quartz) and the episode and show cards,
// chapters, transcripts and the player stay in the core; so does the preview-text fetch the cards
// and the NIPs screen share (`podcasts/PreviewTextFetch.kt`, `PodcastRemoteContent`).
//
// Same targets and source-set shape as `:commons`, and the same packages
// (`com.vitorpamplona.amethyst.commons.podcasts`, `…relayClient.podcasts`,
// `…bookmarkgroups.podcasts`), so the move changed no import.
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
        namespace = "com.vitorpamplona.amethyst.feature.podcasts"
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
                implementation(libs.kotlinx.collections.immutable)
                // The show and bookmark feed ViewModels, as in :commons.
                implementation(libs.androidx.lifecycle.viewmodel)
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
