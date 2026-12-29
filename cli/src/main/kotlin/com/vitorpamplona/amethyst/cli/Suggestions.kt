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
package com.vitorpamplona.amethyst.cli

private const val MAX_DISTANCE = 2

/** Up to this length two edits make a different word (`post` is not `list`), so one is the limit. */
private const val SHORT_WORD = 4

/**
 * The one of [known] closest to [typed], or null when none is within two edits (a swap of neighbours
 * is one) or the word is too short for two edits to mean anything. For an error message only: a guess
 * is never run.
 */
fun closest(
    typed: String,
    known: Iterable<String>,
): String? {
    val limit =
        if (typed.length < 2) {
            0
        } else if (typed.length <= SHORT_WORD) {
            1
        } else {
            MAX_DISTANCE
        }
    return known
        .map { it to editDistance(typed, it) }
        .filter { it.second in 1..limit }
        .minWithOrNull(compareBy({ it.second }, { it.first }))
        ?.first
}

/** Insertions, deletions, substitutions and swaps of neighbours that turn [a] into [b]. */
internal fun editDistance(
    a: String,
    b: String,
): Int {
    val rows = Array(a.length + 1) { i -> IntArray(b.length + 1) { j -> if (i == 0) j else i } }
    for (i in 1..a.length) {
        for (j in 1..b.length) {
            val same = if (a[i - 1] == b[j - 1]) 0 else 1
            var best = minOf(rows[i - 1][j] + 1, rows[i][j - 1] + 1, rows[i - 1][j - 1] + same)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) best = minOf(best, rows[i - 2][j - 2] + 1)
            rows[i][j] = best
        }
    }
    return rows[a.length][b.length]
}
