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
package com.vitorpamplona.amethyst.commons.model.composer

import kotlin.test.Test
import kotlin.test.assertEquals

/** The share of the zaps the composer gives its own author must not survive into an anonymous post. */
class SplitBuilderTest {
    private fun SplitBuilder<String>.shares() = items.associate { it.key to (it.percentage * 100).toInt() }

    @Test
    fun theOwnDefaultGoesAndComesBack() {
        val split = SplitBuilder<String>()
        split.addDefaults("author", 0.9f, "me")
        assertEquals(mapOf("author" to 90, "me" to 10), split.shares())

        split.withdrawOwnDefault()
        assertEquals(mapOf("author" to 100), split.shares())

        split.restoreOwnDefault()
        assertEquals(mapOf("author" to 90, "me" to 10), split.shares())
    }

    @Test
    fun whoeverWasAddedByHandStays() {
        val split = SplitBuilder<String>()
        split.addDefaults("author", 0.8f, "me")
        split.addItem("friend")
        split.withdrawOwnDefault()
        assertEquals(setOf("author", "friend"), split.items.map { it.key }.toSet())

        val byHand = SplitBuilder<String>()
        byHand.addItem("me")
        byHand.addDefaults("author", 0.9f, "me")
        byHand.withdrawOwnDefault()
        assertEquals(setOf("me", "author"), byHand.items.map { it.key }.toSet())
    }

    @Test
    fun aShareReadFromADraftCanBeTheDefault() {
        val split = SplitBuilder<String>()
        split.addItem("author", 0.9f)
        split.addItem("me", 0.1f)
        split.withdrawOwnDefault()
        assertEquals(2, split.items.size)
        split.assumeDefault("me")
        split.withdrawOwnDefault()
        assertEquals(mapOf("author" to 100), split.shares())
    }
}
