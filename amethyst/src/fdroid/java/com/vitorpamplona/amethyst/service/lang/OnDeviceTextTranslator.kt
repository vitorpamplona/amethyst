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
package com.vitorpamplona.amethyst.service.lang

/**
 * Splits a note into what a sentence-level NMT model can handle and stitches the result back.
 *
 * - Line breaks, blank lines and leading/trailing spaces are kept exactly.
 * - Each line is cut into sentences, since OPUS-MT models are trained on sentence pairs.
 * - The caller has already swapped URLs, invoices and NIP-19 references for `{n}` placeholders
 *   ([TranslationDictionary]). A sentence is first translated with its placeholders inline (best
 *   word order). If the model drops or alters any of them, the sentence is translated again in
 *   pieces between the placeholders, so a reference can never be lost or rewritten.
 *
 * [translateOne] runs the model chain on one plain sentence. Pure Kotlin: unit-testable off-device.
 */
class OnDeviceTextTranslator(
    private val translateOne: (String) -> String,
) {
    fun translate(encoded: String): String {
        val out = StringBuilder()
        var last = 0
        for (m in LINE_BREAK.findAll(encoded)) {
            out.append(translateLine(encoded.substring(last, m.range.first)))
            out.append(m.value)
            last = m.range.last + 1
        }
        out.append(translateLine(encoded.substring(last)))
        return out.toString()
    }

    private fun translateLine(line: String): String {
        if (!hasLetters(line)) return line
        val lead = line.takeWhile { it.isWhitespace() }
        val trail = line.takeLastWhile { it.isWhitespace() }
        val core = line.trim()
        val sentences = splitSentences(core)
        return lead + sentences.joinToString(" ") { translateSentence(it) } + trail
    }

    private fun translateSentence(sentence: String): String {
        if (!hasLetters(stripPlaceholders(sentence))) return sentence
        val placeholders = PLACEHOLDER.findAll(sentence).map { it.value }.toList()
        val inline = translateOne(sentence)
        if (placeholders.all { p -> inline.split(p).size - 1 == sentence.split(p).size - 1 } &&
            PLACEHOLDER.findAll(inline).count() == placeholders.size
        ) {
            return inline
        }
        return translatePieces(sentence)
    }

    private fun translatePieces(sentence: String): String {
        val out = StringBuilder()
        var last = 0
        for (m in PLACEHOLDER.findAll(sentence)) {
            out.append(translateFragment(sentence.substring(last, m.range.first)))
            out.append(m.value)
            last = m.range.last + 1
        }
        out.append(translateFragment(sentence.substring(last)))
        return out.toString()
    }

    private fun translateFragment(fragment: String): String {
        if (!hasLetters(fragment)) return fragment
        val lead = fragment.takeWhile { it.isWhitespace() }
        val trail = fragment.takeLastWhile { it.isWhitespace() }
        return lead + translateOne(fragment.trim()) + trail
    }

    companion object {
        private val LINE_BREAK = Regex("\\r\\n|\\r|\\n")
        private val PLACEHOLDER = Regex("\\{\\d+\\}")

        // Sentence end: . ! ? … or CJK full stops, followed by space (or directly, for CJK).
        private val SENTENCE_END = Regex("(?<=[.!?…])\\s+|(?<=[。！？])")

        fun splitSentences(text: String): List<String> = text.split(SENTENCE_END).map { it.trim() }.filter { it.isNotEmpty() }

        private fun stripPlaceholders(text: String) = PLACEHOLDER.replace(text, "")

        private fun hasLetters(text: String): Boolean = text.codePoints().anyMatch { Character.isLetter(it) }
    }
}
