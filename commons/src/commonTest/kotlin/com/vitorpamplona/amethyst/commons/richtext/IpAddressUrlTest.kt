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
package com.vitorpamplona.amethyst.commons.richtext

import com.vitorpamplona.amethyst.commons.model.EmptyTagList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class IpAddressUrlTest {
    private val image = "https://138.197.111.194/f5a5d428f604ef1ee8646ae17c6ff716f915237db7b185cca44351edca6f0c2d.jpg"

    @Test
    fun aUrlOnAnIpAddressIsAUrl() {
        // A server of your own answers on its address until it has a domain: its files must still
        // show as files, and its relays as relays.
        val urls = UrlParser().parseValidUrls("Testing my own server\n$image and wss://138.197.111.194/dm")
        assertEquals(setOf(image), urls.withScheme)
        assertEquals(setOf("wss://138.197.111.194/dm"), urls.relayUrls)
    }

    @Test
    fun anImageOnAnIpAddressRendersAsAnImage() {
        val words =
            RichTextParser()
                .parseText("Testing my own server\n$image", EmptyTagList, null)
                .paragraphs
                .flatMap { it.words.unglued() }
        assertTrue(words.any { it is ImageSegment && it.segmentText == image }, words.toString())
    }

    @Test
    fun numbersWithoutASchemeStayText() {
        // Version numbers and the like look like an address but were never written as a link.
        val urls = UrlParser().parseValidUrls("Update to 1.22.2.4 or 10.0.0.1 today")
        assertTrue(urls.withScheme.isEmpty() && urls.withoutScheme.isEmpty(), urls.toString())
    }
}
