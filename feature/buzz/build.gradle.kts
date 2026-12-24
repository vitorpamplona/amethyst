import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// `:feature:buzz` is the headless half of Buzz workspaces (`block/buzz`): the ViewModels behind the
// workspace screens (agent console, persona editor, the job, workflow-run and merged agent-work
// boards, new DM, the moderation reports queue). It sits on top of the core (`:commons`); the core
// never imports it. The Compose half is `:feature:buzzUI`.
//
// Same targets and source-set shape as `:commons`, and the same package
// (`com.vitorpamplona.amethyst.commons.buzz`), so the move changed no import. What the core still
// reads stays there: the Buzz dialect of the relay-group model (`model.buzz`: workspaces, DM
// channels, typing, presence, invites, the job and workflow folds), the DM inbox ViewModel the
// workspace's channel list shows inline (`buzz.BuzzDmListViewModel`), and the invite and reports
// HTTP readers (`actions.BuzzInviteMint`, `actions.BuzzReportsQueue`) that amy shares.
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
        namespace = "com.vitorpamplona.amethyst.feature.buzz"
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
                implementation(libs.androidx.lifecycle.viewmodel)
                implementation(libs.kotlinx.collections.immutable)
            }
        }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
                implementation(libs.kotlinx.coroutines.test)
            }
        }

        getByName("jvmTest") {
            dependencies {
                implementation(libs.secp256k1.kmp.jni.jvm)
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

// iOS purity gate — shared task, see gradle/kmp-purity.gradle.kts.
apply(from = rootProject.file("gradle/kmp-purity.gradle.kts"))
