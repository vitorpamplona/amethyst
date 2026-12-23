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
package com.vitorpamplona.amethyst.service.lang.opusmt

/**
 * Cuts text longer than a model's input window into pieces that fit, so nothing is dropped. It
 * cuts at the most natural boundary that works: line breaks, sentence ends, clause punctuation,
 * dashes, spaces, and only as a last resort inside a run of characters (such as CJK text with no
 * spaces), never inside a `{n}` placeholder or a surrogate pair. Pieces are packed greedily, so
 * each holds as much text as fits under [maxTokens] as [tokenCount] measures it.
 */
class LongTextSplitter(
    private val maxTokens: Int,
    private val tokenCount: (String) -> Int,
) {
    private fun fits(text: String): Boolean = text.isBlank() || tokenCount(text.trim()) <= maxTokens

    /** Consecutive pieces of [text]; joined, they give back [text] exactly. */
    fun split(text: String): List<String> = if (fits(text)) listOf(text) else splitAt(text, 0)

    /**
     * Translates every piece of [text] with [translateOne] and joins the results, keeping the
     * whitespace between pieces as it was.
     */
    fun translate(
        text: String,
        translateOne: (String) -> String,
    ): String {
        val pieces = split(text)
        if (pieces.size == 1) return translateOne(text)
        val out = StringBuilder()
        for (piece in pieces) {
            val core = piece.trim()
            if (core.isEmpty()) {
                out.append(piece)
                continue
            }
            out.append(piece.takeWhile { it.isWhitespace() })
            out.append(translateOne(core))
            out.append(piece.takeLastWhile { it.isWhitespace() })
        }
        return out.toString()
    }

    private fun splitAt(
        text: String,
        level: Int,
    ): List<String> {
        if (level >= BOUNDARIES.size) return splitInsideWords(text)

        val units = cutAfter(text, BOUNDARIES[level])
        if (units.size <= 1) return splitAt(text, level + 1)

        val packed = ArrayList<String>()
        val current = StringBuilder()
        for (unit in units) {
            if (current.isNotEmpty() && !fits(current.toString() + unit)) {
                packed.add(current.toString())
                current.setLength(0)
            }
            current.append(unit)
        }
        if (current.isNotEmpty()) packed.add(current.toString())

        return packed.flatMap { if (fits(it)) listOf(it) else splitAt(it, level + 1) }
    }

    /** Longest prefixes that fit, one after the other, cut only between whole characters. */
    private fun splitInsideWords(text: String): List<String> {
        val pieces = ArrayList<String>()
        var start = 0
        while (start < text.length) {
            var lo = nextCut(text, start)
            var hi = text.length
            // The largest end that fits; a single character always goes, even if it doesn't.
            while (lo < hi) {
                val mid = safeCut(text, start, (lo + hi + 1) / 2)
                if (mid <= lo) break
                if (fits(text.substring(start, mid))) lo = mid else hi = mid - 1
            }
            val end = maxOf(safeCut(text, start, lo), nextCut(text, start))
            pieces.add(text.substring(start, end))
            start = end
        }
        return pieces
    }

    /** The cut right after the character at [start]. */
    private fun nextCut(
        text: String,
        start: Int,
    ): Int {
        val match = PLACEHOLDER.find(text, start)
        if (match != null && match.range.first == start) return match.range.last + 1
        return if (Character.isHighSurrogate(text[start]) && start + 1 < text.length) start + 2 else start + 1
    }

    /** [end] moved back so it splits neither a surrogate pair nor a placeholder (never before [start]). */
    private fun safeCut(
        text: String,
        start: Int,
        end: Int,
    ): Int {
        if (end >= text.length) return text.length
        var cut = end
        if (cut > start && Character.isLowSurrogate(text[cut])) cut--
        for (m in PLACEHOLDER.findAll(text, maxOf(0, cut - MAX_PLACEHOLDER_LENGTH))) {
            if (m.range.first >= cut) break
            if (m.range.first < cut && cut <= m.range.last) cut = m.range.first
        }
        return if (cut <= start) end else cut
    }

    companion object {
        private val PLACEHOLDER = Regex("\\{\\d+\\}")
        private const val MAX_PLACEHOLDER_LENGTH = 12

        // Cut right after each match, most natural first.
        private val BOUNDARIES =
            listOf(
                Regex("\\R+"),
                Regex("(?<=[.!?…])\\s+|(?<=[。！？])"),
                Regex("(?<=[,;:])\\s+|(?<=[，；：、])"),
                Regex("\\s+[-–—]\\s+|(?<=[–—])"),
                Regex("\\s+"),
            )

        /** [text] cut right after every match of [boundary]; joined, the pieces give [text] back. */
        fun cutAfter(
            text: String,
            boundary: Regex,
        ): List<String> {
            val pieces = ArrayList<String>()
            var last = 0
            for (m in boundary.findAll(text)) {
                val end = m.range.last + 1
                if (end <= last || end >= text.length) continue
                pieces.add(text.substring(last, end))
                last = end
            }
            if (last < text.length) pieces.add(text.substring(last))
            return pieces
        }
    }
}
