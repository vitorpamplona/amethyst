import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// `:feature:marketplaceUI` is the Compose half of the marketplace (NIP-99 classifieds and Open
// Markets): the Marketplace screen, the new-listing form, the classifieds, collection, shipping and
// review feed cards, the listing's thread header, its Discover thumbnail and button, and the
// Marketplace tab's bottom-bar preload. It sits on top of the shared UI (`:commonsUI`) and
// `:feature:marketplace`, and plugs into the shell through `MarketplaceUiFeature` (an
// `AmethystUiFeature`) that each front end installs at start-up; the shell never imports it.
//
// Its strings are its own catalog (src/commonMain/composeResources, every locale), generated as
// `com.vitorpamplona.amethyst.commons.marketplace.resources.Res` (imported as `MarketplaceRes`).
// Strings the shell shares (the Marketplace tab's and Discover tab's names, Back, Cancel, ...) stay
// in `:commonsUI`'s.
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
        namespace = "com.vitorpamplona.amethyst.feature.marketplace.ui"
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
                api(project(":feature:marketplace"))
                api(project(":commonsUI"))
                api(libs.quartz)
                implementation(libs.jetbrains.compose.ui)
                implementation(libs.jetbrains.compose.foundation)
                implementation(libs.jetbrains.compose.runtime)
                implementation(libs.jetbrains.compose.material3)
                implementation(libs.jetbrains.compose.components.resources)
                // The listing and collection thumbnails (AsyncImage) and the card previews, as in :commonsUI.
                implementation(libs.coil.compose)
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

        getByName("jvmTest") {
            dependencies {
                implementation(libs.kotlinx.coroutines.test)
                implementation(libs.secp256k1.kmp.jni.jvm)
                // OpenMarketsRenderTest renders the cards headlessly to a Skia surface
                // (ImageComposeScene), as :commonsUI's render tests do, and mocks INav.
                implementation(compose.desktop.currentOs)
                implementation(libs.mockk)
            }
        }
    }
}

// The legacy-language folder aliases (values-in served as values-id too): see that script.
apply(from = rootProject.file("gradle/compose-resources-aliases.gradle.kts"))

compose.resources {
    publicResClass = true
    packageOfResClass = "com.vitorpamplona.amethyst.commons.marketplace.resources"
    generateResClass = always
    customDirectory(
        sourceSetName = "commonMain",
        directoryProvider = layout.dir(tasks.named<Sync>("aliasLegacyLanguageFolders").map { it.destinationDir }),
    )
}

// The render test leaves each ImageComposeScene.render() Image to the GC, whose native Skia pixels
// only a Cleaner frees: a timed G1 cycle runs them, as in :commonsUI's jvmTest.
tasks.named<Test>("jvmTest") {
    jvmArgs("-XX:+UseG1GC", "-XX:G1PeriodicGCInterval=1000", "-XX:G1PeriodicGCSystemLoadThreshold=0")
}

// iOS purity gate — shared task, see gradle/kmp-purity.gradle.kts.
apply(from = rootProject.file("gradle/kmp-purity.gradle.kts"))
