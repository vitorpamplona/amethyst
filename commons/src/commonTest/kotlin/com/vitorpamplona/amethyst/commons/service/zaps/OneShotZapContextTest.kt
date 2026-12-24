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
package com.vitorpamplona.amethyst.commons.service.zaps

import com.vitorpamplona.amethyst.commons.relayClient.oneshot.FakeRelayAccess
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.relay
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayType
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.offer.Bolt12OfferListEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** amy's zap lookups: one fetch for a whole split, and a stored profile does not hide an offer. */
class OneShotZapContextTest {
    private val me = NostrSignerInternal(KeyPair())
    private val author = NostrSignerInternal(KeyPair())

    private suspend fun stored(
        access: FakeRelayAccess,
        signer: NostrSignerInternal,
    ) {
        access.storeAll(
            signer.sign(MetadataEvent.createNew(name = "x", lnAddress = "x@wallet.example", createdAt = 1_700_000_000L)),
            AdvertisedRelayListEvent.create(listOf(AdvertisedRelayInfo(relay("inbox"), AdvertisedRelayType.READ)), signer, 1_700_000_000L),
        )
    }

    @Test
    fun aSplitIsLookedUpInOneFetch() =
        runTest {
            val splits = List(5) { NostrSignerInternal(KeyPair()) }
            val note = author.sign<TextNoteEvent>(1_700_000_100L, TextNoteEvent.KIND, splits.map { arrayOf("zap", it.pubKey, "", "1") }.toTypedArray(), "split me")
            val access = FakeRelayAccess()
            splits.forEach { access.publish(relay("index"), it.sign(MetadataEvent.createNew(name = "x", lnAddress = "x@wallet.example", createdAt = 1_700_000_000L))) }
            val zc = OneShotZapContext(access, me, { emptySet() })

            val recipients = ZapPlanner.recipients(note, zc)
            val planned = ZapPlanner.planEventZap(zc, note, recipients, 5_000_000L, "", ZapReceiptEvent.ZapType.PUBLIC, pollOption = null)

            assertEquals(5, planned.size)
            assertEquals(1, access.requests.size, "one request for all five recipients and the author, not one each")
        }

    @Test
    fun aStoredProfileWithoutAnOfferIsFetchedWhenOffersCount() =
        runTest {
            val access = FakeRelayAccess()
            stored(access, author)
            val offer = "lno1qgsqvgnwgcg35z6ee2h3yczraddm72xrfua9uve2rlrm9deu7xyfzr"
            access.publish(relay("index"), author.sign(Bolt12OfferListEvent.build(listOf(offer), 1_700_000_000L)))

            assertEquals(null, OneShotZapContext(access, me, { emptySet() }).bolt12OfferOf(author.pubKey), "profile + relays stored: nothing fetched")
            assertEquals(0, access.requests.size)

            assertEquals(offer, OneShotZapContext(access, me, { emptySet() }, includeOffers = true).bolt12OfferOf(author.pubKey))
            assertEquals(1, access.requests.size)
        }
}
