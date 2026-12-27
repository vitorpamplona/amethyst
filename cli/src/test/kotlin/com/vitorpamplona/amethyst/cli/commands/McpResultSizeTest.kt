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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.quartz.nip01Core.core.Event
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What strangers wrote reaches an agent in a size it can read, and what is missing is said. */
class McpResultSizeTest {
    private fun note(
        content: String,
        tags: Array<Array<String>> = emptyArray(),
    ) = Event("a".repeat(64), "b".repeat(64), 1, 1, tags, content, "c".repeat(128))

    private fun size(value: Any?) = CliJson.encode(value).length

    @Test
    fun anEventThatFitsIsWhole() {
        val shown = McpResultSize.event(note("hi", arrayOf(arrayOf("t", "x"))))
        assertEquals("hi", shown["content"])
        assertFalse("cut" in shown)
    }

    @Test
    fun aLongEventIsCutAndSaysSo() {
        val emoji = "\uD83D\uDE00"
        val long = McpResultSize.event(note("x" + emoji.repeat(500_000)))
        assertTrue(size(long) <= McpResultSize.EVENT_CHARS)
        assertContains(long["cut"].toString(), "of 1000001 characters")
        assertTrue((long["content"] as String).removePrefix("x").endsWith(emoji), "no half emoji")

        val tagged = McpResultSize.event(note("short", Array(100_000) { arrayOf("p", "d".repeat(64)) }))
        assertTrue(size(tagged) <= McpResultSize.EVENT_CHARS)
        assertEquals("short", tagged["content"])

        val oneTag = McpResultSize.event(note("short", arrayOf(arrayOf("t", "z".repeat(100_000)))))
        assertTrue(size(oneTag) <= McpResultSize.EVENT_CHARS)
    }

    @Test
    fun aListStopsAtTheCapAndCountsTheRest() {
        val events = List(100) { McpResultSize.event(note("y".repeat(10_000))) }
        val list = McpResultSize.list("events", events)
        assertTrue(size(list) <= McpResultSize.RESULT_CHARS + 200)
        val kept = (list["events"] as List<*>).size
        assertContains(list["left_out"].toString(), "${100 - kept} of 100")
        assertFalse("left_out" in McpResultSize.list("events", events.take(2)))
    }
}
