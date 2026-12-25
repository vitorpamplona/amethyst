/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package com.vitorpamplona.iossimulator.xcode

import com.vitorpamplona.devicecore.CommandRunner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * An iOS app an Xcode project or workspace builds, and the schemes it can be built with: what the
 * device panel's Run button and the agents' `run_app` build for a simulator.
 */
data class XcodeAppTarget(
    /** The folder holding [container]: where the build runs. */
    val root: File,
    /** The `.xcworkspace` (CocoaPods, several projects) or `.xcodeproj`. */
    val container: File,
    /** Shared schemes first, by name; the project's own name when none is shared. */
    val schemes: List<String>,
    /**
     * The XcodeGen spec (`project.yml`) [container] is generated from, when the project is not
     * committed: the build regenerates it first, so it may not exist yet and is never stale.
     */
    val spec: File? = null,
    /**
     * The `.xcodeproj` [spec] generates: [container] itself, or the project inside a workspace
     * (XcodeGen with CocoaPods), which is what a missing project is checked by.
     */
    val generated: File? = null,
) {
    val isWorkspace: Boolean get() = container.name.endsWith(".xcworkspace")
    val label: String get() = container.name.substringBeforeLast('.')
}

/** An app a build wrote, and the bundle id simctl launches it by. */
data class BuiltApp(
    val app: File,
    val bundleId: String,
)

object XcodeAppTargets {
    private val SKIP = setOf("Pods", "build", "DerivedData", "node_modules", ".git", ".gradle", "Carthage")

    private val SPECS = listOf("project.yml", "project.yaml")
    private val SPEC_NAME = Regex("""^name:[ \t]*(.+?)[ \t]*$""", RegexOption.MULTILINE)

    // `project.yml` is a common name: only a spec with top-level targets for iOS is an Xcode app.
    private val SPEC_TARGETS = Regex("""^targets:""", RegexOption.MULTILINE)

    // `platform: iOS`, a list with iOS anywhere in it, or the newer `supportedDestinations: [iOS]`.
    private val SPEC_IOS = Regex("""^\s+(platform|supportedDestinations):[^\n#]*\biOS\b""", RegexOption.MULTILINE)
    private val SPEC_APP = Regex("""^\s+type:\s*["']?application["']?\s*$""", RegexOption.MULTILINE)

    /** An XcodeGen spec: the project name it gives and its iOS app targets, each of which XcodeGen makes a scheme for. */
    private class Spec(
        val file: File,
        val name: String,
        val appTargets: List<String>,
    )

    /**
     * The Xcode apps in [dir]: its own project, a Kotlin Multiplatform build's `apps/iosApp/`, and those
     * of each repository one or two folders down (a workspace of several). A project inside a
     * workspace that lists it is the workspace's. An XcodeGen spec counts as its project, generated
     * or not, since such repositories keep the project out of git.
     */
    fun find(dir: File): List<XcodeAppTarget> {
        // Three levels, each listed once: a KMP build's iOS app may sit in apps/iosApp/xcode/, and a workspace adds one.
        val level1 = children(dir)
        val level2 = level1.flatMap(::children)
        val level3 = level2.flatMap(::children)
        val found =
            (listOf(dir) + level1 + level2 + level3).distinct().mapNotNull { folder ->
                val entries = folder.listFiles().orEmpty()
                val spec = entries.filter { it.isFile && it.name in SPECS }.firstNotNullOfOrNull(::readSpec)
                val workspace = entries.firstOrNull { it.isDirectory && it.name.endsWith(".xcworkspace") }
                val specProject = spec?.let { File(folder, "${it.name}.xcodeproj") }
                val project = specProject ?: entries.firstOrNull { it.isDirectory && it.name.endsWith(".xcodeproj") }
                val container = workspace ?: project ?: return@mapNotNull null
                // Before its first generation (or without shared schemes), a spec's schemes are its app targets.
                val fallback = spec?.appTargets?.ifEmpty { null } ?: listOf((project ?: container).name.substringBeforeLast('.'))
                XcodeAppTarget(folder, container, schemes(container, project, fallback), spec?.file, specProject)
            }
        return found.sortedBy { it.root.path.length }
    }

