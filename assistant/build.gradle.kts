import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// `:assistant` is the headless Amethyst assistant: its tools (post, reply, zap, pay, read feeds,
// change settings, message, navigate), the approval cards they show, the chat transcript, the
// loop that runs it on the user's own AI key (OnlineAgentBackend), and AssistantChat, which runs
// one conversation on any agent. Android runs it on the key; the desktop also on Claude Code or
// Codex (`:codingAgents`). Its screen is in `:assistantUI`. Moved from `:codingAgents` with its
// packages unchanged; see commons/plans/2026-12-07-assistant-everywhere.md.
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    // @StabilityInferred on these classes lets the screens treat them as stable, as in `:commons`.
    alias(libs.plugins.jetbrainsComposeCompiler)
    alias(libs.plugins.serialization)
}

kotlin {
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
            // Desktop start-up, as in `:commons`'s jvm target: desktopApp/plans/2026-11-07-desktop-startup-performance.md
            freeCompilerArgs.addAll("-Xlambdas=class", "-Xsam-conversions=class", "-Xstring-concat=inline")
        }
    }
    android {
        namespace = "com.vitorpamplona.amethyst.assistant"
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
                // Account, the feeds, the relay client: everything the tools act through.
                api(project(":commons"))
                // The agent protocol: tools, events, approvals, transcripts.
                api(project(":agentCore"))
                // The Workouts feed the reading tools list (makeWorkoutsFilter, WorkoutFeedFilter).
                implementation(project(":feature:workouts"))
                // The feed tool's "geocaches" screen feed (its filter and relay REQ maker).
                implementation(project(":feature:geocaches"))
                // read_calendar_events reads the Calendar screen's feed (its filter and relay query).
                implementation(project(":feature:calendars"))
                // The Marketplace screen's feed filter, which the reading tools list as a screen feed.
                implementation(project(":feature:marketplace"))
                // The Music tracks and playlists feeds the reading tools list (their filters and REQ makers).
                implementation(project(":feature:music"))
                // The Episodes and Podcasts feeds the reading tools list (their filters and REQ makers).
                implementation(project(":feature:podcasts"))
                // The Communities screen's feed filter, which the reading tools list as a screen feed.
                implementation(project(":feature:communities"))
                // The Nests screen's feed filter and relay query, which the reading tools list as a screen feed.
                implementation(project(":feature:nests"))
                implementation(libs.quartz)
                // The messages tools read the account's Marmot and cordn groups; `:commons` keeps
                // both bindings as `implementation`.
                implementation(libs.marmot)
                implementation(libs.cordn)
                implementation(libs.crypto)
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.json)
                implementation(libs.jetbrains.compose.runtime)
                implementation(libs.androidx.lifecycle.viewmodel)
                implementation(libs.okio)
            }
        }
        val jvmAndroid =
            create("jvmAndroid") {
                dependsOn(commonMain.get())
                dependencies {
                    // Lists the headlines of the agent's front page (ObserverToolServer.sectionsOf);
                    // already `:commons`'s jvmAndroid dependency (MIT).
                    implementation(libs.jsoup)
                    // Raw HTTP to Blossom servers (BlossomToolServer), on the app's own OkHttp clients
                    // (IRoleBasedHttpClientBuilder); already `:commons`'s jvmAndroid dependency (Apache-2.0).
                    implementation(libs.okhttp)
                    implementation(libs.okhttpCoroutines)
                }
            }
        jvmMain.get().dependsOn(jvmAndroid)
        androidMain.get().dependsOn(jvmAndroid)
        val iosMain =
            create("iosMain") {
                dependsOn(commonMain.get())
                dependencies {
                    // The same HTTP as the rest of the iOS app (commons' RoleBasedKtorClients).
                    implementation(libs.ktor.client.core)
                }
            }
        getByName("iosArm64Main").dependsOn(iosMain)
        getByName("iosSimulatorArm64Main").dependsOn(iosMain)
        jvmTest {
            dependencies {
                implementation(libs.kotlin.test)
                implementation(libs.kotlinx.coroutines.test)
                implementation(libs.okhttp)
                // A stand-in Blossom server for BlossomToolServerLiveTest.
                implementation(libs.okhttp.mockwebserver)
                // Tests that sign events with a real key.
                implementation(libs.secp256k1.kmp.jni.jvm)
            }
        }
    }
}
