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

import com.vitorpamplona.amethyst.commons.actions.notes.NotePoll
import com.vitorpamplona.amethyst.commons.actions.notes.NotePollOption
import com.vitorpamplona.amethyst.commons.actions.notes.NotePostBuilder
import com.vitorpamplona.amethyst.commons.actions.notes.NotePostOptions
import com.vitorpamplona.amethyst.commons.model.AMETHYST_CLIENT_TAG_NAME
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.model.nipCDSlashCommands.SlashCommandTarget
import com.vitorpamplona.quartz.experimental.zapPolls.ZapPollEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip14Subject.subject
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip29RelayGroups.hTag
import com.vitorpamplona.quartz.nip88Polls.poll.PollEvent
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.client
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

    /** The slash command picker asks for the event before it is written: same kind, thread and group. */
    @Test
    fun aSlashCommandTargetIsTheReplyThatGoesOut() =
        runBlocking<Unit> {
            val cache = EventCache()
            val author = NostrSignerInternal(KeyPair())

            suspend fun sameAsBuilt(
                parent: Event,
                kind: Int,
                private: Boolean = false,
            ) {
                cache.justConsume(parent, null, true)
                val note = assertNotNull(cache.getNoteIfExists(parent.id))
                val built = assertNotNull(NotePostBuilder(cache).build(NotePostOptions(message = "/ban", replyingTo = note, privateNote = private)))
                val target = SlashCommandTarget.ofPost(note, isPrivate = private)

                assertEquals(kind, target.kind)
                assertEquals(built.kind, target.kind)

                fun Array<Array<String>>.places() = filter { it[0] in setOf("e", "E", "h", "k", "K") }.map { listOf(it[0], it[1]) }
                assertEquals(built.tags.places(), target.tags.places())
            }

            val amethystThread = author.sign(TextNoteEvent.build("a new thread") { client(AMETHYST_CLIENT_TAG_NAME) })
            sameAsBuilt(amethystThread, CommentEvent.KIND)
            sameAsBuilt(amethystThread, TextNoteEvent.KIND, private = true)
            sameAsBuilt(author.sign(TextNoteEvent.build("in a group") { hTag("room") }), TextNoteEvent.KIND)
            assertEquals(TextNoteEvent.KIND, SlashCommandTarget.ofPost(null).kind)
        }

    @Test
    fun aForkNamesTheNoteAndSharesItsZaps() =
        runBlocking<Unit> {
            val cache = EventCache()
            val author = NostrSignerInternal(KeyPair())
            val original = author.sign(TextNoteEvent.build("their version"))
            cache.justConsume(original, null, true)
            val note = assertNotNull(cache.getNoteIfExists(original.id))
            val me = cache.getOrCreateUser(NostrSignerInternal(KeyPair()).pubKey)

            val template = assertNotNull(NotePostBuilder(cache).build(NotePostBuilder.forkOptions(note, "my version", me)))

            assertEquals(1, template.tags.count { it[0] == "e" && it[1] == original.id && "fork" in it })
            assertEquals(
                setOf(original.pubKey, me.pubkeyHex),
                template.tags
                    .filter { it[0] == "zap" }
                    .map { it[1] }
                    .toSet(),
            )

            // An anonymous fork or quote gives it all to the author: our share would sign it.
            assertEquals(listOf(original.pubKey), NotePostBuilder.forkOptions(note, "my version", null).zapSplits?.map { it.pubKeyHex })
            assertEquals(listOf(original.pubKey), NotePostBuilder.quoteZapSplits(note.author, null)?.map { it.pubKeyHex })
        }

    /** The composer shows the Subject row while a poll is on, so both poll kinds carry it. */
    @Test
    fun aPollKeepsItsSubject() =
        runBlocking<Unit> {
            val builder = NotePostBuilder(EventCache())
            val options = listOf(NotePollOption("0", "Purple"), NotePollOption("1", "Green"))

            val choice = assertNotNull(builder.build(NotePostOptions(message = "Which color?", subject = "Colors", poll = NotePoll.Choice(options, null, emptyList()))))
            assertEquals(PollEvent.KIND, choice.kind)
            assertEquals("Colors", choice.tags.subject())

            val zap = assertNotNull(builder.build(NotePostOptions(message = "Which color?", subject = "Colors", poll = NotePoll.Zap(options, null))))
            assertEquals(ZapPollEvent.KIND, zap.kind)
            assertEquals("Colors", zap.tags.subject())

            val blank = assertNotNull(builder.build(NotePostOptions(message = "Which color?", subject = " ", poll = NotePoll.Choice(options, null, emptyList()))))
            assertEquals(null, blank.tags.subject())
        }
}
