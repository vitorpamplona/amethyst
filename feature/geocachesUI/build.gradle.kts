import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// `:feature:geocachesUI` is the Compose half of geocaching (NIP-CC): the Geocaches screen and its
// Nearby / Hunts / Finds / Mine / Map tabs (the drawer's "Geocaches" and "Cache hunts" both open
// it), the cache and hunt detail screens, the new-cache, new-hunt and log-a-find forms, the
// geocache feed cards, the "N caches here" chip on a geohash feed, and the desktop and iOS map tab
// (skikoMain; Android draws its own with osmdroid in `amethyst`). It sits on top of the shared UI
// (`:commonsUI`) and `:feature:geocaches`, and plugs into the shell through `GeocachesUiFeature` (an
// `AmethystUiFeature`) that each front end installs at start-up; the shell never imports it.
//
// Its strings are its own catalog (src/commonMain/composeResources, every locale), generated as
// `com.vitorpamplona.amethyst.commons.geocaches.resources.Res` (imported as `GeocachesRes`).
// Strings the shell shares (the tabs' names, Back, Save) stay in `:commonsUI`'s.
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
        namespace = "com.vitorpamplona.amethyst.feature.geocaches.ui"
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
                api(project(":feature:geocaches"))
                api(project(":commonsUI"))
                api(libs.quartz)
                implementation(libs.jetbrains.compose.ui)
                implementation(libs.jetbrains.compose.foundation)
                implementation(libs.jetbrains.compose.runtime)
                implementation(libs.jetbrains.compose.material3)
                implementation(libs.jetbrains.compose.components.resources)
                implementation(libs.androidx.lifecycle.viewmodel)
                implementation(libs.androidx.lifecycle.runtime.compose)
                implementation(libs.kotlinx.collections.immutable)
                // The cache's photo on its card and detail hero.
                implementation(libs.coil.compose)
            }
        }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
            }
        }

        getByName("jvmTest") {
            dependencies {
                // GeocacheMapPinsRenderTest renders the map tab's pins headlessly (ImageComposeScene)
                // over tiles from a local server: the same test artifacts :commonsUI's jvmTest uses.
                implementation(compose.desktop.currentOs)
                implementation(libs.coil.okhttp)
                implementation(libs.okhttp)
            }
        }

        // The map tab on the Skiko-backed targets (desktop JVM + iOS), drawn with :commonsUI's
        // TileMap. Android is not in this set: its map tab is osmdroid's, in `amethyst`.
        val iosMain =
            create("iosMain") {
                dependsOn(commonMain.get())
            }
        getByName("iosArm64Main").dependsOn(iosMain)
        getByName("iosSimulatorArm64Main").dependsOn(iosMain)

        val skikoMain =
            create("skikoMain") {
                dependsOn(commonMain.get())
            }
        getByName("jvmMain").dependsOn(skikoMain)
        iosMain.dependsOn(skikoMain)
    }
}

// The legacy-language folder aliases (values-in served as values-id too): see that script.
apply(from = rootProject.file("gradle/compose-resources-aliases.gradle.kts"))

compose.resources {
    publicResClass = true
    packageOfResClass = "com.vitorpamplona.amethyst.commons.geocaches.resources"
    generateResClass = always
    customDirectory(
        sourceSetName = "commonMain",
        directoryProvider = layout.dir(tasks.named<Sync>("aliasLegacyLanguageFolders").map { it.destinationDir }),
    )
}

// iOS purity gate — shared task, see gradle/kmp-purity.gradle.kts.
apply(from = rootProject.file("gradle/kmp-purity.gradle.kts"))
