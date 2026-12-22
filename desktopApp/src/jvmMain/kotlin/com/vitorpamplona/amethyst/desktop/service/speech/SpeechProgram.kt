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
package com.vitorpamplona.amethyst.desktop.service.speech

import kotlin.math.roundToInt

/**
 * The text-to-speech programs that say one passage a run, as the computer has them: none is bundled
 * or linked. The passage goes in by stdin, never in the command line.
 */
internal enum class SpeechProgram(
    val executable: String,
) {
    /** macOS. */
    SAY("say") {
        override fun command(
            voice: String?,
            rate: Float,
        ) = buildList {
            add(executable)
            voice?.let { addAll(listOf("-v", it)) }
            addAll(listOf("-r", (SAY_WORDS_PER_MINUTE * rate).roundToInt().toString(), "-f", "-"))
        }
    },

    /** Linux, where Speech Dispatcher isn't there. */
    ESPEAK_NG("espeak-ng") {
        override fun command(
            voice: String?,
            rate: Float,
        ) = buildList {
            add(executable)
            voice?.let { addAll(listOf("-v", it.lowercase())) }
            // -b 1: the text is UTF-8, whatever the locale.
            addAll(listOf("-s", (ESPEAK_WORDS_PER_MINUTE * rate).roundToInt().toString(), "-b", "1", "--stdin"))
        }
    }, ;

    /** Says what comes in by stdin with [voice], as this program names it, at a pace. */
    abstract fun command(
        voice: String?,
        rate: Float,
    ): List<String>

    private companion object {
        const val SAY_WORDS_PER_MINUTE = 175
        const val ESPEAK_WORDS_PER_MINUTE = 165
    }
}

/** A BCP 47 tag as the programs take it ("pt-BR"), or null for one that isn't: it ends up in a command line. */
internal fun safeLanguage(tag: String?): String? = tag?.trim()?.replace('_', '-')?.takeIf { LANGUAGE.matches(it) }

private val LANGUAGE = Regex("[A-Za-z]{2,3}(?:-[A-Za-z0-9]{2,8})*")

/**
 * The voice for [language] in what `say -v ?` prints ("Luciana (Premium)   pt_BR    # Olá…"): the
 * same region first, then the same language; null when none speaks it.
 */
internal fun macVoice(
    listing: String,
    language: String,
): String? {
    val voices =
        listing
            .lineSequence()
            .mapNotNull { MAC_VOICE.find(it) }
            .map { it.groupValues[1].trim() to it.groupValues[2].replace('_', '-') }
            .toList()
    val base = language.substringBefore('-')
    return (
        voices.firstOrNull { it.second.equals(language, ignoreCase = true) }
            ?: voices.firstOrNull { it.second.substringBefore('-').equals(base, ignoreCase = true) }
    )?.first
}

private val MAC_VOICE = Regex("""^(.+?)\s+([a-z]{2,3}[_-][A-Za-z0-9]+)\s+#""")
