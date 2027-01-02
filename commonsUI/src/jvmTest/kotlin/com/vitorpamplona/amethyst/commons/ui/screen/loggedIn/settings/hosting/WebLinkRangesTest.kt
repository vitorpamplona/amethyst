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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.hosting

import kotlin.test.Test
import kotlin.test.assertEquals

class WebLinkRangesTest {
    private fun links(text: String) = webLinkRanges(text).map { text.substring(it) }

    @Test
    fun theHostsTermsMessageLinksItsPage() {
        val message = "This order form requires you to accept its terms. Read https://blesta.sovereignhybridcompute.com/tos and send tos_accepted: true with the order."
        assertEquals(listOf("https://blesta.sovereignhybridcompute.com/tos"), links(message))
    }

    @Test
    fun sentencePunctuationStaysOutOfTheLink() {
        assertEquals(listOf("https://example.com/a?b=1"), links("See https://example.com/a?b=1."))
        assertEquals(listOf("http://x.onion/"), links("(at http://x.onion/)"))
        assertEquals(listOf("https://a.com", "https://b.com/x"), links("https://a.com, then https://b.com/x!"))
    }

    @Test
    fun noAddressNoLink() {
        assertEquals(emptyList(), links("The setup failed at packages"))
        assertEquals(emptyList(), links("https:// alone"))
        assertEquals(emptyList(), links("ftp://example.com and javascript:alert(1)"))
    }
}
