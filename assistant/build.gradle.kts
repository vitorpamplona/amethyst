import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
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

// Off by default: see BUILDING.md, "The web target".
val webTarget = providers.gradleProperty("amethyst.web").map(String::toBoolean).getOrElse(false)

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

    // The browser, only with -Pamethyst.web=true (BUILDING.md, "The web target").
    if (webTarget) {
        @OptIn(ExperimentalWasmDsl::class)
        wasmJs { browser() }
    }

    sourceSets {
        commonMain {
            dependencies {
                // Account, the feeds, the relay client: everything the tools act through.
                api(project(":commons"))
                // The agent protocol: tools, events, approvals, transcripts.
                api(project(":agentCore"))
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
                // RelayStat keeps a relay's recent notices in an androidx LruCache.
                implementation(libs.androidx.collection)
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
        // Every target without a JVM: iOS and the web.
        val nonJvmMain =
            create("nonJvmMain") {
                dependsOn(commonMain.get())
                dependencies {
                    // The same HTTP as the rest of those apps (commons' RoleBasedKtorClients).
                    implementation(libs.ktor.client.core)
                }
            }
        val iosMain =
            create("iosMain") {
                dependsOn(nonJvmMain)
            }
        getByName("iosArm64Main").dependsOn(iosMain)
        getByName("iosSimulatorArm64Main").dependsOn(iosMain)
        if (webTarget) getByName("wasmJsMain").dependsOn(nonJvmMain)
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