    /** [file] as an XcodeGen spec for an iOS app, read once; null when it isn't one. */
    private fun readSpec(file: File): Spec? {
        val text =
            try {
                file.readText()
            } catch (_: IOException) {
                return null
            }
        if (!SPEC_TARGETS.containsMatchIn(text) || !SPEC_IOS.containsMatchIn(text)) return null
        val name =
            SPEC_NAME
                .find(text)
                ?.groupValues
                ?.get(1)
                ?.let(::yamlScalar)
                ?.takeIf { it.isNotEmpty() } ?: return null
        return Spec(file, name, iosAppTargets(text))
    }

    /** The project name an XcodeGen spec gives (its top-level `name:`), which names the `.xcodeproj`. */
    fun specName(spec: File): String? = readSpec(spec)?.name

    /** The keys under `targets:` whose body says `type: application` for iOS, in the spec's order. */
    private fun iosAppTargets(text: String): List<String> {
        val lines = text.lines()
        val start = lines.indexOfFirst { it.startsWith("targets:") }
        if (start < 0) return emptyList()
        val apps = mutableListOf<String>()
        var indent = -1
        var current: String? = null
        val body = StringBuilder()

        fun flush() {
            val name = current ?: return
            val text = body.toString()
            if (SPEC_APP.containsMatchIn(text) && SPEC_IOS.containsMatchIn(text)) apps += name
        }
        for (line in lines.drop(start + 1)) {
            if (line.isBlank() || line.trimStart().startsWith("#")) continue
            val lead = line.length - line.trimStart().length
            if (lead == 0) break
            if (indent < 0) indent = lead
            // A target's key, a comment after it or not (`  App: # the app`).
            val key = line.substringBefore(" #").trimEnd()
            if (lead == indent && key.endsWith(":")) {
                flush()
                current = yamlScalar(key.trim().removeSuffix(":"))
                body.clear()
            } else {
                body.appendLine(line)
            }
        }
        flush()
        return apps
    }

    /** A plain YAML scalar: without a trailing ` # comment` or its quotes. Spaces inside stay (`My App`). */
    private fun yamlScalar(raw: String): String {
        val value = raw.trim()
        if (value.length >= 2 && (value[0] == '"' || value[0] == '\'')) {
            val end = value.indexOf(value[0], 1)
            if (end > 0) return value.substring(1, end)
        }
        return value.substringBefore(" #").trim()
    }

    private fun children(dir: File): List<File> =
        dir
            .listFiles { f -> f.isDirectory && f.name !in SKIP && !f.name.startsWith(".") && !f.name.endsWith(".xcodeproj") && !f.name.endsWith(".xcworkspace") }
            .orEmpty()
            .sortedBy { it.name }

    /** The shared schemes (the `.xcscheme` files in `xcshareddata/xcschemes`), else [fallback]: the project's name, as Xcode makes one. */
    fun schemes(
        container: File,
        project: File?,
        fallback: List<String> = listOf((project ?: container).name.substringBeforeLast('.')),
    ): List<String> {
        val shared =
            listOfNotNull(container, project)
                .flatMap { File(it, "xcshareddata/xcschemes").listFiles { f -> f.name.endsWith(".xcscheme") }.orEmpty().toList() }
                .map { it.name.removeSuffix(".xcscheme") }
                .distinct()
                .sorted()
        return shared.ifEmpty { fallback }
    }
}

/**
 * Builds a scheme for one simulator with `xcodebuild`, into a derived-data folder of the project's
 * own (`build/amethyst-ios`), and finds the app it made. A target with an XcodeGen spec is
 * generated with [xcodegen] first.
 */
