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
package com.vitorpamplona.amethyst.service.notifications

import android.os.Looper
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzRelayDialect
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.notifications.dal.NotificationFeedFilter
import com.vitorpamplona.quartz.buzz.stream.StreamMessageV2Event
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip22Comments.notify
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.nip29RelayGroups.tags.GroupIdTag
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID

/**
 * The cache-observer predicate of [NotificationDispatcher]: a private group rumor that looks like a
 * public NIP-22 reply must not reach the public reply notification (plaintext past the privacy lock
 * and a Reply action that broadcasts publicly), while public replies and NIP-17 DMs still notify.
 */
class NotificationDispatcherPredicateTest {
    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://relay.example/")!!
    private val me = NostrSignerInternal(KeyPair())
    private val other = NostrSignerInternal(KeyPair())
    private val since = TimeUtils.now() - 60

    @Before
    fun setup() {
        // LocalCache.consume refuses the main thread; plain JVM tests have no Looper (null == null reads
        // as "main"). Distinct mocks make it a worker thread. See BuzzDmNotificationResolutionTest.
        mockkStatic(Looper::class)
        every { Looper.myLooper() } returns mockk<Looper>()
        every { Looper.getMainLooper() } returns mockk<Looper>()
        BuzzRelayDialect.clearForTesting()
    }

    @After
    fun tearDown() {
        unmockkStatic(Looper::class)
        BuzzRelayDialect.clearForTesting()
    }

    /** The same event without its signature: how a decrypted rumor sits in the cache. */
    private fun CommentEvent.asRumor() = CommentEvent(id, pubKey, createdAt, tags, content, "")

    private fun ChatEvent.asRumor() = ChatEvent(id, pubKey, createdAt, tags, content, "")

    private fun ChatMessageEvent.asRumor() = ChatMessageEvent(id, pubKey, createdAt, tags, content, "")

    private fun accepts(event: Event) = NotificationDispatcher.isNotificationCandidate(event, setOf(me.pubKey), since)

    @Test
    fun `a signed public kind-1111 reply to my note still notifies`() =
        runBlocking {
            val myNote = me.sign(TextNoteEvent.build("my public note"))
            LocalCache.justConsume(myNote, relay, false)

            val reply = other.sign(CommentEvent.replyBuilder("a public reply", EventHintBundle(myNote)))
            LocalCache.justConsume(reply, relay, false)

            assertTrue("a signed reply that p-tags me notifies", accepts(reply))
        }

    @Test
    fun `an unsigned kind-1111 group thread message that p-tags me does not reach the public path`() =
        runBlocking {
            // A Marmot group's kind-9 message by me, then a member's kind-1111 thread reply to it that
            // p-tags me, as MDK sends a thread message mentioning a member. Both are unsigned rumors.
            val myGroupMessage = me.sign(ChatEvent.build("my group message")).asRumor()
            LocalCache.justConsume(myGroupMessage, null, true)

            val threadReply =
                other
                    .sign(
                        CommentEvent.replyBuilder("a private thread reply", EventHintBundle(myGroupMessage)) {
                            notify(PTag(me.pubKey))
                        },
                    ).asRumor()
            LocalCache.justConsume(threadReply, null, true)

            assertTrue("the rumor is in the cache, so the observer would see it", LocalCache.getNoteIfExists(threadReply.id)?.event != null)
            assertFalse("an unsigned rumor never goes to the public reply notification", accepts(threadReply))
        }

    @Test
    fun `a rumor cannot pass by borrowing a public event's signature`() =
        runBlocking {
            val myNote = me.sign(TextNoteEvent.build("my public note 2"))
            LocalCache.justConsume(myNote, relay, false)

            val public = other.sign(CommentEvent.replyBuilder("public", EventHintBundle(myNote)))
            // Same id and signature, different content: only the id check catches it.
            val forged = CommentEvent(public.id, public.pubKey, public.createdAt, public.tags, "private text", public.sig)
            LocalCache.justConsume(forged, null, true)

            assertFalse("the id no longer hashes the content", accepts(forged))
        }

    @Test
    fun `an unsigned NIP-17 DM rumor addressed to me still notifies`() =
        runBlocking {
            val dm = other.sign(ChatMessageEvent.build("hi", listOf(PTag(me.pubKey)))).asRumor()
            LocalCache.justConsume(dm, null, true)

            assertTrue("DM rumors are routed to the private DM renderer on purpose", accepts(dm))
        }

    // ---- NIP-29 relay-group messages (kind 9 / 40002) ----

    private val group = "group-" + UUID.randomUUID()

    /** The group's messages, held here because the cache keeps notes weakly. */
    private val held = mutableListOf<Note?>()

    /** Signs a kind 9 by [by] in [group] and consumes it as the group's host relay delivers it. */
    private suspend fun groupMessage(
        by: NostrSignerInternal,
        text: String,
        vararg extraTags: Array<String>,
    ): ChatEvent {
        val event =
            by.sign(
                ChatEvent.build("$text ${UUID.randomUUID()}") {
                    add(GroupIdTag.assemble(group))
                    extraTags.forEach { add(it) }
                },
            )
        LocalCache.justConsume(event, relay, false)
        held.add(LocalCache.getNoteIfExists(event.id))
        return event
    }

