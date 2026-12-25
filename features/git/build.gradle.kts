import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// `:features:git` is the headless half of git over Nostr (NIP-34): repository browsing and its
// snapshot cache, the dashboard, issues, patches and pull requests, statuses, merges and
// proposals, CI rollups, the relay filters and subscriptions, and the HTTP git transports. It sits
// on top of the core (`:commons`) and plugs into it through `GitFeature` (an `AmethystFeature`);
// the core never imports it. `amy git` and the coding agents use it directly; the Compose half is
// `:features:gitUI`.
//
// What stays in the core because the account or the cache holds it: `GitRepository` and
// `GraspRelayListState` (model.nip34Git), `GitAuthority`, `GraspDefaults` and the account's GRASP
// lookups (`NewGitRepositoryLookups`).
//
// Same targets and source-set shape as `:commons`, and the same packages
// (`com.vitorpamplona.amethyst.commons.nip34Git`, `gitRepo`, ...), so the move changed no import.
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    // For @StabilityInferred on every class, as in :commons (see the note there).
    alias(libs.plugins.jetbrainsComposeCompiler)
}

kotlin {
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
            freeCompilerArgs.addAll("-Xlambdas=class", "-Xsam-conversions=class", "-Xstring-concat=inline")
        }
    }

    android {
        namespace = "com.vitorpamplona.amethyst.features.git"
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
                implementation(libs.androidx.collection)
                implementation(libs.kotlinx.collections.immutable)
            }
        }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
                implementation(libs.kotlinx.coroutines.test)
            }
        }

        // Shared JVM code for both Android and Desktop: the OkHttp git transport.
        val jvmAndroid =
            create("jvmAndroid") {
                dependsOn(commonMain.get())
                dependencies {
                    // IRoleBasedHttpClientBuilder.okHttpClientForPreview hands out an OkHttpClient.
                    implementation(libs.okhttp)
                }
            }

        jvmMain {
            dependsOn(jvmAndroid)
        }

        androidMain {
            dependsOn(jvmAndroid)
        }

        // iOS: the Ktor git transport.
        val nonJvmMain =
            create("nonJvmMain") {
                dependsOn(commonMain.get())
                dependencies {
                    implementation(libs.ktor.client.core)
                }
            }

        val iosMain =
            create("iosMain") {
                dependsOn(nonJvmMain)
            }
        getByName("iosArm64Main").dependsOn(iosMain)
        getByName("iosSimulatorArm64Main").dependsOn(iosMain)

        val nonJvmTest =
            create("nonJvmTest") {
                dependsOn(commonTest.get())
                dependencies {
                    implementation(libs.ktor.client.mock)
                }
            }
        getByName("iosSimulatorArm64Test").dependsOn(nonJvmTest)
        getByName("iosArm64Test").dependsOn(nonJvmTest)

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

tasks.withType<Test>().configureEach {
    if (name == "jvmTest") jvmArgs("-Djava.awt.headless=true")
}

// iOS purity gate — shared task, see gradle/kmp-purity.gradle.kts.
apply(from = rootProject.file("gradle/kmp-purity.gradle.kts"))