class XcodeBuilder(
    private val xcrun: File,
    private val runner: CommandRunner,
    private val xcodegen: File? = null,
) {
    suspend fun build(
        target: XcodeAppTarget,
        scheme: String,
        udid: String,
        log: File,
        timeoutMs: Long = 30 * 60_000,
    ): BuiltApp {
        val derived = File(target.root, "build/amethyst-ios")
        log.parentFile?.let { if (!it.isDirectory && !it.mkdirs()) throw IOException("Could not create $it") }
        target.spec?.let { generate(target, it, log) }
        val command =
            listOf(
                xcrun.path,
                "xcodebuild",
                if (target.isWorkspace) "-workspace" else "-project",
                target.container.path,
                "-scheme",
                scheme,
                "-configuration",
                "Debug",
                "-destination",
                "platform=iOS Simulator,id=$udid",
                "-derivedDataPath",
                derived.path,
                "build",
            )
        val result = runner.run(command, timeoutMs = timeoutMs, directory = target.root, log = log)
        if (result.exitCode == CommandRunner.TIMED_OUT) throw IOException("xcodebuild didn't finish in ${timeoutMs / 60_000} minutes")
        if (!result.ok) throw IOException("xcodebuild $scheme failed: ${errors(log)}")
        val app = builtApp(File(derived, "Build/Products"), scheme) ?: throw IOException("xcodebuild finished, but no .app is in ${derived.path}/Build/Products")
        val bundleId = bundleId(app) ?: throw IOException("${app.name} has no CFBundleIdentifier in its Info.plist")
        return BuiltApp(app, bundleId)
    }

    /**
     * Regenerates [target]'s project from its XcodeGen [spec], so a build never runs an old one. Without
     * XcodeGen an already generated project is built as it is; with none there is nothing to build.
     */
    private suspend fun generate(
        target: XcodeAppTarget,
        spec: File,
        log: File,
    ) {
        val project = target.generated ?: target.container
        val tool = xcodegen
        if (tool == null) {
            if (project.isDirectory) return
            throw IOException("${target.label} is generated by XcodeGen, which isn't installed: brew install xcodegen")
        }
        // A log of its own: the build's log is rewritten by xcodebuild, which would lose what xcodegen said.
        val generateLog = File(log.parentFile, log.nameWithoutExtension + "-xcodegen.log")
        // --use-cache skips an unchanged spec (and its preGenCommand), once there is a project to keep.
        // Its cache doesn't notice a deleted project, so only with one there.
        val cache = if (project.isDirectory) listOf("--use-cache") else emptyList()
        val result = runner.run(listOf(tool.path, "generate", "--spec", spec.path) + cache, timeoutMs = 10 * 60_000, directory = target.root, log = generateLog)
        if (result.exitCode == CommandRunner.TIMED_OUT) throw IOException("xcodegen didn't finish in 10 minutes")
        if (!result.ok) throw IOException("xcodegen failed: ${errors(generateLog)}")
        if (!project.isDirectory) throw IOException("xcodegen finished, but ${project.path} isn't there")
    }

    /** The app a Debug simulator build wrote: the scheme's, else the newest. */
    fun builtApp(
        products: File,
        scheme: String,
    ): File? {
        val apps =
            products
                .listFiles { f -> f.isDirectory && f.name.endsWith("-iphonesimulator") }
                .orEmpty()
                .flatMap { dir -> dir.listFiles { f -> f.isDirectory && f.name.endsWith(".app") }.orEmpty().toList() }
        return apps.firstOrNull { it.name == "$scheme.app" } ?: apps.maxByOrNull { it.lastModified() }
    }

    /** The app's bundle id: `plutil` reads a binary plist, as Xcode writes it; else the XML one. */
    suspend fun bundleId(app: File): String? {
        val plist = File(app, "Info.plist")
        if (!plist.isFile) return null
        val plutil = File("/usr/bin/plutil")
        if (plutil.canExecute()) {
            val result = runner.run(listOf(plutil.path, "-extract", "CFBundleIdentifier", "raw", "-o", "-", plist.path))
            result.text
                .trim()
                .takeIf { result.ok && it.isNotEmpty() }
                ?.let { return it }
        }
        return withContext(Dispatchers.IO) { xmlBundleId(plist.readText()) }
    }

    companion object {
        private val XML_ID = Regex("""<key>CFBundleIdentifier</key>\s*<string>([^<]+)</string>""")

        fun xmlBundleId(plist: String): String? =
            XML_ID
                .find(plist)
                ?.groupValues
                ?.get(1)
                ?.trim()

        /** xcodebuild's `error:` lines, else the log's end: what to tell the user a build failed with. */
        fun errors(log: File): String {
            val lines =
                try {
                    log.readLines()
                } catch (_: IOException) {
                    return "see ${log.path}"
                }
            val errors =
                lines
                    .map { it.trim() }
                    .filter { it.contains(" error: ") || it.startsWith("error:") }
                    .distinct()
                    .take(6)
            return (errors.ifEmpty { lines.map { it.trim() }.filter { it.isNotEmpty() }.takeLast(6) }).joinToString(" / ")
        }
    }
}
