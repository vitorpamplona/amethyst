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
import com.vitorpamplona.amethyst.commons.actions.notes.ReplyForm
import com.vitorpamplona.amethyst.commons.model.AMETHYST_CLIENT_TAG_NAME
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.SecretKeyGuardSigner
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.model.nipCDSlashCommands.SlashCommandTarget
import com.vitorpamplona.amethyst.commons.notices.NoteActionNotice
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.quartz.experimental.zapPolls.ZapPollEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip14Subject.subject
import com.vitorpamplona.quartz.nip19Bech32.toNsec
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip29RelayGroups.hTag
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip88Polls.poll.PollEvent
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.client
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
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

    /** A reply's `:shortcode:`s are resolved whichever kind it becomes. */
    @Test
    fun aReplyCarriesTheEmojiItUses() =
        runBlocking<Unit> {
            val cache = EventCache()
            val author = NostrSignerInternal(KeyPair())
            val parent = author.sign(TextNoteEvent.build("a note"))
            cache.justConsume(parent, null, true)
            val parentNote = assertNotNull(cache.getNoteIfExists(parent.id))

            for (asComment in listOf(false, true)) {
                val reply =
                    ReplyActions.reply(NotePostOptions(message = "nice :gm:", replyingTo = parentNote, asComment = asComment), author, cache) { text ->
                        if (":gm:" in text) listOf(EmojiUrlTag("gm", "https://example.com/gm.png")) else emptyList()
                    }
                assertEquals(if (asComment) CommentEvent.KIND else TextNoteEvent.KIND, reply.kind)
                assertEquals(listOf("emoji", "gm", "https://example.com/gm.png"), reply.tags.single { it[0] == "emoji" }.take(3))
            }
        }

    /** One template of each kind the builder writes, with [options] on top. */
    private suspend fun everyKind(
        cache: EventCache,
        parent: Note,
        options: NotePostOptions.() -> NotePostOptions,
    ): List<EventTemplate<out Event>> {
        val poll = listOf(NotePollOption("a", "one"), NotePollOption("b", "two"))
        return listOf(
            NotePostOptions("hi"),
            NotePostOptions("hi", replyingTo = parent, asComment = true),
            NotePostOptions("hi", poll = NotePoll.Choice(poll, null, emptyList())),
            NotePostOptions("hi", poll = NotePoll.Zap(poll, null)),
            NotePostOptions("hi", subject = "Title", groupThreadId = "room"),
        ).map { assertNotNull(NotePostBuilder(cache).build(it.options())) }
    }

    private suspend fun parentIn(cache: EventCache): Note {
        val parent = NostrSignerInternal(KeyPair()).sign(TextNoteEvent.build("a note"))
        cache.justConsume(parent, null, true)
        return assertNotNull(cache.getNoteIfExists(parent.id))
    }

    @Test
    fun mentionsExtraTagsAndTheDateReachEveryKind() =
        runBlocking<Unit> {
            val cache = EventCache()
            val parent = parentIn(cache)
            val friend = cache.getOrCreateUser("ab".repeat(32))
            val built =
                everyKind(cache, parent) {
                    copy(mentions = listOf(friend, friend, parent.author!!), extraTags = listOf(arrayOf("t", "x", "y"), arrayOf("t", "x"), arrayOf("-")), createdAt = 1234)
                }
            assertEquals(listOf(1, 1111, 1068, 6969, 11), built.map { it.kind })
            built.forEach { template ->
                val tags = template.tags.map { it.toList() }
                assertEquals(1, tags.count { it[0] == "p" && it[1] == friend.pubkeyHex }, "kind ${template.kind}: $tags")
                assertEquals(1, tags.count { it[0] == "p" && it[1] == parent.author!!.pubkeyHex }, "kind ${template.kind}: $tags")
                assertEquals(listOf(listOf("t", "x", "y")), tags.filter { it[0] == "t" })
                assertEquals(1, tags.count { it == listOf("-") })
                assertEquals(1234, template.createdAt)
            }
        }

    @Test
    fun aMentionAddsToTheThreadsMembers() =
        runBlocking<Unit> {
            val cache = EventCache()
            val parent = parentIn(cache)
            val friend = cache.getOrCreateUser("ab".repeat(32))
            val options = ReplyActions.replyOptions(parent, "hi", cache).copy(mentions = listOf(friend))
            val people = assertNotNull(NotePostBuilder(cache).build(options)).tags.filter { it[0] == "p" }.map { it[1] }
            assertEquals(setOf(parent.author!!.pubkeyHex, friend.pubkeyHex), people.toSet())
        }

    @Test
    fun theReplyFormCanBeChosen() =
        runBlocking<Unit> {
            val cache = EventCache()
            val author = NostrSignerInternal(KeyPair())
            val amethystThread = author.sign(TextNoteEvent.build("a new thread") { client(AMETHYST_CLIENT_TAG_NAME) })
            cache.justConsume(amethystThread, null, true)
            val thread = assertNotNull(cache.getNoteIfExists(amethystThread.id))

            suspend fun kindOf(
                parent: Note,
                form: ReplyForm,
            ) = NotePostBuilder(cache).build(NotePostOptions("hi", replyingTo = parent, replyForm = form))?.kind

            assertEquals(CommentEvent.KIND, kindOf(thread, ReplyForm.AUTO))
            assertEquals(TextNoteEvent.KIND, kindOf(thread, ReplyForm.REPLY))
            assertEquals(CommentEvent.KIND, kindOf(parentIn(cache), ReplyForm.COMMENT))

            val comment = author.sign(CommentEvent.replyBuilder("c", assertNotNull(thread.toEventHint<Event>())))
            cache.justConsume(comment, null, true)
            assertFailsWith<IllegalArgumentException> { kindOf(assertNotNull(cache.getNoteIfExists(comment.id)), ReplyForm.REPLY) }
        }

    @Test
    fun aGroupTopicNamesTheGroupsRecentEvents() =
        runBlocking<Unit> {
            val template = assertNotNull(NotePostBuilder(EventCache()).build(NotePostOptions("body", subject = "T", groupThreadId = "room", groupPrevious = listOf("aaaaaaaa", "bbbbbbbb"))))
            assertEquals(listOf("previous", "aaaaaaaa", "bbbbbbbb"), template.tags.single { it[0] == "previous" }.toList())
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

    /** A private key pasted into any field, not only the text, reaches the signer that refuses it, and is not posted under another form. */
    @Test
    fun aPrivateKeyInAnyFieldIsRefused() =
        runBlocking<Unit> {
            val cache = EventCache()
            val nsec = KeyPair().privKey!!.toNsec()
            val signer = SecretKeyGuardSigner(NostrSignerInternal(KeyPair()))
            val options = NotePostOptions("hi", createdAt = 5)
            listOf(
                options.copy(message = "see https://example.com/$nsec"),
                options.copy(subject = "my key $nsec!"),
                options.copy(contentWarning = "has $nsec"),
                options.copy(poll = NotePoll.Choice(listOf(NotePollOption("a", "vote $nsec"), NotePollOption("b", "two")), null, emptyList())),
                options.copy(extraTags = listOf(arrayOf("alt", "x", nsec.uppercase()))),
            ).forEachIndexed { index, leaking ->
                val template = assertNotNull(NotePostBuilder(cache).build(leaking))
                val refusal = assertFailsWith<UserNoticeException>("case $index") { signer.sign(template) }
                assertEquals(NoteActionNotice.ContainsSecretKey, refusal.notice)
            }
            // A code that is no key may be a word about keys.
            signer.sign(assertNotNull(NotePostBuilder(cache).build(options.copy(subject = "nsec1 is secret"))))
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
