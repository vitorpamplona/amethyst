import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// `:feature:buzzUI` is the Compose half of Buzz workspaces (`block/buzz`): the agent console,
// persona editor and attestations, the job, workflow-run and agent-work boards, the canvas, the
// forum post and thread, the DM inbox and new-DM composer, the invite and reports screens, and the
// cards of Buzz's own kinds (stream edits, pins, bookmarks, reminders, huddles, jobs, DMs,
// moderation, relay admin, grants, send-later, archival). It sits on top of the shared UI
// (`:commonsUI`) and `:feature:buzz`, and plugs into the shell through `BuzzUiFeature` (an
// `AmethystUiFeature`) that each front end installs at start-up; the shell never imports it.
//
// Its strings are its own catalog (src/commonMain/composeResources, every locale), generated as
// `com.vitorpamplona.amethyst.commons.buzz.resources.Res` (imported as `BuzzRes`). Strings the shell
// shares stay in `:commonsUI`'s.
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
        namespace = "com.vitorpamplona.amethyst.feature.buzz.ui"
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
                api(project(":feature:buzz"))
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
                implementation(libs.kotlinx.serialization.json)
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
                implementation(compose.desktop.currentOs)
                // BuzzGrantAndSendLaterCardsUiTest: the stubbed nav and the semantics assertions on
                // rendered cards, as commonsUI's card tests use them (no new third-party dependency).
                implementation(libs.mockk)
                implementation(libs.jetbrains.compose.ui.test.junit4)
                implementation(libs.kotlinx.coroutines.test)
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
    packageOfResClass = "com.vitorpamplona.amethyst.commons.buzz.resources"
    generateResClass = always
    customDirectory(
        sourceSetName = "commonMain",
        directoryProvider = layout.dir(tasks.named<Sync>("aliasLegacyLanguageFolders").map { it.destinationDir }),
    )
}

// iOS purity gate — shared task, see gradle/kmp-purity.gradle.kts.
apply(from = rootProject.file("gradle/kmp-purity.gradle.kts"))
