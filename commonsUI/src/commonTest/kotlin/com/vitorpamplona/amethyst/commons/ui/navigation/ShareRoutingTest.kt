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
package com.vitorpamplona.amethyst.commons.ui.navigation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ShareRoutingTest {
    @Test
    fun aTextGoesWhereAndroidSendsIt() {
        assertEquals(listOf(ShareTarget.NEW_POST, ShareTarget.DIRECT_MESSAGE, ShareTarget.HIGHLIGHT), shareTargetsFor(emptyList()))
    }

    @Test
    fun oneFileGoesByItsType() {
        assertEquals(listOf(ShareTarget.NEW_POST, ShareTarget.DIRECT_MESSAGE, ShareTarget.PICTURE, ShareTarget.SCAN_QR), shareTargetsFor(listOf("image/jpeg")))
        assertEquals(listOf(ShareTarget.NEW_POST, ShareTarget.DIRECT_MESSAGE, ShareTarget.SHORT_VIDEO, ShareTarget.VIDEO), shareTargetsFor(listOf("video/mp4")))
        assertEquals(listOf(ShareTarget.NEW_POST, ShareTarget.DIRECT_MESSAGE), shareTargetsFor(listOf("audio/mpeg")))
        assertEquals(listOf(ShareTarget.NEW_POST, ShareTarget.DIRECT_MESSAGE), shareTargetsFor(listOf("")))
    }

    @Test
    fun severalFilesOnlyGoWhereAllOfThemFit() {
        assertEquals(listOf(ShareTarget.NEW_POST, ShareTarget.PICTURE), shareTargetsFor(listOf("image/jpeg", "image/png")))
        assertEquals(listOf(ShareTarget.NEW_POST, ShareTarget.SHORT_VIDEO, ShareTarget.VIDEO), shareTargetsFor(listOf("video/mp4", "video/webm")))
        assertEquals(listOf(ShareTarget.NEW_POST, ShareTarget.VIDEO), shareTargetsFor(listOf("image/jpeg", "video/mp4")))
        assertEquals(listOf(ShareTarget.NEW_POST), shareTargetsFor(listOf("image/jpeg", "audio/mpeg")))
    }

    @Test
    fun theLinkIsSaidOnce() {
        assertEquals("Look\nhttps://a.b/c", sharedTextOf("Title", "Look", "https://a.b/c"))
        assertEquals("Look https://a.b/c", sharedTextOf("Title", "Look https://a.b/c", "https://a.b/c"))
        assertEquals("https://a.b/c", sharedTextOf("Title", "", "https://a.b/c"))
        assertEquals("Title", sharedTextOf("Title", " ", ""))
        assertNull(sharedTextOf("", "", ""))
    }
}
