import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// `:feature:all` lists every feature module the apps ship (AllFeatures.install). The three front
// ends depend on it instead of on each feature, so adding a feature changes this module, not them.
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
}

kotlin {
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
        }
    }

    android {
        namespace = "com.vitorpamplona.amethyst.feature.all"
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
    }

    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain {
            dependencies {
                api(project(":feature:chessUI"))
                api(project(":feature:workoutsUI"))
                api(project(":feature:geocachesUI"))
                api(project(":feature:calendarsUI"))
                api(project(":feature:marketplaceUI"))
                api(project(":feature:gitUI"))
                api(project(":feature:musicUI"))
                api(project(":feature:podcastsUI"))
                api(project(":feature:communitiesUI"))
                api(project(":feature:nestsUI"))
                api(project(":feature:buzzUI"))
                api(project(":feature:drssUI"))
            }
        }
    }
}
