import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// `:feature:calendarsUI` is the Compose half of NIP-52 calendars: the Calendars and Calendar lists
// screens (agenda, month, week, day, "friends going"), the event detail and add-to-calendar sheet,
// the appointment and calendar composers, the reminder settings, the calendar feed cards (time and
// date slots, calendars, RSVPs) and the two bottom-bar preloads. It sits on top of the shared UI
// (`:commonsUI`) and `:feature:calendars`, and plugs into the shell through `CalendarsUiFeature`
// (an `AmethystUiFeature`) that each front end installs at start-up; the shell never imports it.
//
// Its strings are its own catalog (src/commonMain/composeResources, every locale), generated as
// `com.vitorpamplona.amethyst.commons.calendars.resources.Res` (imported as `CalendarsRes`).
// Strings the shell shares (the tab names, the reminder settings entry) stay in `:commonsUI`'s.
//
// Platform source sets as in `:commonsUI`: the phone-calendar hand-off and the relative time span
// have Android, desktop (JVM) and iOS actuals.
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
        namespace = "com.vitorpamplona.amethyst.feature.calendars.ui"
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
                api(project(":feature:calendars"))
                api(project(":commonsUI"))
                api(libs.quartz)
                implementation(libs.jetbrains.compose.ui)
                implementation(libs.jetbrains.compose.foundation)
                implementation(libs.jetbrains.compose.runtime)
                implementation(libs.jetbrains.compose.material3)
                implementation(libs.jetbrains.compose.components.resources)
                // @Preview on the calendar cards, as in :commonsUI.
                implementation(libs.jetbrains.compose.ui.tooling.preview)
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
    packageOfResClass = "com.vitorpamplona.amethyst.commons.calendars.resources"
    generateResClass = always
    customDirectory(
        sourceSetName = "commonMain",
        directoryProvider = layout.dir(tasks.named<Sync>("aliasLegacyLanguageFolders").map { it.destinationDir }),
    )
}

// iOS purity gate — shared task, see gradle/kmp-purity.gradle.kts.
apply(from = rootProject.file("gradle/kmp-purity.gradle.kts"))
