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

import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A muted thread stays muted for replies that name their root wrongly or not at all: the reply's
 * cached ancestry is walked too, not only the root it claims.
 */
class MutedThreadsTest {
    private val alice = NostrSignerSync(KeyPair())
    private val troll = NostrSignerSync(KeyPair())

    private fun randomHex() = Random.nextBytes(32).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    private val cache = EventCache()
    private val root = alice.sign<TextNoteEvent>(1_000, TextNoteEvent.KIND, emptyArray(), "root")
    private val reply = alice.sign<TextNoteEvent>(1_001, TextNoteEvent.KIND, arrayOf(arrayOf("e", root.id, "", "root")), "reply")
    private val muted = setOf(root.id)

    init {
        cache.justConsume(root, null, false)
        cache.justConsume(reply, null, false)
    }

    private fun consume(tags: Array<Array<String>>): Note {
        val event = troll.sign<TextNoteEvent>(1_002, TextNoteEvent.KIND, tags, "spam")
        cache.justConsume(event, null, false)
        return cache.getNoteIfExists(event.id)!!
    }

    @Test
    fun aProperReplyIsMuted() {
        assertTrue(cache.getNoteIfExists(reply.id)!!.isInMutedThread(muted))
    }

    @Test
    fun aReplyWithABogusRootIsStillMuted() {
        val note = consume(arrayOf(arrayOf("e", randomHex(), "", "root"), arrayOf("e", reply.id, "", "reply")))
        assertTrue(note.isInMutedThread(muted))
    }

    @Test
    fun aReplyWithOnlyAReplyMarkerIsStillMuted() {
        val note = consume(arrayOf(arrayOf("e", reply.id, "", "reply")))
        assertTrue(note.isInMutedThread(muted))
    }

    @Test
    fun aDeepReplyChainIsStillMuted() {
        var parent = reply.id
        var last: Note? = null
        repeat(5) {
            last = consume(arrayOf(arrayOf("e", parent, "", "reply")))
            parent = last!!.idHex
        }
        assertTrue(last!!.isInMutedThread(muted))
    }

    @Test
    fun anUnrelatedNoteIsNotMuted() {
        assertFalse(consume(emptyArray()).isInMutedThread(muted))
        assertFalse(cache.getNoteIfExists(reply.id)!!.isInMutedThread(emptySet()))
    }
}
