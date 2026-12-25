import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// `:features:activityUI` is the Compose half of the planning and outdoor features: the calendars
// screens and event cards, the Geocaches screen with its tabs, detail screens and forms (and the
// desktop and iOS map tab in skikoMain; Android draws its own with osmdroid in `amethyst`), and
// the workouts feed, cards and My Fitness dashboard. It sits on top of the shared UI (`:commonsUI`)
// and `:features:activity`, and plugs into the shell through `CalendarsUiFeature`,
// `GeocachesUiFeature` and `WorkoutsUiFeature`; the shell never imports it.
//
// Its strings are one catalog, generated as `com.vitorpamplona.amethyst.features.activity.resources.Res`
// (imported as `ActivityRes`). Strings the shell shares stay in `:commonsUI`'s.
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
        namespace = "com.vitorpamplona.amethyst.features.activity.ui"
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
                api(project(":features:activity"))
                api(project(":commonsUI"))
                api(libs.quartz)
                implementation(libs.jetbrains.compose.ui)
                implementation(libs.jetbrains.compose.foundation)
                implementation(libs.jetbrains.compose.runtime)
                implementation(libs.jetbrains.compose.material3)
                implementation(libs.jetbrains.compose.components.resources)
                implementation(libs.jetbrains.compose.ui.tooling.preview)
                implementation(libs.androidx.lifecycle.viewmodel)
                implementation(libs.androidx.lifecycle.runtime.compose)
                implementation(libs.kotlinx.collections.immutable)
                // Covers and photos (rememberAsyncImagePainter, AsyncImage), as in :commonsUI.
                implementation(libs.coil.compose)
            }
        }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
            }
        }

        jvmTest {
            dependencies {
                // The map-pin and dashboard render tests draw headlessly (ImageComposeScene) over tiles
                // from a local server: the same test artifacts :commonsUI's jvmTest uses.
                implementation(compose.desktop.currentOs)
                implementation(libs.coil.okhttp)
                implementation(libs.okhttp)
            }
        }

        // The My Fitness dashboard and goals dialog (java.time): shared JVM code for Android and
        // Desktop, on `:features:activity`'s jvmAndroid model.
        val jvmAndroid =
            create("jvmAndroid") {
                dependsOn(commonMain.get())
            }
        androidMain {
            dependsOn(jvmAndroid)
        }

        // The geocaches map tab on the Skiko-backed targets (desktop JVM + iOS), drawn with
        // :commonsUI's TileMap. Android is not in this set: its map tab is osmdroid's, in `amethyst`.
        val skikoMain =
            create("skikoMain") {
                dependsOn(commonMain.get())
            }
        jvmMain {
            dependsOn(jvmAndroid)
            dependsOn(skikoMain)
        }

        // iOS intermediate so iosArm64Main and iosSimulatorArm64Main share the iOS actuals.
        val iosMain =
            create("iosMain") {
                dependsOn(commonMain.get())
            }
        getByName("iosArm64Main").dependsOn(iosMain)
        getByName("iosSimulatorArm64Main").dependsOn(iosMain)
        iosMain.dependsOn(skikoMain)
    }
}

// The legacy-language folder aliases (values-in served as values-id too): see that script.
apply(from = rootProject.file("gradle/compose-resources-aliases.gradle.kts"))

compose.resources {
    publicResClass = true
    packageOfResClass = "com.vitorpamplona.amethyst.features.activity.resources"
    generateResClass = always
    customDirectory(
        sourceSetName = "commonMain",
        directoryProvider = layout.dir(tasks.named<Sync>("aliasLegacyLanguageFolders").map { it.destinationDir }),
    )
}

// iOS purity gate — shared task, see gradle/kmp-purity.gradle.kts.
apply(from = rootProject.file("gradle/kmp-purity.gradle.kts"))
