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
package com.vitorpamplona.amethyst.commons.media

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FileDescriptionTest {
    @Test
    fun plainTextIsKept() {
        assertEquals("A cat", readableFileDescription("  A cat \n"))
    }

    @Test
    fun blankIsNull() {
        assertNull(readableFileDescription("   "))
    }

    @Test
    fun gifdexJsonYieldsTitle() {
        val content =
            "{\"queryKey\":\"carls jr red sauce girl eating burger\",\"title\":\"Carls Jr Breakfast Burger GIF - Carls jr Breakfast burger Burger - Discover & Share GIFs\"," +
                "\"sourceUrl\":\"https://media.tenor.com/bJjgWhJox2AAAAAM/carls-jr-western-bacon-cheeseburger.gif\",\"mimeType\":\"image/gif\",\"animated\":true," +
                "\"createdAt\":\"2027-01-02T15:35:21.704Z\",\"pageUrl\":\"https://tenor.com/view/carls-jr-breakfast-burger-gif-615461207330770779\"}"
        assertEquals("Carls Jr Breakfast Burger GIF - Carls jr Breakfast burger Burger - Discover & Share GIFs", readableFileDescription(content))
    }

    @Test
    fun jsonWithoutCaptionIsNull() {
        assertNull(readableFileDescription("{\"sourceUrl\":\"https://x.com/a.gif\",\"animated\":true}"))
    }

    @Test
    fun blankTitleFallsToNextKey() {
        assertEquals("desc", readableFileDescription("{\"title\":\" \",\"description\":\"desc\"}"))
    }

    @Test
    fun braceTextThatIsNotJsonIsKept() {
        assertEquals("{not json}", readableFileDescription("{not json}"))
    }
}
