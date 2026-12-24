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
package com.vitorpamplona.amethyst.commons.chats.privateDM

import com.vitorpamplona.amethyst.commons.chats.privateDM.history.visibleDmRumors
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.DmFileUpload
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17DmSender
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17SendPort
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.dmFileTemplate
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.dmMessageTemplate
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.privateDeletionRecipients
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.model.nip17Dms.Nip17WrapRelaySource
import com.vitorpamplona.amethyst.commons.model.nip17Dms.Nip17WrapRelays
import com.vitorpamplona.crypto.aes.AESGCM
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip13Pow.pow
import com.vitorpamplona.quartz.nip14Subject.subject
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip17Dm.base.BaseDMGroupEvent
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayType
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The NIP-17 message the app's composer builds is the one amy builds ([dmMessageTemplate]), each
 * wrap goes where [Nip17WrapRelays] says, and an inbox lists what [visibleDmRumors] keeps.
 */
class DmMessageTemplateTest {
    private val me = KeyPair()
    private val friend = KeyPair()
    private val meHex = me.pubKey.toHexKey()
    private val friendHex = friend.pubKey.toHexKey()

    private fun relay(url: String) = RelayUrlNormalizer.normalizeOrNull(url)!!

    @Test
    fun theTemplateCarriesEveryComposerOption() {
        val emoji = EmojiUrlTag("party", "https://example.com/party.png")
        val image = IMetaTag("https://example.com/a.jpg", mapOf("m" to listOf("image/jpeg")))
        val template =
            dmMessageTemplate(
                message = "hi #nostr :party: https://example.com/a.jpg",
                room = listOf(PTag(friendHex)),
                emojis = listOf(emoji),
                attachments = listOf(image),
                subject = "plans",
                warning = "spoilers",
                expiresAt = 2_000_000_000L,
                geohash = "u4pruyd",
                zapRaiser = 21L,
            )
        val names = template.tags.map { it[0] }
        assertTrue(listOf(friendHex) == template.tags.filter { it[0] == "p" }.map { it[1] }, "the room is its p-tags, nothing more")
        assertEquals("plans", template.tags.subject())
        assertTrue("t" in names && "r" in names && "emoji" in names && "imeta" in names, "hashtags, links, emoji and imeta: $names")
        assertTrue("content-warning" in names && "expiration" in names && "g" in names && "zapraiser" in names, "composer options: $names")
    }

    @Test
    fun aBlankSubjectIsNoSubject() {
        val template = dmMessageTemplate(message = "hi", room = listOf(PTag(friendHex)), subject = "  ")
        assertNull(template.tags.subject())
    }

    @Test
    fun aReplyGoesToTheRoomOfTheMessageItAnswers() {
        val third = KeyPair().pubKey.toHexKey()
        val parent = RumorAssembler.assembleRumor<ChatMessageEvent>(friendHex, ChatMessageEvent.build("hello", listOf(PTag(meHex), PTag(third))))
        val template = dmMessageTemplate(message = "hey", room = emptyList(), reply = EventHintBundle<BaseDMGroupEvent>(parent))
        val pTags =
            template.tags
                .filter { it[0] == "p" }
                .map { it[1] }
                .toSet()
        assertEquals(setOf(meHex, third, friendHex), pTags)
        assertTrue(template.tags.any { it[0] == "e" && it[1] == parent.id })
    }

    @Test
    fun aFileCarriesItsAltWarningAndThumbhash() {
        val template =
            dmFileTemplate(
                room = listOf(PTag(friendHex), PTag(KeyPair().pubKey.toHexKey())),
                file = DmFileUpload(url = "https://example.com/blob", cipher = AESGCM(), mimeType = "image/png", thumbhash = "abc"),
                caption = "a cat",
                warning = "nsfw",
            )
        val names = template.tags.map { it[0] }
        assertEquals(2, names.count { it == "p" }, "every member of the room")
        assertTrue("alt" in names && "content-warning" in names && "thumbhash" in names, "$names")
    }

    @Test
    fun wrapRelaysFollowTheNamedPolicy() =
        runBlocking<Unit> {
            val cache = EventCache()
            val dmRelay = relay("wss://dm.example.com")
            val inboxRelay = relay("wss://inbox.example.com")
            val notification = setOf(relay("wss://mine.example.com"))
            val stranger = KeyPair().pubKey.toHexKey()
            val withInbox = KeyPair()
            val friendSigner = NostrSignerInternal(friend)

            fun resolve(who: HexKey) = Nip17WrapRelays.resolve(cache, who, meHex) { notification }

            assertEquals(Nip17WrapRelaySource.NONE, resolve(stranger).source)
            assertEquals(Nip17WrapRelaySource.NOTIFICATION, resolve(meHex).source)
            assertEquals(notification, resolve(meHex).relays)

            cache.justConsume(DmRelayListEvent.create(listOf(dmRelay), friendSigner), null, true)
            assertEquals(Nip17WrapRelaySource.KIND_10050, resolve(friendHex).source)
            assertEquals(setOf(dmRelay), resolve(friendHex).relays)

            val nip65 = AdvertisedRelayListEvent.create(listOf(AdvertisedRelayInfo(inboxRelay, AdvertisedRelayType.READ)), NostrSignerInternal(withInbox))
            cache.justConsume(nip65, null, true)
            val inbox = resolve(withInbox.pubKey.toHexKey())
            assertEquals(Nip17WrapRelaySource.NIP65_INBOX, inbox.source)
            assertEquals(setOf(inboxRelay), inbox.relays)
            assertTrue(Nip17WrapRelays.strict(inbox).relays.isEmpty(), "--strict keeps only a kind:10050")

            cache.relayHints.addKey(stranger, relay("wss://seen.example.com"))
            assertEquals(Nip17WrapRelaySource.HINTS, resolve(stranger).source)
        }

