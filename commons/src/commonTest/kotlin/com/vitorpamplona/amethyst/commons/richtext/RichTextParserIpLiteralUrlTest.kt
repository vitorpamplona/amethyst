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

/**
 * A URL whose host is an IPv4 literal (`http://127.0.0.1:8765/a.mp4`, `http://192.168.0.12/`)
 * used to render as plain text on every platform: the top-level-domain check read the last
 * octet ("1") as a TLD and rejected it, because TLDs never start with a digit. With a scheme
 * written out the address is unambiguous, so it must be a link (or a relay, for ws/wss).
 * Without a scheme a dotted number ("1.2.3.4", "v2.10.3") stays text.
 */
class RichTextParserIpLiteralUrlTest {
    private fun segmentsOf(text: String) =
        RichTextParser()
            .parseText(text, EmptyTagList, null)
            .paragraphs
            .flatMap { it.words.unglued() }

    @Test
    fun loopbackHttpUrlWithPortIsALink() {
        val urls = UrlParser().parseValidUrls("watch http://127.0.0.1:8765/lab-r5.mp4 now")
        assertEquals(setOf("http://127.0.0.1:8765/lab-r5.mp4"), urls.withScheme)
    }

    @Test
    fun lanHttpUrlIsALink() {
        val segments =
            segmentsOf("the page http://192.168.0.12:8766/index.html is up")
                .filter { it is LinkSegment || it is VideoSegment || it is ImageSegment }
        assertEquals(listOf("http://192.168.0.12:8766/index.html"), segments.map { it.segmentText })
    }

    @Test
    fun ipVideoUrlIsMedia() {
        val segments = segmentsOf("http://192.168.0.12:8766/clip.mp4").filterIsInstance<VideoSegment>()
        assertEquals(listOf("http://192.168.0.12:8766/clip.mp4"), segments.map { it.segmentText })
    }

    @Test
    fun ipHttpsUrlWithoutPortIsALink() {
        val urls = UrlParser().parseValidUrls("https://10.0.0.5/path?q=1")
        assertEquals(setOf("https://10.0.0.5/path?q=1"), urls.withScheme)
    }

    @Test
    fun ipRelayUrlIsARelay() {
        val urls = UrlParser().parseValidUrls("add ws://127.0.0.1:7777 to your list")
        assertEquals(setOf("ws://127.0.0.1:7777"), urls.relayUrls)
    }

    @Test
    fun ipRelayUrlWithPathIsARelay() {
        val urls = UrlParser().parseValidUrls("ws://192.168.0.12:7777/ and wss://10.0.0.5")
        assertEquals(setOf("ws://192.168.0.12:7777/", "wss://10.0.0.5"), urls.relayUrls)
    }

    @Test
    fun outOfRangeOctetsStayText() {
        val urls = UrlParser().parseValidUrls("http://999.1.1.1/ and http://1.2.3/")
        assertEquals(emptySet(), urls.withScheme)
    }

    @Test
    fun schemelessDottedNumbersStayText() {
        val urls = UrlParser().parseValidUrls("version 1.2.3.4 and v2.10.3 and 192.168.0.12 shipped")
        assertEquals(emptySet(), urls.withScheme)
        assertEquals(emptySet(), urls.withoutScheme)
    }

    @Test
    fun hostWithNumericTldStillRejected() {
        val urls = UrlParser().parseValidUrls("http://example.123/")
        assertEquals(emptySet(), urls.withScheme)
    }
}
