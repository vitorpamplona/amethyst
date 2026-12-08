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
package com.vitorpamplona.amethyst.commons.relayClient.dvms

import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.relays.MutableTime
import com.vitorpamplona.amethyst.commons.relays.SincePerRelayMap
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayType
import com.vitorpamplona.quartz.nip90Dvms.contentDiscoveryRequest.DvmContentDiscoveryRequestEvent
import com.vitorpamplona.quartz.nip90Dvms.contentDiscoveryResponse.DvmContentDiscoveryResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.status.DvmStatusEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The DVM screen's own reply subscription: a filter or two on the relays the request went to, not a
 * place in the shared reply watcher's REQ, which strict relays refuse when many notes are on screen.
 */
class FilterDvmRepliesTest {
    private fun signer(n: Int) = NostrSignerInternal(KeyPair(n.toString(16).padStart(64, '0').hexToByteArray()))

    private fun relay(host: String) = RelayUrlNormalizer.normalizeOrNull("wss://$host/")!!

    private val me = signer(7)
    private val dvm = signer(8)

    private val dvmRelay = relay("relay.dvm-example.com")
    private val myInbox = relay("inbox.me-example.com")
    private val shared = relay("shared.example.com")

    private fun user(pubKey: String) = User(pubKey) { addr -> Note(addr.toValue()) }

    /** A request as `Account.requestDVMContentDiscovery` signs it: its `relays` tag is our inbox. */
    private suspend fun requestNote(
        relaysTag: Set<NormalizedRelayUrl>,
        author: User = user(me.pubKey),
    ): Note {
        val event = me.sign<DvmContentDiscoveryRequestEvent>(DvmContentDiscoveryRequestEvent.build(dvm.pubKey, me.pubKey, relaysTag))
        return Note(event.id).apply { loadEvent(event, author, emptyList()) }
    }

    @Test
    fun asksOnlyForTheDvmsRepliesToThisRequestInOneFilterPerRelay() =
        runTest {
            val request = requestNote(setOf(myInbox))

            val filters = filterDvmReplies(request, dvm.pubKey, setOf(dvmRelay), since = null)

            assertEquals(setOf(dvmRelay, myInbox), filters.map { it.relay }.toSet())
            assertEquals(filters.size, filters.map { it.relay }.toSet().size, "one filter per relay")
            filters.forEach {
                assertEquals(listOf(DvmContentDiscoveryResponseEvent.KIND, DvmStatusEvent.KIND), it.filter.kinds)
                assertEquals(mapOf("e" to listOf(request.idHex)), it.filter.tags)
                assertEquals(listOf(dvm.pubKey), it.filter.authors)
                assertEquals(10, it.filter.limit)
            }
        }

    @Test
    fun asksTheSentToRelaysAndTheRequestsRelaysTagEachOnce() =
        runTest {
            val request = requestNote(setOf(myInbox, shared))

            val filters = filterDvmReplies(request, dvm.pubKey, setOf(dvmRelay, shared), since = null)

            assertEquals(listOf(dvmRelay, myInbox, shared).sortedBy { it.url }, filters.map { it.relay }.sortedBy { it.url })
        }

    @Test
    fun aJustSignedRequestIsHeardOnTheDvmsRelayBeforeItsOkArrives() =
        runTest {
            // Our inbox is known and does not hold the DVM's relay; no OK has arrived, so the note
            // has not been seen on any relay. The shared watcher's relays for it miss the DVM's.
            val author = user(me.pubKey)
            val inboxList = AdvertisedRelayListEvent.create(listOf(AdvertisedRelayInfo(myInbox, AdvertisedRelayType.READ)), me)
            author.nip65RelayListNote.loadEvent(inboxList, author, emptyList())
            val request = requestNote(setOf(myInbox), author)
            assertTrue(request.relays.isEmpty())
            assertFalse(dvmRelay in request.relayUrlsForReactions())

            val filters = filterDvmReplies(request, dvm.pubKey, setOf(dvmRelay), since = null)

            assertEquals(1, filters.count { it.relay == dvmRelay })
        }

    @Test
    fun sinceChangesNothing() =
        runTest {
            val request = requestNote(setOf(myInbox))
            val since: SincePerRelayMap = mutableMapOf(dvmRelay to MutableTime(1_000), myInbox to MutableTime(2_000))

            val withoutSince = filterDvmReplies(request, dvm.pubKey, setOf(dvmRelay), since = null)
            val withSince = filterDvmReplies(request, dvm.pubKey, setOf(dvmRelay), since)

            assertEquals(withoutSince.map { it.relay to it.filter.toJson() }, withSince.map { it.relay to it.filter.toJson() })
            withSince.forEach { assertEquals(null, it.filter.since) }
        }

    @Test
    fun noRelayAsksNothing() =
        runTest {
            val request = requestNote(emptySet())

            assertTrue(filterDvmReplies(request, dvm.pubKey, emptySet(), since = null).isEmpty())
        }

    @Test
    fun aRequestWhoseEventIsNotLoadedIsStillHeardWhereItWasSent() {
        val request = Note("c".repeat(64))

        val filters = filterDvmReplies(request, dvm.pubKey, setOf(dvmRelay), since = null)

        assertEquals(listOf(dvmRelay), filters.map { it.relay })
        assertEquals(mapOf("e" to listOf(request.idHex)), filters.single().filter.tags)
    }
}
