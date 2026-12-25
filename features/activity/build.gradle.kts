import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// `:features:activity` is the headless half of the planning and outdoor features: NIP-52
// calendars (events, RSVPs, reminders), NIP-CC geocaching (caches, hunts, finds) and workouts
// (sessions and the My Fitness goals). It sits on top of the core (`:commons`) and plugs into it
// through `CalendarsFeature`, `GeocachesFeature` and `WorkoutsFeature`; the core never imports it.
// The Compose half is `:features:activityUI`.
//
// Same targets as `:commons`, and the same packages, so the move changed no import.
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    // For @StabilityInferred on every class, as in :commons (see the note there).
    alias(libs.plugins.jetbrainsComposeCompiler)
}

kotlin {
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
            freeCompilerArgs.addAll("-Xlambdas=class", "-Xsam-conversions=class", "-Xstring-concat=inline")
        }
    }

    android {
        namespace = "com.vitorpamplona.amethyst.features.activity"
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
        withHostTest {
            isReturnDefaultValues = true
        }
    }

    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain {
            dependencies {
                api(project(":commons"))
                api(libs.quartz)
                implementation(libs.jetbrains.compose.runtime)
                // The features' ViewModels, as in :commons.
                implementation(libs.androidx.lifecycle.viewmodel)
                implementation(libs.kotlinx.collections.immutable)
                // The reminder log and the fitness goals keep a preferences DataStore; already
                // `:commons`' and `:commonsUI`'s dependency (Apache-2.0).
                implementation(libs.androidx.datastore.preferences)
            }
        }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
                implementation(libs.kotlinx.coroutines.test)
            }
        }

        // The My Fitness model (java.time, DataStore): shared JVM code for Android and Desktop.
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

        getByName("jvmTest") {
            dependencies {
                implementation(libs.secp256k1.kmp.jni.jvm)
                // CalendarReminderScannerTest backs the reminder log with a file DataStore.
                implementation(libs.androidx.datastore.preferences)
            }
        }

        getByName("androidHostTest") {
            dependencies {
                implementation(libs.junit)
                implementation(libs.secp256k1.kmp.jni.jvm)
            }
        }
    }
}

tasks.withType<Test>().configureEach {
    if (name == "jvmTest") jvmArgs("-Djava.awt.headless=true")
}

// iOS purity gate — shared task, see gradle/kmp-purity.gradle.kts.
apply(from = rootProject.file("gradle/kmp-purity.gradle.kts"))
