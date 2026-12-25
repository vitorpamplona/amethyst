import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// `:features:codingAgentsUI` holds the desktop's coding-agent and device screens (the Claude Code and Codex
// sessions, chats, pull requests, and the devices beside a chat) on top of `:features:codingAgents`. They
// used to live in `:commonsUI`'s jvmMain. Desktop only, like the agents. Packages are unchanged by
// the move, and strings stay in `:commonsUI`'s single `Res`.
plugins {
    alias(libs.plugins.jetbrainsKotlinJvm)
    // For `compose.desktop.currentOs` in the tests, which render composables headlessly.
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.jetbrainsComposeCompiler)
    alias(libs.plugins.serialization)
}

sourceSets {
    main {
        kotlin.srcDir("src/jvmMain/kotlin")
    }
    test {
        kotlin.srcDir("src/jvmTest/kotlin")
    }
}

// Java 21 bytecode on the JDK Gradle runs on, like `:desktopApp`.
java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
        // Desktop start-up, as in `:commonsUI`'s jvm target: apps/desktopApp/plans/2026-11-07-desktop-startup-performance.md
        freeCompilerArgs.addAll("-Xlambdas=class", "-Xsam-conversions=class", "-Xstring-concat=inline")
    }
}

dependencies {
    api(project(":features:codingAgents"))
    // The assistant's screen pieces shared with Android: approval card wording, its tools.
    api(project(":features:assistantUI"))
    // The shell these screens plug into (NavDestinations, AccountViewModel, theme, components)
    // and the shared `Res` strings.
    api(project(":commonsUI"))
    // The diff viewer, git status labels and proposal composers the coding chats reuse.
    api(project(":features:gitUI"))

    implementation(libs.quartz)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.collections.immutable)

    implementation(libs.jetbrains.compose.ui)
    implementation(libs.jetbrains.compose.foundation)
    implementation(libs.jetbrains.compose.runtime)
    implementation(libs.jetbrains.compose.material3)
    implementation(libs.jetbrains.compose.components.resources)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    // The chat's markdown styles (compose-richtext, from our fork; Apache-2.0), as in `:commonsUI`.
    implementation(libs.markdown.ui)
    implementation(libs.markdown.ui.material3)

    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
    // Renders composables headlessly to a Skia surface, as `:commonsUI`'s tests do.
    testImplementation(compose.desktop.currentOs)
    testImplementation(libs.jetbrains.compose.ui.test.junit4)
    testImplementation(libs.mockk)
}

tasks.withType<Test>().configureEach {
    jvmArgs("-Djava.awt.headless=true")
}
