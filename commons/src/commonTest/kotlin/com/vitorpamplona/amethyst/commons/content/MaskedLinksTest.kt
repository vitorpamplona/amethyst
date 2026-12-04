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
package com.vitorpamplona.amethyst.commons.content

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MaskedLinksTest {
    @Test
    fun aLabelNamingAnotherSiteRevealsTheHost() {
        assertEquals("evil.example", MaskedLinks.revealOf("https://paypal.com", "https://evil.example/login"))
        assertEquals("evil.example", MaskedLinks.revealOf("paypal.com", "https://evil.example"))
        assertEquals("paypal.com.evil.example", MaskedLinks.revealOf("www.paypal.com/signin", "https://paypal.com.evil.example/"))
        assertEquals("evil.example", MaskedLinks.revealOf("https://paypal.com", "https://paypal.com@evil.example/"))
        assertEquals("xn--pypal-4ve.com", MaskedLinks.revealOf("paypal.com", "https://xn--pypal-4ve.com"))
    }

    @Test
    fun aLabelNamingTheSameSiteRevealsNothing() {
        assertNull(MaskedLinks.revealOf("paypal.com", "https://www.paypal.com/x"))
        assertNull(MaskedLinks.revealOf("https://example.com/a", "https://example.com/b"))
        assertNull(MaskedLinks.revealOf("github.com", "https://gist.github.com/x"))
        assertNull(MaskedLinks.revealOf("Example.COM.", "HTTPS://EXAMPLE.com:8443/"))
    }

    @Test
    fun ordinaryLabelsRevealNothing() {
        assertNull(MaskedLinks.revealOf("read more", "https://evil.example"))
        assertNull(MaskedLinks.revealOf("here", "https://example.com"))
        assertNull(MaskedLinks.revealOf("v1.2", "https://example.com"))
        assertNull(MaskedLinks.revealOf("@alice", "nostr:npub1abc"))
        assertNull(MaskedLinks.revealOf("write me", "mailto:a@example.com"))
        assertNull(MaskedLinks.revealOf("the intro", "#intro"))
        assertNull(MaskedLinks.revealOf("notes", "./notes.md"))
    }

    @Test
    fun otherSchemesAreNamed() {
        assertEquals("nostrconnect:", MaskedLinks.revealOf("Open your feed", "nostrconnect://abc?relay=wss://r.example"))
        assertEquals("lightning:", MaskedLinks.revealOf("Donate", "lightning:lnbc1..."))
        assertEquals("javascript:", MaskedLinks.revealOf("https://example.com", "JavaScript:alert(1)"))
        assertNull(MaskedLinks.revealOf("lightning:lnbc1...", "lightning:lnbc1..."))
        assertNull(MaskedLinks.revealOf("nostrconnect: pair here", "nostrconnect://abc"))
    }
}
