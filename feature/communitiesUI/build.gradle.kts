import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// `:feature:communitiesUI` is the Compose half of NIP-72 moderated communities: the Communities
// list screen and its top bar, one community's screen (posts and moderation queue), the new and
// edit community forms with the NIP-9B rules editor, the new-post and new-community buttons, the
// Communities tab's bottom-bar preload, and the community subscription a reply composer into a
// community mounts so its rules load. It sits on top of the shared UI (`:commonsUI`) and
// `:feature:communities`, and plugs into the shell through `CommunitiesUiFeature` (an
// `AmethystUiFeature`) that each front end installs at start-up; the shell never imports it.
//
// Its strings are its own catalog (src/commonMain/composeResources, every locale that had them),
// generated as `com.vitorpamplona.amethyst.commons.communities.resources.Res` (imported as
// `CommunitiesRes`). Strings the shell shares (the Communities tab's name, "Edit community" on the
// community card, Cancel, Save, ...) stay in `:commonsUI`'s.
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.jetbrainsComposeCompiler)
    alias(libs.plugins.composeMultiplatform)
}

kotlin {
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
            freeCompilerArgs.addAll("-Xlambdas=class", "-Xsam-conversions=class", "-Xstring-concat=inline")
        }
    }

    android {
        namespace = "com.vitorpamplona.amethyst.feature.communities.ui"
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
        androidResources.enable = true
    }

    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain {
            dependencies {
                api(project(":feature:communities"))
                api(project(":commonsUI"))
                api(libs.quartz)
                implementation(libs.jetbrains.compose.ui)
                implementation(libs.jetbrains.compose.foundation)
                implementation(libs.jetbrains.compose.runtime)
                implementation(libs.jetbrains.compose.material3)
                implementation(libs.jetbrains.compose.components.resources)
                // The community form's cover picker (AsyncImage), as in :commonsUI.
                implementation(libs.coil.compose)
                implementation(libs.androidx.lifecycle.viewmodel)
                implementation(libs.androidx.lifecycle.runtime.compose)
                implementation(libs.kotlinx.collections.immutable)
            }
        }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
            }
        }

        getByName("jvmTest") {
            dependencies {
                implementation(libs.secp256k1.kmp.jni.jvm)
            }
        }
    }
}

// The legacy-language folder aliases (values-in served as values-id too): see that script.
apply(from = rootProject.file("gradle/compose-resources-aliases.gradle.kts"))

compose.resources {
    publicResClass = true
    packageOfResClass = "com.vitorpamplona.amethyst.commons.communities.resources"
    generateResClass = always
    customDirectory(
        sourceSetName = "commonMain",
        directoryProvider = layout.dir(tasks.named<Sync>("aliasLegacyLanguageFolders").map { it.destinationDir }),
    )
}

// iOS purity gate — shared task, see gradle/kmp-purity.gradle.kts.
apply(from = rootProject.file("gradle/kmp-purity.gradle.kts"))
