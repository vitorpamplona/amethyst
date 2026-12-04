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
package com.vitorpamplona.amethyst.commons.richtext

class ExpandableTextCutOffCalculator {
    companion object {
        private const val SHORT_TEXT_LENGTH = 350
        private const val SHORTEN_AFTER_LINES = 10
        private const val TOO_FAR_SEARCH_THE_OTHER_WAY = 450

        /**
         * The longest word kept whole as an [isAtomicToken]. Real tokens stay well under it (a
         * cashu token of many proofs is a few KB); past it the "token" is a run of text that only
         * starts like one, and keeping it whole would show all of it.
         */
        const val MAX_ATOMIC_TOKEN_LENGTH = 16_384

        fun indexToCutOff(content: String): Int {
            // Cuts the text at the first break after SHORT_TEXT_LENGTH characters. A break is any
            // whitespace: tabs, carriage returns and Unicode spaces end a word as a space does, and a
            // text that only used them was one word, drawn whole.
            val firstBreakAfterCut = indexOfBreak(content, SHORT_TEXT_LENGTH)

            // Cuts the text if too many new lines have passed.
            val firstLineAfterLineLimits = nthLineEnd(content, SHORTEN_AFTER_LINES)

            // gets the minimum of them all.
            val min = minOf(firstBreakAfterCut, firstLineAfterLineLimits)

            val result =
                if (min > TOO_FAR_SEARCH_THE_OTHER_WAY) {
                    // if it is still too big, finds the last break BEFORE the cut off.
                    val lastBreakBeforeCut = lastIndexOfBreak(content, minOf(SHORT_TEXT_LENGTH, content.length))
                    val cutBefore = if (lastBreakBeforeCut < 0) minOf(SHORT_TEXT_LENGTH, content.length) else lastBreakBeforeCut

                    // No break between the cut and TOO_FAR_SEARCH_THE_OTHER_WAY, so one word runs
                    // across SHORT_TEXT_LENGTH, from after the last break before it to `min`. When
                    // that word is a token the parser draws as a single widget (a cashu token, an
                    // invoice, a nostr: link), cutting it leaves an unparseable fragment, and
                    // cutting before it hides the widget behind "Show More": keep it whole, up to
                    // the size of a real one.
                    val wordStart = lastBreakBeforeCut + 1
                    if (min - wordStart <= MAX_ATOMIC_TOKEN_LENGTH && isAtomicToken(content, wordStart)) min else cutBefore
                } else {
                    min
                }

            // Only returns if the difference between short and long posts is more than 100 chars or too many new lines.
            return if (result == firstLineAfterLineLimits || result + 100 < content.length) {
                result
            } else {
                content.length
            }
        }

        /** The first whitespace at or after [from], or the length of [content] when there is none. */
        private fun indexOfBreak(
            content: String,
            from: Int,
        ): Int {
            var i = from
            while (i < content.length) {
                if (content[i].isWhitespace()) return i
                i++
            }
            return content.length
        }

        /** The last whitespace before [end], or -1 when there is none. */
        private fun lastIndexOfBreak(
            content: String,
            end: Int,
        ): Int {
            var i = end - 1
            while (i >= 0) {
                if (content[i].isWhitespace()) return i
                i--
            }
            return -1
        }

        /**
         * Where the [n]th line ends, or the length of [content] when it has fewer lines. A line ends
         * at `\n`, and at a `\r` not followed by one, as Markdown does.
         */
        private fun nthLineEnd(
            content: String,
            n: Int,
        ): Int {
            var found = 0
            for (i in content.indices) {
                val c = content[i]
                if (c == '\n' || (c == '\r' && (i + 1 == content.length || content[i + 1] != '\n'))) {
                    if (++found == n) return i
                }
            }
            return content.length
        }

        /**
         * Whether the word at [from] is drawn as one widget whose size does not depend on its
         * length, so it must never be split: cashu tokens, lightning invoices and LNURLs, CLINK
         * offers and NIP-19 entities. Mirrors the prefixes `RichTextParser.wordIdentifier` checks.
         */
        private fun isAtomicToken(
            content: String,
            from: Int,
        ): Boolean =
            content.startsWith("cashuA", from, true) ||
                content.startsWith("cashuB", from, true) ||
                content.startsWith("lnbc", from, true) ||
                content.startsWith("lnurl", from, true) ||
                content.startsWith("noffer1", from, true) ||
                RichTextParser.startsWithNIP19Scheme(content, from)
    }
}

fun String.nthIndexOf(
    ch: Char,
    N: Int,
): Int {
    var occur = N
    var pos = -1

    while (occur > 0) {
        // calling the native function multiple times is faster than looping just once
        pos = indexOf(ch, pos + 1)
        if (pos == -1) return -1
        occur--
    }

    return if (occur == 0) pos else -1
}
