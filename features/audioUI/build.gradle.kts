import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// `:features:audioUI` is the Compose half of the listening features: the music tracks and
// playlists feeds and composers, the podcast Episodes and Podcasts feeds, a show's page and its
// authoring screens, the drss.io lists, queue, history and show editor, their note cards, the
// drss episode player on a long-form thread, and the tabs' bottom-bar preload. It sits on top of
// the shared UI (`:commonsUI`) and `:features:audio`, and plugs into the shell through
// `MusicUiFeature`, `PodcastsUiFeature` and `DrssUiFeature` (`AmethystUiFeature`s) that each front
// end installs at start-up; the shell never imports it.
//
// Its strings are one catalog (src/commonMain/composeResources, every locale), generated as
// `com.vitorpamplona.amethyst.features.audio.resources.Res` (imported as `AudioRes`; drss's files
// import it as `Res`). Strings the shell shares stay in `:commonsUI`'s.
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
        namespace = "com.vitorpamplona.amethyst.features.audio.ui"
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
                api(project(":features:audio"))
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
    }
}

// The legacy-language folder aliases (values-in served as values-id too): see that script.
apply(from = rootProject.file("gradle/compose-resources-aliases.gradle.kts"))

compose.resources {
    publicResClass = true
    packageOfResClass = "com.vitorpamplona.amethyst.features.audio.resources"
    generateResClass = always
    customDirectory(
        sourceSetName = "commonMain",
        directoryProvider = layout.dir(tasks.named<Sync>("aliasLegacyLanguageFolders").map { it.destinationDir }),
    )
}

// iOS purity gate — shared task, see gradle/kmp-purity.gradle.kts.
apply(from = rootProject.file("gradle/kmp-purity.gradle.kts"))
