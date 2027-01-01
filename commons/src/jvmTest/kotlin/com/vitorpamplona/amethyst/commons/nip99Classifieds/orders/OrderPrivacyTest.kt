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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.orders

import com.vitorpamplona.amethyst.commons.chats.privateDM.history.visibleDmRumors
import com.vitorpamplona.amethyst.commons.home.dal.HomeConversationsFeedFilter
import com.vitorpamplona.amethyst.commons.home.dal.HomeNewThreadFeedFilter
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.CachePruner
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip17Dms.PrivateWraps
import com.vitorpamplona.amethyst.commons.model.privateChats.ChatPreview
import com.vitorpamplona.amethyst.commons.model.privateChats.chatPreviewOf
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.TopFilter
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetScreenHarness
import com.vitorpamplona.amethyst.commons.muteSets.testAccount
import com.vitorpamplona.amethyst.commons.notifications.PrivateRumorGate
import com.vitorpamplona.amethyst.commons.notifications.dal.NotificationFeedFilter
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKey
import com.vitorpamplona.quartz.nip18Reposts.GenericRepostEvent
import com.vitorpamplona.quartz.nip40Expiration.isExpirationBefore
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.nip59Giftwrap.seals.SealEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderItemTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentMedium
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentOptionTag
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** An order holds a home address and spendable proofs: it goes out wrapped, shows in its DM room, and nowhere else. */
class OrderPrivacyTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val client = MuteSetScreenHarness.RecordingClient(scope = scope)
    private val keys = KeyPair()
    private val account: Account = testAccount(AccountSettings(keys), NostrSignerInternal(keys), client, scope)
    private val me = keys.pubKey.toHexKey()
    private val other = NostrSignerInternal(KeyPair())
    private val now = TimeUtils.now()

    @AfterTest
    fun tearDown() = scope.cancel()

    private fun draft(merchant: String) = OrderDraft(merchant, listOf(OrderItemTag(Address(ClassifiedsEvent.KIND, merchant, "mug"), 1)), 21_000)

    /** [rumor] wrapped to me by its author, consumed as from a relay. */
    private suspend fun receive(rumor: OrderMessageEvent): Note {
        val wrap = PrivateWraps.sealAndWrap(rumor, rumor.groupMembers(), other).wraps.first { it.recipientPubKey() == me }
        LocalCache.justConsume(wrap, null, true)
        account.newNotesPreProcessor.consume(LocalCache.getOrCreateNote(wrap.id))
        return LocalCache.getOrCreateNote(rumor.id)
    }

    /** Everything a stranger's order to me goes through. */
    private suspend fun orderFromStranger(): Note = receive(RumorAssembler.assembleRumor(other.pubKey, OrderTemplates.order(draft(me), now)))

    private fun room() = account.chatroomList.getOrCreatePrivateChatroom(ChatroomKey(persistentSetOf(other.pubKey)))

    @Test
    fun placingAnOrderPublishesOnlyGiftWraps() =
        runBlocking<Unit> {
            val sent = account.orderActions.place(draft(other.pubKey))
            assertTrue(client.published.isNotEmpty() || sent.wraps.size == 2)
            assertTrue(client.published.all { it is GiftWrapEvent }, "published ${client.published.map { it.kind }}")
            assertEquals(setOf(me, other.pubKey), sent.wraps.mapNotNull { it.recipientPubKey() }.toSet())
            assertEquals(OrderStep.SEND_AGAIN, assertNotNull(account.orderBook[sent.key]).nextStep(), "no relay answers here")
            assertEquals(listOf(sent.message.id), room().messages.map { it.idHex })
            assertTrue(account.chatroomList.hasSentMessagesTo(ChatroomKey(persistentSetOf(other.pubKey))), "ordering makes them a known contact")
        }

    @Test
    fun aReceivedOrderIsInTheBookAndItsRoom() =
        runBlocking<Unit> {
            val note = orderFromStranger()
            val key = assertNotNull(assertIs<OrderMessageEvent>(note.event).orderKey())
            assertEquals(OrderKey(other.pubKey, me, key.orderId), key)
            assertNotNull(account.orderBook[key]?.creation)
            assertEquals(listOf(note), room().messages.toList())
            assertFalse(account.chatroomList.hasSentMessagesTo(ChatroomKey(persistentSetOf(other.pubKey))), "a stranger's order is a message request")
            assertIs<OrderMessageSummary.NewOrder>(assertIs<ChatPreview.Order>(chatPreviewOf(note.event, null, me, true)).summary)
        }

    @Test
    fun anOrderSealedByAnotherKeyIsDropped() =
        runBlocking<Unit> {
            repeat(20) { round ->
                // Written as by a third person, sealed by the stranger: opening it would make it the stranger's.
                val template = OrderTemplates.order(draft(me), now)
                val rumor = RumorAssembler.assembleRumor(NostrSignerInternal(KeyPair()).pubKey, template)
                val seal = SealEvent.create(rumor, me, other)
                val wrap = GiftWrapEvent.create(seal, me)
                // Held here: the cache lets go of a note nobody holds.
                val sealNote = LocalCache.getOrCreateNote(seal.id)
                LocalCache.justConsume(wrap, null, true)
                account.newNotesPreProcessor.consume(LocalCache.getOrCreateNote(wrap.id))
                assertEquals(seal.id, wrap.innerEventId, "it was opened")
                // The copy left behind has nothing to decrypt, so opening it again costs the signer nothing.
                // The account's own reader may be the one that opens it: this one then returns before it is done.
                assertNotNull(
                    withTimeoutOrNull(5_000) { while (sealNote.event?.content != "") delay(5) },
                    "round $round: the seal still holds its content",
                )
                assertNull(LocalCache.getNoteIfExists(RumorAssembler.assembleRumor(other.pubKey, template).id)?.event)
                assertNull(wrap.unwrapAndUnsealOrNull(account.signer))
                assertEquals(emptyMap(), account.orderBook.orders.value)
                assertTrue(room().messages.isEmpty())
            }
        }

    @Test
    fun anOrderWithoutASealIsDropped() =
        runBlocking<Unit> {
            val rumor = RumorAssembler.assembleRumor(other.pubKey, OrderTemplates.order(draft(me), now))
            val wrap = GiftWrapEvent.create(rumor, me)
            LocalCache.justConsume(wrap, null, true)
            account.newNotesPreProcessor.consume(LocalCache.getOrCreateNote(wrap.id))
            assertEquals(emptyMap(), account.orderBook.orders.value)
            assertTrue(room().messages.isEmpty())
        }

    @Test
    fun noRelayIsEverPickedForAnOrderMessage() =
        runBlocking<Unit> {
            val rumor = assertNotNull(orderFromStranger().event)
            assertEquals(emptySet(), account.broadcaster.planner.computeRelayListToBroadcast(rumor))
            assertTrue(PrivateRumorGate.isPrivatelyRoutedRumorKind(rumor))
            assertFalse(PrivateRumorGate.isSigned(rumor))
        }

    @Test
    fun aSignedKind16StaysARepost() =
        runBlocking<Unit> {
            val template = OrderTemplates.order(draft(me), now)
            val signed = other.sign<GenericRepostEvent>(template.createdAt, template.kind, template.tags, template.content)
            assertIs<GenericRepostEvent>(signed)
            assertFalse(PrivateRumorGate.isPrivatelyRoutedRumorKind(signed))
        }

    @Test
    fun orderMessagesStayOutOfTheFeeds() =
        runBlocking<Unit> {
            val order = orderFromStranger()
            val receipt = receive(RumorAssembler.assembleRumor(other.pubKey, OrderTemplates.receipt(assertNotNull((order.event as OrderMessageEvent).orderKey()), 21_000, listOf(OrderTestKit.proof()), "", now)))
            val notes = setOf(order, receipt)
            assertEquals(emptySet(), HomeNewThreadFeedFilter(account).applyFilter(notes))
            assertEquals(emptySet(), HomeConversationsFeedFilter(account).applyFilter(notes))
            assertTrue(notes.none { HomeNewThreadFeedFilter(account).universe.matches(it) })
        }

    @Test
    fun anOrderNotifiesLikeAMessage() =
        runBlocking<Unit> {
            val note = orderFromStranger()
            val filter = NotificationFeedFilter(account, TopFilter.Global)
            assertTrue(NotificationFeedFilter.isNotificationKind(assertNotNull(note.event)))
            assertTrue(filter.acceptableEvent(note, filter.buildFilterParams(account)))
        }

    @Test
    fun theBookOutlivesThePrunedChat() =
        runBlocking<Unit> {
            val order = orderFromStranger().event as OrderMessageEvent
            val key = assertNotNull(order.orderKey())
            val request =
                account.orderActions.requestPayment(key, 21_000, listOf(PaymentOptionTag(PaymentMedium.BITCOIN, "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4")), expiresAt = now - 100)
            assertTrue(request.wraps.none { it.isExpirationBefore(Long.MAX_VALUE) }, "a relay must not drop the record of it")
            assertEquals(listOf<Event>(request.message), visibleDmRumors(listOf(request.message)))
            CachePruner(LocalCache).pruneExpiredEvents()
            assertNotNull(LocalCache.getNoteIfExists(request.message.id)?.event, "the offer expired, the message did not")
            room().messages.toList().forEach { room().removeMessageSync(it) }
            assertEquals(1, account.orderBook[key]?.requests?.size)
            assertEquals(OrderStep.RENEW_REQUEST, account.orderBook[key]?.nextStep(), "expired: shown, not payable")
        }
}
