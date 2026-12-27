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
package com.vitorpamplona.amethyst.commons.relayClient.oneshot

import com.vitorpamplona.amethyst.commons.model.BroadcastRelayPlanner
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DeliveryRelaysTest {
    private val author = NostrSignerInternal(KeyPair())
    private val alice = NostrSignerInternal(KeyPair())
    private val bob = NostrSignerInternal(KeyPair())

    private suspend fun listOf(
        who: NostrSignerInternal,
        vararg relays: Pair<NormalizedRelayUrl, String?>,
    ) = who.sign<AdvertisedRelayListEvent>(1000, AdvertisedRelayListEvent.KIND, relays.map { (url, marker) -> listOfNotNull("r", url.url, marker).toTypedArray() }.toTypedArray(), "")

    private suspend fun note(vararg tags: Array<String>) = author.sign<Event>(2000, 1, arrayOf(*tags), "hi")

    @Test
    fun theAuthorsOutboxAndEveryTaggedPersonsInbox() =
        runTest {
            val access = FakeRelayAccess()
            access.storeAll(
                listOf(author, relay("author-out") to "write", relay("author-in") to "read"),
                listOf(alice, relay("alice-out") to "write", relay("alice-in") to "read"),
                listOf(bob, relay("bob-both") to null),
            )
            val event = note(arrayOf("p", alice.pubKey), arrayOf("P", bob.pubKey), arrayOf("p", "not a key"))
            assertEquals(setOf(relay("author-out"), relay("alice-in"), relay("bob-both")), access.deliveryRelaysOf(event))
            assertTrue(access.requests.isEmpty(), "everyone's list was in the store")
        }

    @Test
    fun aMissingListIsLookedUpAtTheHintToo() =
        runTest {
            val access = FakeRelayAccess()
            access.storeAll(listOf(author, relay("author-out") to null))
            access.publish(relay("hint"), listOf(alice, relay("alice-in") to null))
            val event = note(arrayOf("p", alice.pubKey, relay("hint").url), arrayOf("p", bob.pubKey))
            assertEquals(setOf(relay("author-out"), relay("alice-in")), access.deliveryRelaysOf(event))
            assertEquals(setOf(relay("bootstrap"), relay("hint")), access.requests.single().keys)
        }

    @Test
    fun aHugeListAddsOnlyItsFirstRelays() =
        runTest {
            val access = FakeRelayAccess()
            access.storeAll(listOf(author, relay("author-out") to null), listOf(alice, *(1..40).map { relay("a$it") to null }.toTypedArray()))
            assertEquals(1 + MAX_INBOX_RELAYS_PER_PERSON, access.deliveryRelaysOf(note(arrayOf("p", alice.pubKey))).size)
        }

    /** To follow or mute someone is not to write to them: a mute list of one must not reach that one. */
    @Test
    fun aListOfPeopleGoesToItsAuthorsRelaysAlone() =
        runTest {
            val access = FakeRelayAccess()
            access.storeAll(listOf(author, relay("author-out") to null), listOf(alice, relay("alice-in") to null))
            val named = arrayOf(arrayOf("p", alice.pubKey, relay("hint").url), arrayOf("p", bob.pubKey))
            for (kind in listOf(3, 10000, 10040, 30000, 30029, 39002, 39089)) {
                assertEquals(setOf(relay("author-out")), access.deliveryRelaysOf(author.sign(2000, kind, named, "")), "kind $kind")
            }
            assertTrue(access.requests.isEmpty(), "nobody in a list is looked up")
            for (kind in listOf(1, 7, 1111, 30023, 30311, 31923)) {
                assertEquals(setOf(relay("author-out"), relay("alice-in")), access.deliveryRelaysOf(author.sign(2000, kind, named, "")), "kind $kind")
            }
        }

    @Test
    fun aCrowdIsAListWhateverTheKind() =
        runTest {
            val access = FakeRelayAccess()
            access.storeAll(listOf(author, relay("author-out") to null), listOf(alice, relay("alice-in") to null))
            val crowd = (1..BroadcastRelayPlanner.MAX_ADDRESSED_PEOPLE).map { arrayOf("p", it.toString().padStart(64, '0')) }
            assertEquals(setOf(relay("author-out")), access.deliveryRelaysOf(note(arrayOf("p", alice.pubKey), *crowd.toTypedArray())))
        }

    @Test
    fun hintsAreFewAndNeverOnOurOwnNetwork() =
        runTest {
            val access = FakeRelayAccess()
            access.storeAll(listOf(author, relay("author-out") to null))
            val strangers = (1..30).map { arrayOf("p", it.toString().padStart(64, '0'), relay("hint$it").url) }
            access.deliveryRelaysOf(note(arrayOf("p", alice.pubKey, "ws://192.168.1.1/"), *strangers.toTypedArray()))
            val asked = access.requests.single()
            assertEquals(setOf(relay("bootstrap")) + (1..MAX_HINT_RELAYS).map { relay("hint$it") }, asked.keys)
            assertEquals(listOf(strangers.first()[1]), asked.getValue(relay("hint1")).single().authors, "a hint is asked about its own person")
        }

    @Test
    fun nobodyIsLookedUpTwiceInARun() =
        runTest {
            val access = FakeRelayAccess()
            access.storeAll(listOf(author, relay("author-out") to null))
            val delivery = DeliveryRelays(access)
            delivery.of(note(arrayOf("p", alice.pubKey)))
            delivery.of(note(arrayOf("p", alice.pubKey)))
            assertEquals(1, access.requests.size)

            access.publish(relay("hint"), listOf(alice, relay("alice-in") to null))
            assertEquals(setOf(relay("author-out"), relay("alice-in")), delivery.of(note(arrayOf("p", alice.pubKey, relay("hint").url))), "a new hint is worth asking")
            assertEquals(setOf(relay("hint")), access.requests.last().keys)
        }
}
