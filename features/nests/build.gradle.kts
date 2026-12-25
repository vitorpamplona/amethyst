import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// `:features:nests` is the headless half of Nests, the NIP-53 audio rooms (kind 30312 meeting
// spaces): the Nests feed filter and its relay subscriptions, one room's subscription (chat,
// presence, reactions, admin commands) and its liveness probe, and the room's state holder
// (`NestViewModel`, with its speaker catalog, participant grid and the audio-focus and network
// buses the platform shims feed). It sits on top of the core (`:commons`) and the MoQ client
// (`:nestsClient`), and plugs into the core through `NestsFeature` (an `AmethystFeature`); the
// core never imports it. The Compose half is `:features:nestsUI`.
//
// Same targets and source-set shape as `:commons`, and the same packages
// (`com.vitorpamplona.amethyst.commons.nests`, `…relayClient.nests`, `…viewmodels`), so the move
// changed no import. What the core still reads stays there: the account's Nests server list
// (`model.nip53NestsServers`), the routes and the bottom-bar item.
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    // For @StabilityInferred on every class, as in :commons (see the note there).
    alias(libs.plugins.jetbrainsComposeCompiler)
    // RoomSpeakerCatalog is @Serializable, as it was in :commons.
    alias(libs.plugins.serialization)
}

kotlin {
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
            freeCompilerArgs.addAll("-Xlambdas=class", "-Xsam-conversions=class", "-Xstring-concat=inline")
        }
    }

    android {
        namespace = "com.vitorpamplona.amethyst.features.nests"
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
                // The audio-rooms client behind NestViewModel (MoQ-lite over quic-kmp's
                // WebTransport, the Opus/audio ports). `api` because NestViewModel's constructor
                // and state take its types, as `:commons` had it before the move.
                api(project(":nestsClient"))
                api(libs.quartz)
                implementation(libs.jetbrains.compose.runtime)
                implementation(libs.androidx.lifecycle.viewmodel)
                implementation(libs.kotlinx.collections.immutable)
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

// iOS purity gate — shared task, see gradle/kmp-purity.gradle.kts.
apply(from = rootProject.file("gradle/kmp-purity.gradle.kts"))
