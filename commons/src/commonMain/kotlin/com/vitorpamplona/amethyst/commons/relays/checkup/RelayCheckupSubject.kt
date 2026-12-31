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
package com.vitorpamplona.amethyst.commons.relays.checkup

import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageEvent
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageRelayListEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndCollectResults
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import kotlinx.coroutines.withTimeoutOrNull

/** A relay's NIP-11 document, or why it has none. */
class Nip11Answer(
    val info: Nip11RelayInformation?,
    val error: String?,
)

/**
 * Everything the [RelayCheckupEngine] needs to know about the user and their app, so the engine
 * runs the same for the app's account ([AccountCheckupSubject]), for `amy` and for tests against
 * in-process relays.
 */
interface RelayCheckupSubject {
    val pubKey: HexKey

    /** Signs the user's own write probe. */
    val signer: NostrSigner

    /** The relays the user put in [role] (never the defaults). */
    fun relaysIn(role: RelayRole): List<NormalizedRelayUrl>

    fun isBlocked(relay: NormalizedRelayUrl): Boolean

    /** False while the socket builder would not dial [relay] (Tor not up yet). */
    fun canDial(relay: NormalizedRelayUrl): Boolean

    /** How many relays may be asked at once, of the [most] a run would: fewer where the platform limits the connections. */
    fun relaysAtOnce(most: Int): Int = most

    /** A fresh client that logs in where asked. The caller closes it. */
    fun crawlClient(): INostrClient

    /** A fresh client that never logs in. The caller closes it. */
    fun anonymousClient(): INostrClient

    suspend fun relayInfo(relay: NormalizedRelayUrl): Nip11Answer

    /** The newest event of [kind] by the user the app holds (0, 3, 10002, 10050, 10051, the newest 30443). */
    fun latestOwn(kind: Int): Event?

    /** The app's own copy of the events matching [filter], for the Holds check of a role with one relay. */
    suspend fun ownCopy(filter: Filter): List<Event>

    /** The kind of an event the app holds, by id; null when it doesn't hold it. */
    suspend fun knownKindOf(id: HexKey): Int?

    /**
     * Up to [n] of the people the user follows, those whose relay list (10002) the app holds first,
     * so an indexer missing one is really missing it. Empty when the user follows no one.
     */
    suspend fun followsSample(n: Int): List<HexKey> = emptyList()

    /** The newest replaceable of [kind] by [author] the app holds, or null. */
    suspend fun latestKnown(
        kind: Int,
        author: HexKey,
    ): Event? = null

    /** What a NIP-50 search for the user should find them by. */
    fun searchName(): String? = (latestOwn(MetadataEvent.KIND) as? MetadataEvent)?.contactMetaData()?.bestName()

    /**
     * Saves each list of [lists] as the given relays, in order, and returns the lists it saved.
     * Outbox and inbox share one NIP-65 event, so both go out in one publish when both change.
     */
    suspend fun saveLists(lists: Map<RelayRole, List<NormalizedRelayUrl>>): Set<RelayRole> = emptySet()

    /** Sends [events] to [relays] and returns the relays that accepted all of them. */
    suspend fun republish(
        events: List<Event>,
        relays: Set<NormalizedRelayUrl>,
    ): Set<NormalizedRelayUrl> {
        if (events.isEmpty() || relays.isEmpty()) return emptySet()
        val client = crawlClient()
        try {
            var accepted = relays
            events.forEach { event ->
                val results = client.publishAndCollectResults(event, relays, REPUBLISH_TIMEOUT_S)
                accepted = accepted.filterTo(mutableSetOf()) { results[it]?.accepted == true }
            }
            return accepted
        } finally {
            client.close()
        }
    }

    /**
     * Sends [events] to [relay] alone. Null when it accepted every one; else its words for the
     * first it turned away (empty when it never answered).
     */
    suspend fun republishTo(
        events: List<Event>,
        relay: NormalizedRelayUrl,
    ): String? {
        if (events.isEmpty()) return null
        val client = crawlClient()
        try {
            events.forEach { event ->
                val result = client.publishAndCollectResults(event, setOf(relay), REPUBLISH_TIMEOUT_S)[relay]
                if (result?.accepted != true) return result?.message.orEmpty()
            }
            return null
        } finally {
            client.close()
        }
    }

    companion object {
        const val REPUBLISH_TIMEOUT_S = 15L
        const val NIP11_TIMEOUT_MS = 8_000L

        /** The kinds [latestOwn] answers for. */
        val KNOWN_KINDS =
            listOf(
                MetadataEvent.KIND,
                ContactListEvent.KIND,
                AdvertisedRelayListEvent.KIND,
                DmRelayListEvent.KIND,
                KeyPackageRelayListEvent.KIND,
                KeyPackageEvent.KIND,
            )

        /** Waits at most [NIP11_TIMEOUT_MS] for [load] to answer, like the assistant's relay test did. */
        suspend fun boundedNip11(load: suspend (onInfo: (Nip11RelayInformation) -> Unit, onError: (String) -> Unit) -> Unit): Nip11Answer {
            var info: Nip11RelayInformation? = null
            var error: String? = null
            val done = withTimeoutOrNull(NIP11_TIMEOUT_MS) { load({ info = it }, { error = it }) }
            if (done == null && info == null) error = "no answer in ${NIP11_TIMEOUT_MS / 1000} s"
            return Nip11Answer(info, error)
        }
    }
}
