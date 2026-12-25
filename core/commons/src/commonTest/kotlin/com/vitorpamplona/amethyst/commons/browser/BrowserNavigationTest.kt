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
package com.vitorpamplona.amethyst.commons.browser

import com.vitorpamplona.amethyst.commons.browser.BrowserNavigation.Kind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BrowserNavigationTest {
    @Test
    fun webPagesLoad() {
        assertEquals(Kind.LOAD, BrowserNavigation.of("https://example.com/a?b#c", isMainFrame = true))
        assertEquals(Kind.LOAD, BrowserNavigation.of("http://example.com/", isMainFrame = true))
        assertEquals(Kind.LOAD, BrowserNavigation.of("about:blank", isMainFrame = true))
        assertEquals(Kind.LOAD, BrowserNavigation.of("blob:https://example.com/123", isMainFrame = true))
    }

    @Test
    fun appSchemesGoToTheSystem() {
        assertEquals(Kind.SYSTEM, BrowserNavigation.of("nostr:npub1abc", isMainFrame = true))
        assertEquals(Kind.SYSTEM, BrowserNavigation.of("lightning:lnbc1", isMainFrame = true))
        assertEquals(Kind.SYSTEM, BrowserNavigation.of("mailto:a@b.c", isMainFrame = true))
        assertEquals(Kind.SYSTEM, BrowserNavigation.of("TEL:123", isMainFrame = true))
    }

    @Test
    fun theNappletHostsFilesAndTopLevelDataAreRefused() {
        listOf("https://napplet.local/", "http://x.napplet.local/a", "file:///etc/passwd", "javascript:alert(1)", "view-source:https://a.b").forEach {
            assertEquals(Kind.REFUSE, BrowserNavigation.of(it, isMainFrame = true), it)
        }
        assertEquals(Kind.REFUSE, BrowserNavigation.of("data:text/html,hi", isMainFrame = true))
        assertEquals(Kind.LOAD, BrowserNavigation.of("data:text/html,hi", isMainFrame = false))
    }

    @Test
    fun requestsMayLeaveForTheWebOnly() {
        assertTrue(BrowserNavigation.mayFetch("https://example.com/x.js"))
        assertTrue(BrowserNavigation.mayFetch("data:image/png;base64,AA"))
        assertFalse(BrowserNavigation.mayFetch("https://napplet.local/shell"))
        assertFalse(BrowserNavigation.mayFetch("file:///tmp/a"))
    }
}
