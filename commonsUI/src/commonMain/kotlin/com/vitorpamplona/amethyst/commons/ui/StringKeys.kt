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
package com.vitorpamplona.amethyst.commons.ui

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * The labels a screen draws, by key, for pointing at one to fix its translation. While a recorder
 * is provided ([LocalStringKeys]), every [stringRes] and [pluralStringRes] below it records its key
 * and the text it has in the user's language, and, when [showKeys], draws the key instead of the
 * text: a picture taken then shows which key each label is.
 *
 * A static local on purpose: reading one costs no snapshot tracking at the 9,000-odd call sites,
 * and providing a new value recomposes the whole tree below it, which is what switching every
 * label at once needs.
 */
class StringKeyRecorder(
    val showKeys: Boolean,
    /** What some keys draw instead, to show a translation fix in place before it is sent. */
    val overrides: Map<String, LabelOverride> = emptyMap(),
) {
    private val seen = LinkedHashMap<String, DrawnLabel>()

    /** Each key drawn, in the order the screen composed them. */
    val drawn: Map<String, DrawnLabel> get() = seen

    internal fun record(
        key: String,
        template: String,
        shown: String,
    ) {
        if (key !in seen) seen[key] = DrawnLabel(template, shown)
    }
}

/**
 * What a key draws instead of the text the app has: given that text, still with its `%1$s`
 * (for a plural, the form the count picked), the text to draw in its place.
 */
fun interface LabelOverride {
    fun templateFor(current: String): String
}

/** A label as drawn: its text in the user's language with `%1$s` still in it, and as shown. */
data class DrawnLabel(
    val template: String,
    val shown: String,
)

val LocalStringKeys = staticCompositionLocalOf<StringKeyRecorder?> { null }
