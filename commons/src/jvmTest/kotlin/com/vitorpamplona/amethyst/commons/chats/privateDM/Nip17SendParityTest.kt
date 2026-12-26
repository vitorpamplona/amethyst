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

import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17DmSender
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17SendPort
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.dmMessageTemplate
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.BroadcastRelayPlanner
import com.vitorpamplona.amethyst.commons.model.BroadcastRelaySource
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetScreenHarness
import com.vitorpamplona.amethyst.commons.muteSets.testAccount
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.lang.ref.Reference
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * `Account.sendNip17PrivateMessage` (the app) and the bare [Nip17DmSender] over a
 * [BroadcastRelayPlanner] on a one-shot [EventCache] (amy) send the same message: the same rumor,
 * one wrap per member, each to the same relays.
 */
class Nip17SendParityTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val me = KeyPair()
    private val friend = KeyPair()
    private val meHex = me.pubKey.toHexKey()
    private val friendHex = friend.pubKey.toHexKey()
    private val myDm = RelayUrlNormalizer.normalizeOrNull("wss://my-dm.example.com")!!
    private val friendDm = RelayUrlNormalizer.normalizeOrNull("wss://friend-dm.example.com")!!

    @AfterTest
    fun tearDown() = scope.cancel()

    /** Records where each event went. */
    private class Routes(
        private val inner: INostrClient,
    ) : INostrClient by inner {
        val sent = ConcurrentHashMap<HexKey, Set<NormalizedRelayUrl>>()

        override fun publish(
            event: Event,
            relayList: Set<NormalizedRelayUrl>,
        ) {
            sent[event.id] = relayList
            inner.publish(event, relayList)
        }
    }

    @Test
    fun theAppAndAmySendTheSameMessageToTheSameRelays() =
        runBlocking<Unit> {
            val lists =
                listOf(
                    DmRelayListEvent.create(listOf(myDm), NostrSignerInternal(me)),
                    DmRelayListEvent.create(listOf(friendDm), NostrSignerInternal(friend)),
                )
            val template = dmMessageTemplate(message = "same #path", room = listOf(PTag(friendHex)), subject = "parity")

            // The app: the account, on the app's LocalCache.
            lists.forEach { LocalCache.justConsume(it, null, true) }
            // The caches hold notes weakly. In the app the chat screen watches both members' DM relay
            // lists while a message is written; held here the same way, so a GC before the send
            // can't drop them and route the wraps to default relays.
            val appLists = pinnedDmLists(LocalCache)
            val client = Routes(MuteSetScreenHarness.RecordingClient(scope = scope))
            val account = testAccount(AccountSettings(me), NostrSignerInternal(me), client, scope)
            val app = assertNotNull(account.sendNip17PrivateMessage(template) {})
            val appRoutes: Map<HexKey?, Set<NormalizedRelayUrl>?> = app.wraps.associate { it.recipientPubKey() to client.sent[it.id] }

            // amy: the shared sender, routing on a one-shot cache with the same lists.
            val cache = EventCache()
            lists.forEach { cache.justConsume(it, null, true) }
            val amyLists = pinnedDmLists(cache)
            val planner = planner(cache)
            val amyRoutes = mutableMapOf<HexKey?, Set<NormalizedRelayUrl>?>()
            val port =
                object : Nip17SendPort {
                    override val signer = NostrSignerInternal(me)

                    override suspend fun deliver(result: NIP17Factory.Result) {
                        result.wraps.forEach { amyRoutes[it.recipientPubKey()] = planner.computeGiftWrapRelays(it).relays }
                    }
                }
            val amy = assertNotNull(Nip17DmSender(port).sendMessage(template))

            assertEquals(app.msg.id, amy.msg.id, "one rumor, one id")
            assertEquals<Map<HexKey?, Set<NormalizedRelayUrl>?>>(mapOf(meHex to setOf(myDm), friendHex to setOf(friendDm)), appRoutes)
            assertEquals<Map<HexKey?, Set<NormalizedRelayUrl>?>>(appRoutes, amyRoutes.toMap())
            assertEquals(GiftWrapEvent.KIND, app.wraps.first().kind)
            Reference.reachabilityFence(appLists)
            Reference.reachabilityFence(amyLists)
        }

    private fun pinnedDmLists(cache: EventCache) = listOf(meHex, friendHex).map { cache.getAddressableNoteIfExists(DmRelayListEvent.createAddress(it)) }

    private fun planner(cache: EventCache) =
        BroadcastRelayPlanner(
            cache,
            object : BroadcastRelaySource {
                override fun userProfile() = cache.getOrCreateUser(meHex)

                override fun notificationRelays() = emptySet<NormalizedRelayUrl>()

                override fun broadcastRelays() = emptySet<NormalizedRelayUrl>()

                override fun outboxRelays() = emptySet<NormalizedRelayUrl>()

                override fun personalOutboxRelays() = emptySet<NormalizedRelayUrl>()

                override fun everywhereRelays() = emptySet<NormalizedRelayUrl>()
            },
        )
}
