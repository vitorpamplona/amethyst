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

import kotlin.test.Test
import kotlin.test.assertEquals

class PqFingerprintTest {
    private val hash = "40E1DC0C5DABF496225CF8D8883D1862C899D15C4956C4805D52EC028FCA5EEE"

    @Test
    fun fullIsSixteenGroupsOfFourOnFourLines() {
        assertEquals(
            "40e1 dc0c 5dab f496\n225c f8d8 883d 1862\nc899 d15c 4956 c480\n5d52 ec02 8fca 5eee",
            PqFingerprint.full(hash),
        )
    }

    @Test
    fun shortIsTheFirstSixteenDigits() {
        assertEquals("40e1 dc0c 5dab f496", PqFingerprint.short(hash))
    }
}
