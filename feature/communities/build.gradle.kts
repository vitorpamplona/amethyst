import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// `:feature:communities` is the headless half of NIP-72 moderated communities: the Communities
// list feed filter, one community's posts and moderation-queue feed filters and their ViewModels,
// and the relay subscriptions (the list's, and one community's posts, approvals and NIP-9B rules).
// It sits on top of the core (`:commons`) and plugs into it through `CommunitiesFeature` (an
// `AmethystFeature`); the core never imports it. The Compose half is `:feature:communitiesUI`.
//
// Same targets and source-set shape as `:commons`, and the same packages
// (`com.vitorpamplona.amethyst.commons.communities`, `…relayClient.communities`), so the move
// changed no import. What the core still reads stays there: the account's community follow list
// (`model.nip72Communities`), the rules lookup the reply composer validates against, the
// "all communities" top-bar filters every feed's subscription uses (`model.topNavFeeds`), and the
// Discover tab's community feed.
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
        namespace = "com.vitorpamplona.amethyst.feature.communities"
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
