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
package com.vitorpamplona.amethyst.commons.hosting

/**
 * How a new machine's setup is going, as [SetupScript] writes it to `http://<address>/amethyst-setup`
 * while the relay isn't up yet: plain text, the first line `running <stage>`, `failed <stage>` or
 * `done`, and after a failure the last lines of the setup log. It's public and holds nothing
 * secret: package and image names, and the address.
 */
data class SetupReport(
    /** Null for a stage this build doesn't know (a newer script). */
    val stage: Stage?,
    val failed: Boolean,
    val done: Boolean = false,
    val log: List<String> = emptyList(),
) {
    /** The script's steps, in order; [code] is what it writes. */
    enum class Stage(
        val code: String,
    ) {
        START("start"),
        PACKAGES("packages"),
        FIREWALL("firewall"),
        IMAGES("images"),
        STARTING("starting"),
        CERTIFICATE("certificate"),
        ;

        companion object {
            fun of(code: String): Stage? = entries.firstOrNull { it.code == code }
        }
    }

    companion object {
        const val PATH = "/amethyst-setup"

        /** The longest log a report carries: what the script writes, and a cap on what is shown. */
        const val MAX_LOG_LINES = 30

        /** The report in [text], or null when it isn't one (another server, an HTML error page). */
        fun parse(text: String): SetupReport? {
            val lines = text.lines()
            val head = lines.firstOrNull()?.trim() ?: return null
            val word = head.substringBefore(' ')
            val code = head.substringAfter(' ', "").trim()
            val log = lines.drop(1).dropLastWhile { it.isBlank() }.takeLast(MAX_LOG_LINES)
            return when (word) {
                "running" -> SetupReport(Stage.of(code), failed = false)
                "failed" -> SetupReport(Stage.of(code), failed = true, log = log)
                "done" -> SetupReport(null, failed = false, done = true)
                else -> null
            }
        }
    }
}
