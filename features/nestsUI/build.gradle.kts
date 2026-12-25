import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// `:features:nestsUI` is the Compose half of Nests, the NIP-53 audio rooms: the Nests feed screen
// and its top bar, the create and edit room sheets, the lobby, the room itself (stage, participants
// grid, hand-raise queue, chat panel, reactions and zaps, full-screen and picture-in-picture
// layouts, the host's participant actions), the Nests servers settings screen, the room's relay
// subscriptions and the Nests tab's bottom-bar preload. It sits on top of the shared UI
// (`:commonsUI`) and `:features:nests`, and plugs into the shell through `NestsUiFeature` (an
// `AmethystUiFeature`) that each front end installs at start-up; the shell never imports it. The
// apps' room hosts (Android's NestActivity, iOS's room layer) draw its `NestRoomScreen`.
//
// Its strings are its own catalog (src/commonMain/composeResources, every locale that had them),
// generated as `com.vitorpamplona.amethyst.features.nests.resources.Res` (imported as `NestsRes`).
// Strings the shell shares (the Nests tab's name, the lobby card in a live activity's chat, the
// meeting-space note card, Leave, ...) stay in `:commonsUI`'s.
//
// Platform source sets as in `:commonsUI`: the microphone permission has Android, desktop (JVM)
// and iOS actuals.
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
        namespace = "com.vitorpamplona.amethyst.features.nests.ui"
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
                api(project(":features:nests"))
                api(project(":commonsUI"))
                // The room's screen takes nestsClient's room config (NestRoomHost); the common
                // metadata compile only sees a module's direct deps.
                api(project(":nestsClient"))
                api(libs.quartz)
                implementation(libs.jetbrains.compose.ui)
                implementation(libs.jetbrains.compose.foundation)
                implementation(libs.jetbrains.compose.runtime)
                implementation(libs.jetbrains.compose.material3)
                implementation(libs.jetbrains.compose.components.resources)
                // Room covers and avatars (AsyncImage), as in :commonsUI.
                implementation(libs.coil.compose)
                implementation(libs.androidx.lifecycle.viewmodel)
                implementation(libs.androidx.lifecycle.runtime.compose)
                // viewModel() for the room's NestViewModel (rememberNestViewModel), on every target: it
                // comes with this artifact, as in :commonsUI and :features:gitUI.
                implementation(libs.jetbrains.lifecycle.viewmodel.navigation3)
                implementation(libs.kotlinx.collections.immutable)
            }
        }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
            }
        }

        androidMain {
            dependencies {
                // The microphone permission prompt (rememberLauncherForActivityResult,
                // ContextCompat): `:commonsUI`'s own Android dependencies, Apache-2.0.
                implementation(libs.androidx.activity.compose)
                implementation(libs.androidx.core.ktx)
            }
        }

        // iOS intermediate so iosArm64Main and iosSimulatorArm64Main share the iOS actuals.
        val iosMain =
            create("iosMain") {
                dependsOn(commonMain.get())
            }
        getByName("iosArm64Main").dependsOn(iosMain)
        getByName("iosSimulatorArm64Main").dependsOn(iosMain)
    }
}

// The legacy-language folder aliases (values-in served as values-id too): see that script.
apply(from = rootProject.file("gradle/compose-resources-aliases.gradle.kts"))

compose.resources {
    publicResClass = true
    packageOfResClass = "com.vitorpamplona.amethyst.features.nests.resources"
    generateResClass = always
    customDirectory(
        sourceSetName = "commonMain",
        directoryProvider = layout.dir(tasks.named<Sync>("aliasLegacyLanguageFolders").map { it.destinationDir }),
    )
}

// iOS purity gate — shared task, see gradle/kmp-purity.gradle.kts.
apply(from = rootProject.file("gradle/kmp-purity.gradle.kts"))