    @Test
    fun aLocalRelayOfSomeoneElseIsDialedOnlyWhenItIsOursToo() =
        runBlocking<Unit> {
            val cache = EventCache()
            val local = relay("ws://127.0.0.1:7798")
            val friendSigner = NostrSignerInternal(friend)
            cache.justConsume(DmRelayListEvent.create(listOf(local), friendSigner), null, true)

            val notOurs = Nip17WrapRelays.resolve(cache, friendHex, meHex) { setOf(relay("wss://mine.example.com")) }
            assertTrue(local !in notOurs.relays, "someone else's localhost relay is not dialed")

            val ours = Nip17WrapRelays.resolve(cache, friendHex, meHex, myRelays = { setOf(local) }) { emptySet() }
            assertEquals(Nip17WrapRelaySource.KIND_10050, ours.source)
            assertEquals(setOf(local), ours.relays, "a local relay we use ourselves is fair game")
        }

    @Test
    fun aLocalRelayInOurOwnDmInboxCountsAsOurs() =
        runBlocking<Unit> {
            val cache = EventCache()
            val local = relay("ws://127.0.0.1:7798")
            cache.justConsume(DmRelayListEvent.create(listOf(local), NostrSignerInternal(friend)), null, true)
            cache.justConsume(DmRelayListEvent.create(listOf(local), NostrSignerInternal(me)), null, true)

            val toFriend = Nip17WrapRelays.resolve(cache, friendHex, meHex) { setOf(relay("wss://mine.example.com")) }
            assertEquals(Nip17WrapRelaySource.KIND_10050, toFriend.source)
            assertEquals(setOf(local), toFriend.relays, "both of us read DMs on that local relay")

            val toMe = Nip17WrapRelays.resolve(cache, meHex, meHex) { setOf(relay("wss://mine.example.com")) }
            assertEquals(Nip17WrapRelaySource.KIND_10050, toMe.source)
            assertEquals(setOf(local), toMe.relays, "our own copy goes to our own local DM relay")
        }

    @Test
    fun theSenderMinesEachWrapWhenAsked() =
        runBlocking<Unit> {
            val signer = NostrSignerInternal(me)
            var delivered: NIP17Factory.Result? = null
            val port =
                object : Nip17SendPort {
                    override val signer = signer

                    override fun wrapPowDifficulty() = 6

                    override suspend fun deliver(result: NIP17Factory.Result) {
                        delivered = result
                    }
                }
            val template = dmMessageTemplate(message = "mined", room = listOf(PTag(friendHex)))
            val result = Nip17DmSender(port).sendMessage(template)!!
            assertEquals(RumorAssembler.assembleRumor(signer, template).id, result.msg.id, "the rumor is the template, unsigned")
            assertEquals(result, delivered)
            assertEquals(setOf(meHex, friendHex), result.wraps.map { it.recipientPubKey() }.toSet())
            assertTrue(result.wraps.all { it.pow() >= 6 }, "every wrap mined: ${result.wraps.map { it.pow() }}")
        }

    @Test
    fun nothingGoesOutWithNip17Off() =
        runBlocking<Unit> {
            val port =
                object : Nip17SendPort {
                    override val signer = NostrSignerInternal(me)

                    override fun nip17Enabled() = false

                    override suspend fun deliver(result: NIP17Factory.Result) = error("must not deliver")
                }
            assertNull(Nip17DmSender(port).sendMessage(dmMessageTemplate(message = "x", room = listOf(PTag(friendHex)))))
        }

    @Test
    fun aDeletedOrExpiredDmIsNotListed() =
        runBlocking<Unit> {
            val kept = RumorAssembler.assembleRumor<ChatMessageEvent>(meHex, ChatMessageEvent.build("kept", listOf(PTag(friendHex))))
            val deleted = RumorAssembler.assembleRumor<ChatMessageEvent>(meHex, ChatMessageEvent.build("deleted", listOf(PTag(friendHex))))
            val expired = RumorAssembler.assembleRumor<ChatMessageEvent>(meHex, dmMessageTemplate(message = "gone", room = listOf(PTag(friendHex)), expiresAt = TimeUtils.now() - 10))
            val theirs = RumorAssembler.assembleRumor<ChatMessageEvent>(friendHex, ChatMessageEvent.build("theirs", listOf(PTag(meHex))))
            val deletion = RumorAssembler.assembleRumor<DeletionRequestEvent>(meHex, DeletionRequestEvent.build(listOf(deleted)))
            // Someone else's deletion of our message is ignored, as the app's cache ignores it.
            val forged = RumorAssembler.assembleRumor<DeletionRequestEvent>(friendHex, DeletionRequestEvent.build(listOf(kept)))

            // Either arrival order: the deletion before or after what it deletes.
            listOf(listOf(kept, deleted, expired, theirs, deletion, forged), listOf(deletion, forged, theirs, expired, deleted, kept)).forEach { order ->
                assertEquals(setOf(kept.id, theirs.id), visibleDmRumors(order).map { it.id }.toSet())
            }
            assertEquals(listOf(friendHex), privateDeletionRecipients(deleted, meHex))
        }

    @Test
    fun aDeletionGoesToEveryoneTheTargetWasWrappedTo() {
        val third = KeyPair().pubKey.toHexKey()
        val target = RumorAssembler.assembleRumor<ChatMessageEvent>(meHex, ChatMessageEvent.build("x", listOf(PTag(friendHex), PTag(third))))
        assertEquals(setOf(friendHex, third), privateDeletionRecipients(target, meHex).toSet())
    }
}
