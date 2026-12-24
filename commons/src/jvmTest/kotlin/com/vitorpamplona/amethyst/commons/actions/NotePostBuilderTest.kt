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
package com.vitorpamplona.amethyst.commons.actions

import com.vitorpamplona.amethyst.commons.actions.notes.NotePostBuilder
import com.vitorpamplona.amethyst.commons.actions.notes.NotePostOptions
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class NotePostBuilderTest {
    @Test
    fun aCommentReplyTagsTheParentsAuthorOnce() =
        runBlocking<Unit> {
            val cache = EventCache()
            val author = NostrSignerInternal(KeyPair())
            val parent = author.sign(TextNoteEvent.build("a new thread"))
            cache.justConsume(parent, null, true)
            val parentNote = assertNotNull(cache.getNoteIfExists(parent.id))

            val template = assertNotNull(NotePostBuilder(cache).build(NotePostOptions(message = "a reply", replyingTo = parentNote, asComment = true)))

            assertEquals(CommentEvent.KIND, template.kind)
            val lowerP = template.tags.filter { it[0] == "p" && it[1] == parent.pubKey }
            assertEquals(1, lowerP.size, "the parent's author is the reply p once: ${template.tags.map { it.toList() }}")
            assertEquals(1, template.tags.count { it[0] == "P" && it[1] == parent.pubKey }, "and the root author once")
        }
}
