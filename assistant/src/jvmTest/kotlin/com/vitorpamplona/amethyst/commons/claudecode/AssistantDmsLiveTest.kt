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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndConfirm
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.server.NostrServer
import com.vitorpamplona.quartz.nip01Core.relay.server.inprocess.InProcessWebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip04Dm.messages.EncryptedDmEvent
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * [downloadDms] against an in-process relay that is the user's only relay (their local relay,
 * which counts as inbox, DM and home relay): the account's own subscriptions never run here, so
 * whatever it finds came from the download. No network.
 */
class AssistantDmsLiveTest {
    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://dms.test")!!
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val server = NostrServer(EventStore(null))

    private val sockets =
        object : WebsocketBuilder {
            override fun build(
                url: NormalizedRelayUrl,
                out: WebSocketListener,
            ): WebSocket = InProcessWebSocket(server, out)
        }

    private val client = NostrClient(sockets, scope)
    private val me = NostrSignerInternal(KeyPair())
    private val friend = NostrSignerInternal(KeyPair())
    private val stranger = NostrSignerInternal(KeyPair())
    private val account = testAccount(me, client, scope, localRelays = setOf(relay.url))

    @AfterTest
    fun tearDown() {
        client.close()
        scope.cancel()
    }

    /** A NIP-17 DM from [from] to the user, its wrap to the user on the relay; returns the message's id. */
    private suspend fun nip17(
        from: NostrSignerInternal,
        text: String,
        createdAt: Long = TimeUtils.now(),
    ): String {
        // A wrap is made when the message is sent: its own time is set back from then, not from now.
        val result =
            NIP17Factory().createMessageNIP17(ChatMessageEvent.build(text, listOf(PTag(me.pubKey)), createdAt), from) { wrap, _ ->
                EventTemplate(minOf(wrap.createdAt, createdAt - 60), wrap.kind, wrap.tags, wrap.content)
            }
        val mine = result.wraps.filter { it.recipientPubKey() == me.pubKey }
        assertTrue(mine.isNotEmpty())
        mine.forEach { assertTrue(client.publishAndConfirm(it, setOf(relay)), "publishing a wrap") }
        return result.msg.id
    }

    private suspend fun nip04(
        from: NostrSignerInternal,
        text: String,
    ): String {
        val event = from.sign(EncryptedDmEvent.build(PTag(me.pubKey), text, signer = from))
        assertTrue(client.publishAndConfirm(event, setOf(relay)), "publishing a NIP-04 DM")
        return event.id
    }

    @Test
    fun downloadsDmsTheAppHadNotLoaded() =
        runBlocking {
            val wrapped = nip17(friend, "hello over nip-17")
            val old = nip04(friend, "hello over nip-04")
            assertTrue(account.chatroomList.rooms.isEmpty(), "nothing loaded before the download")

            val found = account.downloadDms(TimeUtils.now() - 3_600, peer = null)

            assertEquals(setOf(wrapped, old), found.map { it.idHex }.toSet())
            assertEquals("hello over nip-17", found.first { it.idHex == wrapped }.event?.content)
        }

    @Test
    fun onlyThePeersConversationWhenAsked() =
        runBlocking {
            val fromFriend = nip17(friend, "from a friend")
            nip17(stranger, "from a stranger")
            nip04(stranger, "old, from a stranger")

            val found = account.downloadDms(TimeUtils.now() - 3_600, peer = friend.pubKey)

            assertEquals(listOf(fromFriend), found.map { it.idHex })
        }

    @Test
    fun untilPagesBackToOlderMessages() =
        runBlocking {
            val tenDaysAgo = TimeUtils.now() - 10 * 86_400
            val old = nip17(friend, "from last week", createdAt = tenDaysAgo)
            val recent = nip17(friend, "from today")

            val page = account.downloadDms(tenDaysAgo - 86_400, peer = null, until = tenDaysAgo + 86_400)
            val today = account.downloadDms(TimeUtils.now() - 3_600, peer = null)

            assertEquals(listOf(old), page.map { it.idHex })
            assertEquals(listOf(recent), today.map { it.idHex })
        }

    @Test
    fun searchFindsEveryWordInAnyCase() =
        runBlocking {
            val trip = nip17(friend, "The TRIP to Lisbon is on Friday")
            nip17(friend, "lunch on Friday?")
            val old = nip04(stranger, "my trip pictures from lisbon")

            val (found, searched) = account.searchDms(searchWordsOf("lisbon  trip"), peer = null, since = TimeUtils.now() - 3_600, limit = 10)

            assertEquals(setOf(trip, old), found.map { it.idHex }.toSet())
            assertEquals(3, searched)
            assertTrue(account.searchDms(searchWordsOf("lisbon"), peer = friend.pubKey, since = TimeUtils.now() - 3_600, limit = 10).first.all { it.idHex == trip })
        }

    @Test
    fun aReadRightAfterAnotherReusesItsDownload() =
        runBlocking {
            val first = nip17(friend, "before")
            val downloads = DmDownloads()
            assertEquals(listOf(first), downloads.of(account, TimeUtils.now() - 3_600, peer = null).map { it.idHex })

            val second = nip17(stranger, "after")
            // The narrower read reuses the download: the relays are not asked again.
            assertEquals(listOf(first), downloads.of(account, TimeUtils.now() - 1_800, peer = friend.pubKey).map { it.idHex })
            assertEquals(listOf(first), downloads.of(account, TimeUtils.now() - 3_600, peer = null).map { it.idHex })
            // Once it is too old, the relays are asked again.
            assertEquals(setOf(first, second), DmDownloads(reuseSeconds = 0).of(account, TimeUtils.now() - 3_600, peer = null).map { it.idHex }.toSet())
        }
}
