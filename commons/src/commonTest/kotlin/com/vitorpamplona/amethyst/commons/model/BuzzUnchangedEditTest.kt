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
package com.vitorpamplona.amethyst.commons.model

import com.vitorpamplona.quartz.buzz.stream.StreamMessageEditEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent
import com.vitorpamplona.quartz.utils.EventFactory
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A Buzz edit that leaves the text, attachments and emoji as they are is not worth sending. */
class BuzzUnchangedEditTest {
    private val alice = "a".repeat(64)
    private val context = UserContext { addr -> AddressableNote(addr) }
    private val image = arrayOf("imeta", "url https://example.com/a.png", "m image/png")

    private fun event(
        id: String,
        kind: Int,
        content: String,
        createdAt: Long,
        tags: Array<Array<String>> = emptyArray(),
    ): Event = EventFactory.create(id, alice, createdAt, kind, tags, content, "")

    private fun note(event: Event): Note = Note(event.id).also { it.loadEvent(event, User(alice, context), emptyList()) }

    private fun message(tags: Array<Array<String>> = emptyArray()) = note(event("0".repeat(64), ChatEvent.KIND, "hello", 1_800_000_000L, arrayOf(arrayOf("h", "c")) + tags))

    @Test
    fun sameTextAsTheOriginalIsUnchanged() {
        val m = message()
        assertTrue(m.isUnchangedByBuzzEdit("hello", arrayOf(arrayOf("h", "c"), arrayOf("e", m.idHex))))
        assertFalse(m.isUnchangedByBuzzEdit("hello!", arrayOf(arrayOf("h", "c"), arrayOf("e", m.idHex))))
    }

    @Test
    fun theNewestEditIsWhatTheTextIsComparedTo() {
        val m = message()
        m.addEdit(note(event("1".repeat(64), StreamMessageEditEvent.KIND, "hello there", 1_800_000_100L, arrayOf(arrayOf("h", "c"), arrayOf("e", m.idHex)))))
        assertTrue(m.isUnchangedByBuzzEdit("hello there", emptyArray()))
        assertFalse(m.isUnchangedByBuzzEdit("hello", emptyArray()))
    }

    @Test
    fun droppingAnAttachmentIsAChange() {
        val m = message(arrayOf(image))
        assertTrue(m.isUnchangedByBuzzEdit("hello", arrayOf(image)))
        assertFalse(m.isUnchangedByBuzzEdit("hello", emptyArray()))
    }
}
