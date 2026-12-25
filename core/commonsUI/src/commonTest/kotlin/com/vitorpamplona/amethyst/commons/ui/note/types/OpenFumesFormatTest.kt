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
package com.vitorpamplona.amethyst.commons.ui.note.types

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OpenFumesFormatTest {
    @Test
    fun gasPriceWritesTheTenthOfACentAsASuperscript() {
        assertEquals("$2.89⁹", gasPrice(2899))
        assertEquals("$2.90", gasPrice(2900))
        assertEquals("$0.00", gasPrice(0))
    }

    @Test
    fun aNegativeOrAbsurdAmountIsADashNotACrash() {
        // "10000000000000000" read naively into thousandths wraps to this.
        val wrapped = "10000000000000000".toLong() * 1000
        assertEquals("—", gasPrice(wrapped))
        assertEquals("—", gasPrice(-1))
        assertEquals("—", gasPrice(Long.MIN_VALUE))
        assertEquals("—", gasPrice(Long.MAX_VALUE))
        assertEquals("—", usdText(-480))
        assertEquals("—", usdText(1_000_000_001L))
        assertEquals("$1000000.00", usdText(1_000_000_000L))
    }

    @Test
    fun usdTextKeepsATenthOfACentOnlyWhenThereIsOne() {
        assertEquals("$0.48", usdText(480))
        assertEquals("$1.00", usdText(1000))
        assertEquals("$0.485", usdText(485))
    }

    @Test
    fun evidenceLinksAreLabelledWithTheHostTheyOpen() {
        val good = evidenceLink("https://www.cornerfuel.example.com/locations")
        assertEquals("cornerfuel.example.com", good?.label)
        assertEquals("https://www.cornerfuel.example.com/locations", good?.url)
        // The text before `@` is a user name: the page is on evil.example.net.
        assertNull(evidenceLink("https://cornerfuel.example.com@evil.example.net/locations"))
        assertNull(evidenceLink("https://evil.example.net\\@cornerfuel.example.com/"))
        assertNull(evidenceLink("https://localhost/locations"))
        assertNull(evidenceLink("http://cornerfuel.example.com/"))
        assertNull(evidenceLink("https://xn--80ak6aa92e.com./"))
        assertNull(evidenceLink("https://ехаmple.com/"))
        assertEquals("evil.example.net", evidenceLink("https://evil.example.net#@cornerfuel.example.com")?.label)
    }

    @Test
    fun theMapZoomShowsTheWholeGeohashCell() {
        assertEquals(14.0, geohashZoom(6))
        assertEquals(16.0, geohashZoom(7))
        assertEquals(12.0, geohashZoom(5))
        assertEquals(17.0, geohashZoom(9))
        assertEquals(5.0, geohashZoom(1))
    }
}
