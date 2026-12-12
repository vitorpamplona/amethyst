import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// `:feature:workoutsUI` is the Compose half of workouts and fitness: the Workouts feed screen, the
// new-workout form, the workout, exercise and workout-plan note cards, the Workouts tab's
// bottom-bar preload, and (jvmAndroid) the My Fitness dashboard and goals dialog that Android's
// My Fitness screen draws. It sits on top of the shared UI (`:commonsUI`) and
// `:feature:workouts`, and plugs into the shell through `WorkoutsUiFeature` (an
// `AmethystUiFeature`) that each front end installs at start-up; the shell never imports it.
//
// Its strings are its own catalog (src/commonMain/composeResources, every locale), generated as
// `com.vitorpamplona.amethyst.commons.workouts.resources.Res` (imported as `WorkoutsRes`). Strings
// the shell shares (the Workouts tab's name, the kind name, the Health Connect setting) stay in
// `:commonsUI`'s.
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
        namespace = "com.vitorpamplona.amethyst.feature.workouts.ui"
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
                api(project(":feature:workouts"))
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
            }
        }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
            }
        }

        // The My Fitness dashboard and goals dialog (java.time): shared JVM code for Android and
        // Desktop, on `:feature:workouts`' jvmAndroid model.
        val jvmAndroid =
            create("jvmAndroid") {
                dependsOn(commonMain.get())
            }

        jvmMain {
            dependsOn(jvmAndroid)
        }

        androidMain {
            dependsOn(jvmAndroid)
        }

        jvmTest {
            dependencies {
                // FitnessDashboardRenderTest renders the dashboard headlessly to a Skia surface
                // (ImageComposeScene): the artifact `:commonsUI`'s jvmTest already uses.
                implementation(compose.desktop.currentOs)
            }
        }
    }
}

// The render test leaves each ImageComposeScene.render() Image to the GC: the same timed G1 cycle
// as `:commonsUI`'s jvmTest keeps their native Skia memory from piling up (see the note there).
tasks.named<Test>("jvmTest") {
    jvmArgs("-Djava.awt.headless=true", "-XX:+UseG1GC", "-XX:G1PeriodicGCInterval=1000", "-XX:G1PeriodicGCSystemLoadThreshold=0")
}

// The legacy-language folder aliases (values-in served as values-id too): see that script.
apply(from = rootProject.file("gradle/compose-resources-aliases.gradle.kts"))

compose.resources {
    publicResClass = true
    packageOfResClass = "com.vitorpamplona.amethyst.commons.workouts.resources"
    generateResClass = always
    customDirectory(
        sourceSetName = "commonMain",
        directoryProvider = layout.dir(tasks.named<Sync>("aliasLegacyLanguageFolders").map { it.destinationDir }),
    )
}

// iOS purity gate — shared task, see gradle/kmp-purity.gradle.kts.
apply(from = rootProject.file("gradle/kmp-purity.gradle.kts"))
