import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// `:feature:podcastsUI` is the Compose half of podcasts: the Episodes and Podcasts feeds, a show's
// page, the authoring screens (show, episode, trailer), bookmarked podcasts, the trailer card and
// the two tabs' bottom-bar preload. It sits on top of the shared UI (`:commonsUI`) and
// `:feature:podcasts`, and plugs into the shell through `PodcastsUiFeature` (an
// `AmethystUiFeature`) that each front end installs at start-up; the shell never imports it.
//
// Its strings are its own catalog (src/commonMain/composeResources, every locale), generated as
// `com.vitorpamplona.amethyst.commons.podcasts.resources.Res` (imported as `PodcastsRes`). Strings
// the shell shares (the tabs' names, the cards' labels) stay in `:commonsUI`'s.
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
        namespace = "com.vitorpamplona.amethyst.feature.podcasts.ui"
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
                api(project(":feature:podcasts"))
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
                // The show and episode covers (rememberAsyncImagePainter) and the screen previews, as in :commonsUI.
                implementation(libs.coil.compose)
                implementation(libs.jetbrains.compose.ui.tooling.preview)
            }
        }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
            }
        }


    }
}

tasks.withType<Test>().configureEach {
    if (name == "jvmTest") jvmArgs("-Djava.awt.headless=true")
}

// The legacy-language folder aliases (values-in served as values-id too): see that script.
apply(from = rootProject.file("gradle/compose-resources-aliases.gradle.kts"))

compose.resources {
    publicResClass = true
    packageOfResClass = "com.vitorpamplona.amethyst.commons.podcasts.resources"
    generateResClass = always
    customDirectory(
        sourceSetName = "commonMain",
        directoryProvider = layout.dir(tasks.named<Sync>("aliasLegacyLanguageFolders").map { it.destinationDir }),
    )
}

// iOS purity gate — shared task, see gradle/kmp-purity.gradle.kts.
apply(from = rootProject.file("gradle/kmp-purity.gradle.kts"))
