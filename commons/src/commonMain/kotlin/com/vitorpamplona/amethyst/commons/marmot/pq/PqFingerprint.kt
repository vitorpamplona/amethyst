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
package com.vitorpamplona.amethyst.commons.marmot.pq

/**
 * How a post-quantum key's fingerprint (SHA-256 of the key, 64 hex digits) is shown: groups of
 * four digits, so two people can read it to each other.
 */
object PqFingerprint {
    /** All 64 digits, four per group, [groupsPerLine] groups per line. */
    fun full(
        hash: String,
        groupsPerLine: Int = 4,
    ): String =
        hash
            .lowercase()
            .chunked(4)
            .chunked(groupsPerLine)
            .joinToString("\n") { it.joinToString(" ") }

    /** The first 16 digits, for a list row. */
    fun short(hash: String): String =
        hash
            .lowercase()
            .take(16)
            .chunked(4)
            .joinToString(" ")
}
