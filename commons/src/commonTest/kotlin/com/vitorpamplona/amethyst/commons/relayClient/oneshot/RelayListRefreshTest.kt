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

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayType
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A stored relay list is asked for again once it is too old to trust, or when it leads nowhere. */
class RelayListRefreshTest {
    private class Trust : RelayListTrust {
        val until = mutableMapOf<HexKey, Long>()

        override suspend fun trustedUntil(pubKey: HexKey) = until[pubKey]

        override suspend fun trust(
            pubKey: HexKey,
            until: Long,
        ) {
            this.until[pubKey] = until
        }
    }

    private val alice = NostrSignerInternal(KeyPair())
    private val old = relay("old")
    private val new = relay("new")
    private val trust = Trust()
    private val fake = FakeRelayAccess()
    private val access =
        object : OneShotRelayAccess by fake {
            override val relayListTrust = trust
        }

    private suspend fun list(
        relay: NormalizedRelayUrl,
        createdAt: Long,
    ) = AdvertisedRelayListEvent.create(listOf(AdvertisedRelayInfo(relay, AdvertisedRelayType.WRITE)), alice, createdAt)

    private suspend fun outbox(refresh: Boolean = false) = EventLocator.authorOutboxRelays(access, alice.pubKey, 1, refresh)

    @Test
    fun aListNobodyCheckedLatelyIsAskedForAgain() =
        runTest {
            fake.storeAll(list(old, 100))
            fake.publish(relay("index"), list(new, 200))

            assertEquals(setOf(new), outbox())
            assertEquals(1, fake.requests.size)
            assertTrue(trust.until.getValue(alice.pubKey) > TimeUtils.now())

            assertEquals(setOf(new), outbox())
            assertEquals(1, fake.requests.size)
        }

    @Test
    fun refreshAsksEvenForATrustedList() =
        runTest {
            trust.trust(alice.pubKey, TimeUtils.now() + 1000)
            fake.storeAll(list(old, 100))
            // Only where Alice wrote before: her old relays are asked too.
            fake.publish(old, list(new, 200))
            assertEquals(setOf(old), outbox())
            assertEquals(setOf(new), outbox(refresh = true))
        }

    @Test
    fun aFailedRefreshKeepsTheStoredListAndTriesAgainSooner() =
        runTest {
            fake.storeAll(list(old, 100))
            assertEquals(setOf(old), outbox())
            assertTrue(trust.until.getValue(alice.pubKey) < TimeUtils.now() + 24 * 60 * 60)
        }

    @Test
    fun aLookupThatFindsNothingFollowsAnAuthorWhoMoved() =
        runTest {
            val note = alice.sign(TextNoteEvent.build("hi"))
            trust.trust(alice.pubKey, TimeUtils.now() + 1000)
            fake.storeAll(list(old, 100))
            fake.publish(relay("bootstrap"), list(new, 200))
            fake.publish(new, note)

            val located = assertNotNull(EventLocator.locate(access, EventRef.parse(NEvent.create(note.id, alice.pubKey, 1, null)), refresh = false, timeoutMs = 1))
            assertEquals(setOf(new), located.seenOn)
        }

    @Test
    fun withoutTheFileAStoredListIsUsedAsBefore() =
        runTest {
            fake.storeAll(list(old, 100))
            assertEquals(setOf(old), EventLocator.authorOutboxRelays(fake, alice.pubKey, 1))
            assertTrue(fake.requests.isEmpty())
        }

    @Test
    fun severalAuthorsAreLookedUpInOneRequest() =
        runTest {
            val bob = NostrSignerInternal(KeyPair())
            val carol = NostrSignerInternal(KeyPair())
            fake.storeAll(list(old, 100))
            fake.publish(relay("index"), AdvertisedRelayListEvent.create(listOf(AdvertisedRelayInfo(new, AdvertisedRelayType.WRITE)), bob, 100))

            val outboxes = EventLocator.authorOutboxes(access, listOf(alice.pubKey, bob.pubKey, carol.pubKey), 1)

            assertEquals(mapOf(alice.pubKey to setOf(old), bob.pubKey to setOf(new), carol.pubKey to emptySet()), outboxes.mapValues { it.value.relays })
            val request = fake.requests.single()
            assertEquals(
                setOf(alice.pubKey, bob.pubKey, carol.pubKey),
                request
                    .getValue(relay("index"))
                    .single()
                    .authors
                    ?.toSet(),
            )
            assertEquals(listOf(alice.pubKey), request.getValue(old).single().authors, "her old relays are asked for her alone")
        }
}
