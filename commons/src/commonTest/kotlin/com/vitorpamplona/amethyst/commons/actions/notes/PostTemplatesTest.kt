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
package com.vitorpamplona.amethyst.commons.actions.notes

import com.vitorpamplona.amethyst.commons.drafts.actions.DraftTemplates
import com.vitorpamplona.amethyst.commons.scheduledposts.ScheduledPostTemplates
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip37Drafts.DraftWrapEvent
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.nipA4PublicMessages.tags.ReceiverTag
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PostTemplatesTest {
    private val friend = "2".repeat(64)
    private val stranger = "3".repeat(64)

    private fun EventTemplate<*>.values(name: String) = tags.filter { it.size > 1 && it[0] == name }.map { it[1] }

    @Test
    fun aCommentSubjectIsAHashtagAPlaceOrAWebAddress() {
        for ((input, kind) in listOf("#nostr" to "#", "geo:u4pruyd" to "geo", "https://example.com/page" to "web", "isbn:9780141030586" to "isbn")) {
            val subject = ExternalCommentTemplates.subject(input)!!
            val template = ExternalCommentTemplates.comment(subject, "hello #tag", listOf(PTag(friend)), PostExtras(contentWarning = "spoiler"))
            assertEquals(1111, template.kind)
            // Root and parent are the same thing: the subject itself.
            assertEquals(listOf(kind), template.values("K"), input)
            assertEquals(template.values("I"), template.values("i"))
            assertEquals(listOf(friend), template.values("p"))
            assertEquals(listOf("tag"), template.values("t"))
            assertEquals(listOf("spoiler"), template.values("content-warning"))
        }
        for (input in listOf("", "#", "nostr")) assertNull(ExternalCommentTemplates.subject(input), input)
    }

    @Test
    fun aPublicMessageNamesItsReceivers() {
        val template = PublicMessageTemplates.message(listOf(ReceiverTag(friend, null)), "hi", PostExtras(expiration = 99))
        assertEquals(24, template.kind)
        assertEquals(listOf(friend), template.values("p"))
        assertEquals(listOf("99"), template.values("expiration"))
    }

    @Test
    fun aPrivateNoteGoesOnlyToWhomTheUserPicked() {
        val template = EventTemplate<TextNoteEvent>(1, 1, arrayOf(arrayOf("p", friend), arrayOf("p", stranger), arrayOf("t", "x")), "hi")
        val only = PrivateNoteTemplates.onlyTo(template, setOf(friend))
        assertEquals(listOf(friend), only.values("p"))
        assertEquals(listOf("x"), only.values("t"))
    }

    @Test
    fun aScheduledPostIsDatedWhenItGoesOutAndKeepsItsRelays() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            val template = EventTemplate<TextNoteEvent>(1, 1, arrayOf(arrayOf("t", "x")), "later")
            val event = signer.sign(ScheduledPostTemplates.restamp(template, 5_000))
            assertEquals(5_000, event.createdAt)
            assertEquals("later", event.content)
            val relay = RelayUrlNormalizer.normalizeOrNull("wss://a.example.com")!!
            val row = ScheduledPostTemplates.post(event, listOf(relay), emptyList(), 5_000)
            assertEquals(signer.pubKey, row.accountPubkey)
            assertEquals(listOf(relay.url), row.relayUrls)
            assertEquals(5_000, row.publishAtSec)
            assertTrue(event.id in row.signedEventJson)
        }

    @Test
    fun aDraftKeepsItsMarkerAndTheSentPostNever() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            val template = EventTemplate<TextNoteEvent>(1, 1, arrayOf(arrayOf("p", friend)), "secret")
            val wrapped = DraftTemplates.wrap("tag", DraftTemplates.marked(template, DraftTemplates.PRIVATE_NOTE_TAG), signer)
            assertTrue(DraftTemplates.isPrivateNote(wrapped.rumor))
            assertTrue("secret" !in wrapped.wrap.content)
            val sent = DraftTemplates.withoutMarkers(wrapped.rumor.tags)
            assertEquals(1, sent.size)
            assertEquals("p", sent[0][0])
        }

    @Test
    fun aDeletedDraftIsNewerThanTheOneItEmpties() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            val future = 9_999_999_999
            val deleted = DraftTemplates.delete("tag", signer, after = future)
            assertEquals(deleted.emptied.createdAt, deleted.request.createdAt, "the request must cover the emptied version")
            assertEquals(future + 1, deleted.emptied.createdAt)
            assertEquals("tag", deleted.emptied.dTag())
            assertTrue(deleted.emptied.content.isEmpty())
            assertTrue(deleted.request.tags.any { it.size > 1 && it[0] == "a" && it[1] == "${DraftWrapEvent.KIND}:${signer.pubKey}:tag" })
        }

    private fun edited(
        old: Array<Array<String>>,
        before: Array<Array<String>>,
        after: Array<Array<String>>,
        content: String,
    ): List<List<String>> {
        val draft = RumorAssembler.assembleRumor(friend, EventTemplate<TextNoteEvent>(1, 1, old, "old"))
        return DraftTemplates.retagged(draft, before, after, content).map { it.toList() }
    }

    @Test
    fun anEditedDraftSwapsWhatItsTextBroughtAndKeepsTheRest() {
        val old = arrayOf(arrayOf("t", "old"), arrayOf("p", friend), arrayOf("content-warning", "x"), arrayOf("g", "u4"), arrayOf("imeta", "url https://a.example/1.jpg"))
        val tags = edited(old, arrayOf(arrayOf("t", "old"), arrayOf("p", friend)), arrayOf(arrayOf("t", "new"), arrayOf("content-warning", "y")), "#new")
        assertEquals(listOf(listOf("g", "u4"), listOf("t", "new"), listOf("content-warning", "y")), tags)
    }

    @Test
    fun anEditedReplyKeepsItsThreadAndPeople() {
        val thread = arrayOf(arrayOf("e", "4".repeat(64), "", "root"), arrayOf("p", friend))
        val tags = edited(thread, arrayOf(arrayOf("p", friend)), arrayOf(arrayOf("p", friend, "wss://r.example"), arrayOf("p", stranger)), "hi")
        assertEquals(thread.map { it.toList() } + listOf(listOf("p", stranger)), tags)
    }

    @Test
    fun anEditedPollIsReplacedWhole() {
        val old = arrayOf(arrayOf("option", "0", "Yes"), arrayOf("option", "1", "No"), arrayOf("relay", "wss://old.example"), arrayOf("polltype", "singlechoice"), arrayOf("endsAt", "5"), arrayOf("g", "u4"))
        val new = arrayOf(arrayOf("option", "0", "Red"), arrayOf("option", "1", "Blue"), arrayOf("relay", "wss://new.example"), arrayOf("polltype", "multiplechoice"))
        assertEquals(listOf(listOf("g", "u4")) + new.map { it.toList() }, edited(old, emptyArray(), new, "colour?"))
        // An edit that says nothing of the poll keeps it.
        assertEquals(old.map { it.toList() }, edited(old, emptyArray(), emptyArray(), "still?"))
    }

    @Test
    fun anEditedDraftIsNewerThanTheVersionItReplaces() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            val future = 9_999_999_999
            val template = EventTemplate<TextNoteEvent>(1, 1, emptyArray(), "x")
            assertEquals(future + 1, DraftTemplates.wrap("tag", template, signer, after = future).wrap.createdAt)
        }
}