    private fun pTagMe() = arrayOf("p", me.pubKey)

    @Test
    fun `a group message that mentions me notifies`() =
        runBlocking {
            assertTrue(accepts(groupMessage(other, "hey nostr:${me.pubKey.hexToByteArray().toNpub()}", pTagMe())))
        }

    @Test
    fun `a group reply to my message notifies`() =
        runBlocking {
            val mine = groupMessage(me, "my group message")

            assertTrue(accepts(groupMessage(other, "a reply", arrayOf("q", mine.id), pTagMe())))
        }

    @Test
    fun `group chatter that is not for me stays silent`() =
        runBlocking {
            val theirs = groupMessage(other, "gm")
            val replyToThem = groupMessage(other, "gm to you", arrayOf("q", theirs.id), arrayOf("p", other.pubKey))

            assertFalse("a plain message", accepts(theirs))
            assertFalse("a reply to somebody else", accepts(replyToThem))
        }

    @Test
    fun `my own group message that cites me stays silent`() =
        runBlocking {
            assertFalse(accepts(groupMessage(me, "I am nostr:${me.pubKey.hexToByteArray().toNpub()}", pTagMe())))
        }

    @Test
    fun `a Buzz mention without a citation and a Buzz thread reply without a p tag notify`() =
        runBlocking {
            BuzzRelayDialect.mark(relay)
            val mine = groupMessage(me, "my channel message")

            assertTrue("mention", accepts(groupMessage(other, "@me look", pTagMe())))
            assertTrue("thread reply", accepts(groupMessage(other, "on it", arrayOf("e", mine.id, "", "reply"))))
        }

    @Test
    fun `a Buzz message for agents only stays silent even when it mentions me`() =
        runBlocking {
            BuzzRelayDialect.mark(relay)

            assertFalse(accepts(groupMessage(other, "@me run it", pTagMe(), arrayOf("audience", "agents"))))
        }

    @Test
    fun `a stream message that mentions me notifies`() =
        runBlocking {
            BuzzRelayDialect.mark(relay)
            val message = other.sign(StreamMessageV2Event.build(group, "@me ${UUID.randomUUID()}", mentions = listOf(me.pubKey)))
            LocalCache.checkDeletionAndConsume(message, relay, false)
            held.add(LocalCache.getNoteIfExists(message.id))

            assertTrue(accepts(message))
        }

    @Test
    fun `an unsigned kind-9 that names a relay group and mentions me stays silent`() =
        runBlocking {
            // The channel exists, so only the signature tells this private rumor from the group's messages.
            groupMessage(other, "hello")
            val rumor =
                other
                    .sign(
                        ChatEvent.build("private nostr:${me.pubKey.hexToByteArray().toNpub()} ${UUID.randomUUID()}") {
                            add(GroupIdTag.assemble(group))
                            add(pTagMe())
                        },
                    ).asRumor()
            LocalCache.justConsume(rumor, null, true)
            val note = LocalCache.getNoteIfExists(rumor.id)!!

            assertTrue("the group's rules alone would take it", NotificationFeedFilter.isRelayGroupMessageForMe(note, me.pubKey))
            assertFalse(accepts(rumor))
        }

    @Test
    fun `a signed kind-9 outside any relay group stays silent`() =
        runBlocking {
            val chat = other.sign(ChatEvent.build("hi nostr:${me.pubKey.hexToByteArray().toNpub()} ${UUID.randomUUID()}") { add(pTagMe()) })
            LocalCache.justConsume(chat, relay, false)
            held.add(LocalCache.getNoteIfExists(chat.id))

            assertFalse(accepts(chat))
        }

    @Test
    fun `a group mention from before the dispatcher started stays silent`() =
        runBlocking {
            val mention = groupMessage(other, "hey nostr:${me.pubKey.hexToByteArray().toNpub()}", pTagMe())

            assertFalse(NotificationDispatcher.isNotificationCandidate(mention, setOf(me.pubKey), mention.createdAt + 1))
        }

    @Test
    fun `a Buzz DM without a p tag is for the participant only`() =
        runBlocking {
            val stranger = NostrSignerInternal(KeyPair())
            val dm = groupMessage(other, "psst")
            LocalCache.getRelayGroupChannelIfExists(GroupId(group, relay))!!.event =
                other.sign(
                    GroupMetadataEvent.build(group, name = "DM") {
                        add(arrayOf("t", "dm"))
                        add(pTagMe())
                        add(arrayOf("p", other.pubKey))
                    },
                )
            val note = LocalCache.getNoteIfExists(dm.id)!!

            assertTrue(accepts(dm))
            // The consumer asks the same question to choose the account, so the DM is not dropped there.
            assertTrue(NotificationDispatcher.isForUser(dm, note, me.pubKey))
            assertFalse(NotificationDispatcher.isForUser(dm, note, stranger.pubKey))
        }
}
