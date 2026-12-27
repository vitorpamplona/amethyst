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
package com.vitorpamplona.amethyst.commons.speech

/** A text-to-speech voice of a platform that lists them all (a browser). */
data class SpeechVoice(
    /** Where it is in the platform's own list. */
    val index: Int,
    /** A BCP 47 tag, which some browsers write with an underscore. */
    val language: String,
    /** False for a voice that sends the text to a company's servers. */
    val isLocal: Boolean,
    val isDefault: Boolean,
)

/**
 * The voice for [language], or for the device's own languages ([deviceLanguages], the preferred first)
 * when null. Only voices on the device: what the user has read aloud goes to nobody. Of a language's voices, the
 * one of the same region wins, then the region the user lives in, then the system's own choice.
 *
 * Throws [SpeechException] when the device has no voice at all, or none for the language.
 */
fun chooseVoice(
    voices: List<SpeechVoice>,
    language: String?,
    deviceLanguages: List<String>,
): SpeechVoice {
    val local = voices.filter { it.isLocal }
    if (local.isEmpty()) throw SpeechException(SpeechFailure.NO_ENGINE)
    if (language == null) {
        return local.firstOrNull { it.isDefault }
            ?: deviceLanguages.firstNotNullOfOrNull { bestFor(local, it, deviceLanguages) }
            ?: local.first()
    }
    return bestFor(local, language, deviceLanguages) ?: throw SpeechException(SpeechFailure.NO_LANGUAGE)
}

private fun bestFor(
    voices: List<SpeechVoice>,
    language: String,
    deviceLanguages: List<String>,
): SpeechVoice? {
    val asked = language.asTag()
    val home = deviceLanguages.map { it.asTag() }
    return voices
        .filter { it.language.asTag().primary() == asked.primary() }
        .maxByOrNull {
            val tag = it.language.asTag()
            (if (tag == asked) 4 else 0) + (if (tag in home) 2 else 0) + (if (it.isDefault) 1 else 0)
        }
}

private fun String.asTag(): String = trim().replace('_', '-').lowercase()

/** "no" and "nb" are both Norwegian to a voice, and "iw" and "in" are the old codes of Hebrew and Indonesian. */
private fun String.primary(): String =
    when (val code = substringBefore('-')) {
        "no", "nn" -> "nb"
        "iw" -> "he"
        "in" -> "id"
        else -> code
    }

/** Where a voice may stop for breath, the better places first. */
private val PAUSES = listOf(Regex("""[.!?…]["'”’»)\]]*\s+|[。！？][」』”）]*"""), Regex("""[,;:–—]\s+|[、，；：]"""), Regex("""\s+"""))

/**
 * [text] in pieces of up to [longest] characters, cut where a voice pauses anyway, for an engine that
 * stops by itself in a long passage (Chrome's, after some fifteen seconds).
 */
fun speechPieces(
    text: String,
    longest: Int = 200,
): List<String> {
    val pieces = mutableListOf<String>()
    var rest = text.trim()
    while (rest.length > longest) {
        val head = rest.substring(0, longest)
        var at =
            PAUSES.firstNotNullOfOrNull { pause ->
                pause
                    .findAll(head)
                    .lastOrNull()
                    ?.let { it.range.last + 1 }
                    ?.takeIf { it > longest / 3 }
            } ?: longest
        // Never between the two halves of a character.
        if (rest[at - 1].isHighSurrogate()) at--
        pieces += rest.substring(0, at).trim()
        rest = rest.substring(at).trim()
    }
    if (rest.isNotEmpty()) pieces += rest
    return pieces.filter { it.isNotEmpty() }
}
