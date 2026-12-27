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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The id of a gift-wrapped note says which conversation someone reads: no relay is asked about it. */
class PrivateNotesTest {
    private val secret = "a".repeat(64)
    private val other = "b".repeat(64)

    @Test
    fun aRequestForAPrivateNoteIsDropped() {
        assertNull(PrivateNotes.withoutIds(Filter(ids = listOf(secret)), setOf(secret)))
        assertNull(PrivateNotes.withoutIds(Filter(kinds = listOf(7), tags = mapOf("e" to listOf(secret))), setOf(secret)))
    }

    @Test
    fun theRestOfTheRequestStays() {
        assertEquals(listOf(other), PrivateNotes.withoutIds(Filter(ids = listOf(secret, other)), setOf(secret))?.ids)
        assertEquals(mapOf("e" to listOf(other)), PrivateNotes.withoutIds(Filter(tags = mapOf("e" to listOf(other, secret))), setOf(secret))?.tags)
        assertEquals(listOf(1), PrivateNotes.withoutIds(Filter(kinds = listOf(1)), setOf(secret))?.kinds)
    }
}
