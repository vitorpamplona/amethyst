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
package com.vitorpamplona.amethyst.commons.relays.eventsync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CopyRefusalsTest {
    private val id = "ab".repeat(32)

    @Test
    fun theSameWordsAreOneReasonWhateverEventTheyName() {
        val refusals =
            CopyRefusals()
                .plus("blocked: event $id not wanted", false)
                .plus("blocked: event ${"cd".repeat(32)} not wanted", false)
                .plus("restricted: pay first", false)
        assertEquals(3, refusals.count)
        assertEquals(mapOf("blocked: event … not wanted" to 2, "restricted: pay first" to 1), refusals.reasons)
        assertEquals("blocked: event … not wanted", refusals.mainReason)
    }

    @Test
    fun aRelayThatWordsEachRefusalDifferentlyKeepsOnlyAFew() {
        val refusals = (1..1_000).fold(CopyRefusals()) { all, n -> all.plus("error $n", false) }
        assertEquals(1_000, refusals.count)
        assertEquals(CopyRefusals.MAX_REASONS, refusals.reasons.size)
    }

    @Test
    fun aRateLimitIsNoRefusal() {
        val refusals = CopyRefusals().plus("rate-limited: slow down", true)
        assertEquals(0, refusals.count)
        assertEquals("rate-limited: slow down", refusals.rateLimit)
        assertNull(refusals.mainReason)
    }

    @Test
    fun itsWordsFitOnOneShortLine() {
        assertEquals("a b c", CopyRefusals.tidy(" a\n\tb\u0007 c\n"))
        assertEquals("blocked: gpj.exe", CopyRefusals.tidy("blocked: \u202Egpj.exe\u2069\u200B"))
        assertTrue(CopyRefusals.tidy("x".repeat(5_000)).length < 200)
        assertEquals(0, CopyRefusals().plus("", false).reasons.size)
    }

    /** The screen said "The relay says:" and nothing after it. */
    @Test
    fun aRefusalWithoutWordsKeepsTheOnesBefore() {
        assertEquals(null, CopyRefusals().plus("", forNow = true).rateLimit)
        assertEquals("rate-limited: slow", CopyRefusals().plus("rate-limited: slow", forNow = true).plus(" ", forNow = true).rateLimit)
    }
}
