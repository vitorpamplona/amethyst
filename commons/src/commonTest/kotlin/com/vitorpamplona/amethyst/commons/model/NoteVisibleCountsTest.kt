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
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import kotlin.test.Test
import kotlin.test.assertEquals

/** The reaction and repost counters leave out the users the account hides. */
class NoteVisibleCountsTest {
    private val alice = NostrSignerSync(KeyPair())
    private val friend = NostrSignerSync(KeyPair())
    private val muted = List(5) { NostrSignerSync(KeyPair()) }

    @Test
    fun hiddenUsersAreNotCounted() {
        val cache = EventCache()
        val post = alice.sign<TextNoteEvent>(1_000, TextNoteEvent.KIND, emptyArray(), "hi")
        cache.justConsume(post, null, false)

        (muted + friend).forEach { who ->
            val target = arrayOf(arrayOf("e", post.id), arrayOf("p", post.pubKey))
            cache.justConsume(who.sign<ReactionEvent>(1_001, ReactionEvent.KIND, target, "+"), null, false)
            cache.justConsume(who.sign<RepostEvent>(1_001, RepostEvent.KIND, target, ""), null, false)
        }

        val note = cache.getNoteIfExists(post.id)!!
        val hidden = muted.map { it.pubKey }.toSet()
        assertEquals(6, note.countReactions())
        assertEquals(1, note.countReactions { it in hidden })
        assertEquals(1, note.countBoosts { it in hidden })
        assertEquals(6, note.countBoosts { false })
    }
}
