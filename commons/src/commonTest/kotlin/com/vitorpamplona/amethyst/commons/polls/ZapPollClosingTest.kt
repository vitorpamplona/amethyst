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
package com.vitorpamplona.amethyst.commons.polls

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ZapPollClosingTest {
    private val now = 1_800_000_000L

    @Test
    fun aClosingDateClosesThePollAtThatTime() {
        // What the composer writes: a timestamp. The card used to read it as days and never closed.
        assertTrue(isZapPollClosed(closedAt = now - 1, createdAt = now - 3_600, now = now))
        assertFalse(isZapPollClosed(closedAt = now + 60, createdAt = now - 3_600, now = now))
    }

    @Test
    fun aSmallValueIsDaysAfterThePollAsEarlyPollsWroteIt() {
        assertFalse(isZapPollClosed(closedAt = 2, createdAt = now - 86_400, now = now))
        assertTrue(isZapPollClosed(closedAt = 1, createdAt = now - 3 * 86_400, now = now))
        // Two minutes a day of leeway for zaps still on their way.
        assertFalse(isZapPollClosed(closedAt = 1, createdAt = now - 86_400 - 60, now = now))
    }
}
