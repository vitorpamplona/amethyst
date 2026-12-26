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
package com.vitorpamplona.amethyst.commons.claudecode

import java.io.File

/**
 * A checkout of Amethyst's source (and of quartz's) on this computer, which the desktop's
 * assistant may read with its agent's own file tools: named by `-Damethyst.sourceDir` /
 * `AMETHYST_SOURCE_DIR` (`-Damethyst.quartzSourceDir` / `AMETHYST_QUARTZ_SOURCE_DIR`), or found
 * on its own when the app runs from one (`./gradlew :desktopApp:run`), with quartz beside it.
 * A packaged app finds none, and its assistant reads the source from GitHub instead.
 */
class AmethystSourceCheckout(
    val amethyst: File,
    val quartz: File?,
) {
    val folders: List<File> get() = listOfNotNull(amethyst, quartz)

    /** What the assistant's instructions say about it. */
    fun instructions(): String =
        "This computer has a checkout of Amethyst's source at ${amethyst.path}" +
            (quartz?.let { " and of quartz at ${it.path}" } ?: "") +
            ": read it with Read, Grep and Glob, which search faster and wider than the amethyst-source tools. It is a working copy, " +
            "so it may be ahead of or behind the version this app runs; when that matters, the amethyst-source tools read that version."

    companion object {
        private const val MAX_LEVELS_UP = 4

        fun find(
            property: (String) -> String? = System::getProperty,
            env: (String) -> String? = System::getenv,
        ): AmethystSourceCheckout? {
            val named = (property("amethyst.sourceDir") ?: env("AMETHYST_SOURCE_DIR"))?.let { File(it) }
            val amethyst =
                if (named != null) {
                    named.takeIf(::isAmethyst)
                } else {
                    property("user.dir")?.let { start -> generateSequence(File(start).absoluteFile) { it.parentFile }.take(MAX_LEVELS_UP + 1).firstOrNull(::isAmethyst) }
                } ?: return null
            val quartz =
                (property("amethyst.quartzSourceDir") ?: env("AMETHYST_QUARTZ_SOURCE_DIR"))?.let { File(it) }?.takeIf(::isQuartz)
                    ?: amethyst.parentFile?.let { File(it, "quartz") }?.takeIf(::isQuartz)
            return AmethystSourceCheckout(amethyst.normalize(), quartz?.normalize())
        }

        internal fun isAmethyst(dir: File): Boolean = File(dir, "AGENTS.md").isFile && File(dir, "settings.gradle.kts").isFile && File(dir, "commons/src").isDirectory && File(dir, "commonsUI/src").isDirectory

        internal fun isQuartz(dir: File): Boolean = File(dir, "AGENTS.md").isFile && File(dir, "quartz/src/commonMain").isDirectory
    }
}
