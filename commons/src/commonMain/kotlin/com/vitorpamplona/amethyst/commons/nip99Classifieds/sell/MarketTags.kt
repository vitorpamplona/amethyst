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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.sell

import com.vitorpamplona.quartz.nip01Core.core.TagArray

/** An amount with its unit, as a seller typed it: `250` `g`, `10x20x5` `cm`. */
data class Measure(
    val value: String,
    val unit: String,
)

/** The first `[name, value, unit]` tag; null when absent or blank. */
internal fun TagArray.measure(name: String): Measure? =
    firstOrNull { it.size > 1 && it[0] == name && it[1].isNotBlank() }
        ?.let { Measure(it[1].trim(), it.getOrNull(2)?.trim().orEmpty()) }

internal fun Measure.toTag(name: String): Array<String> = arrayOf(name, value.trim(), unit.trim())

/** `["dim", "10x20x5", "cm"]` read as its three sides; null when it isn't three plain decimals. */
fun Measure.sides(): Triple<String, String, String>? {
    val parts = value.split('x', 'X', '\u00D7').map { it.trim() }
    if (parts.size != 3 || parts.any { PriceInput.decimal(it) == null }) return null
    return Triple(parts[0], parts[1], parts[2])
}
