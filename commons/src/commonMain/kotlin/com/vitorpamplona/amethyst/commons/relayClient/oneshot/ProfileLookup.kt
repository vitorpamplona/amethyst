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

import com.vitorpamplona.amethyst.commons.relays.dialableWriteRelays
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip05DnsIdentifiers.INip05Client
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Id
import com.vitorpamplona.quartz.nip19Bech32.entities.NProfile
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlin.coroutines.cancellation.CancellationException

/** Someone's kind:0, and the relays that were [asked] for it: none when the store answered. */
class FoundProfile(
    val event: MetadataEvent?,
    val asked: Set<NormalizedRelayUrl>,
    val fromStore: Boolean,
)

/** What there is to know about a person beside their kind:0. */
class ProfileExtras(
    /** Their stored NIP-65 write relays; empty when no list was found. */
    val writeRelays: Set<NormalizedRelayUrl>,
    /** Whether the domain of their NIP-05 names them back; null without a NIP-05 or when the lookup failed. */
    val nip05Verified: Boolean?,
    /** How many people they follow; null when no follow list was found. */
    val followCount: Int?,
) {
    /** Their key with up to [ProfileLookup.CODE_RELAYS] write relays: the code to share. */
    fun nprofile(pubKey: HexKey): String = NProfile.create(pubKey, writeRelays.take(ProfileLookup.CODE_RELAYS))
}

/** Reads what a person publishes about themselves from where they publish it. */
object ProfileLookup {
    /**
     * Where to ask for [user]'s own events: the relays the caller [named], the ones that came with
     * the user's name (nprofile hints, nostr.json), their NIP-65 write relays, and the bootstrap and
     * index relays for those who publish no list.
     */
    suspend fun readTargets(
        access: OneShotRelayAccess,
        user: NamedUser,
        timeoutMs: Long,
        named: Set<NormalizedRelayUrl> = emptySet(),
        refresh: Boolean = false,
    ): Set<NormalizedRelayUrl> =
        named + user.relays + EventLocator.authorOutboxRelays(access, user.pubKey, timeoutMs, refresh, named + user.relays) +
            access.bootstrapRelays() + access.indexRelays()

    /**
     * [user]'s newest kind:0. The store answers unless [refresh] is set or the caller [named] relays
     * to ask. A stored copy newer than anything the relays gave (or the only one) still counts.
     */
    suspend fun find(
        access: OneShotRelayAccess,
        user: NamedUser,
        timeoutMs: Long,
        named: Set<NormalizedRelayUrl> = emptySet(),
        refresh: Boolean = false,
    ): FoundProfile {
        val stored = stored(access, user, MetadataEvent.KIND) as? MetadataEvent
        if (stored != null && !refresh && named.isEmpty()) return FoundProfile(stored, emptySet(), fromStore = true)
        return profileIn(read(access, user, listOf(MetadataEvent.KIND), timeoutMs, named), stored)
    }

    /**
     * [find] with the newest [ProfileExtras]: their follow list from their relays, their NIP-05 from its
     * domain. What the store does not answer is asked for together.
     */
    suspend fun findWithExtras(
        access: OneShotRelayAccess,
        user: NamedUser,
        nip05: INip05Client,
        timeoutMs: Long,
        named: Set<NormalizedRelayUrl> = emptySet(),
        refresh: Boolean = false,
    ): Pair<FoundProfile, ProfileExtras> =
        coroutineScope {
            val profile = stored(access, user, MetadataEvent.KIND) as? MetadataEvent
            val follows = stored(access, user, ContactListEvent.KIND)
            val askProfile = profile == null || refresh || named.isNotEmpty()
            val askFollows = follows == null || refresh

            fun check(event: MetadataEvent?) = async { event?.contactMetaData()?.nip05?.let { verify(it, user.pubKey, nip05) } }

            val early = if (askProfile) null else check(profile)
            val kinds = listOfNotNull(MetadataEvent.KIND.takeIf { askProfile }, ContactListEvent.KIND.takeIf { askFollows })
            val answer = if (kinds.isEmpty()) null else read(access, user, kinds, timeoutMs, named)
            val writes = answer?.writeRelays ?: EventLocator.authorOutboxRelays(access, user.pubKey, timeoutMs, hints = user.relays)

            val found = if (askProfile && answer != null) profileIn(answer, profile) else FoundProfile(profile, emptySet(), fromStore = true)
            val newestFollows = (answer?.events.orEmpty() + listOfNotNull(follows)).filterIsInstance<ContactListEvent>().maxByOrNull { it.createdAt }
            val verified = early ?: check(found.event)
            found to ProfileExtras(writes, verified.await(), newestFollows?.verifiedFollowKeySet()?.size)
        }

    /** What relays gave of a person, all of it theirs. */
    private class Answer(
        val events: List<Event>,
        val writeRelays: Set<NormalizedRelayUrl>,
        val asked: Set<NormalizedRelayUrl>,
    )

    /**
     * [user]'s newest event of each of [kinds]. Their relay list is asked for in the same request, and only
     * the write relays it adds to the ones asked already cost another.
     */
    private suspend fun read(
        access: OneShotRelayAccess,
        user: NamedUser,
        kinds: List<Int>,
        timeoutMs: Long,
        named: Set<NormalizedRelayUrl>,
    ): Answer {
        val filters = kinds.map { newest(user, it) }
        val lastKnown =
            access
                .relayListOf(user.pubKey)
                ?.dialableWriteRelays()
                .orEmpty()
        val first = named + user.relays + lastKnown + access.bootstrapRelays() + access.indexRelays()
        val withList = filters + newest(user, AdvertisedRelayListEvent.KIND)
        val received = if (first.isEmpty()) emptyList() else access.fetch(first.associateWith { withList }, timeoutMs).map { it.second }
        val writes = EventLocator.checked(access, user.pubKey, answered = received.any { it is AdvertisedRelayListEvent && it.pubKey == user.pubKey }).relays

        val added = writes - first
        val more = if (added.isEmpty()) emptyList() else access.fetch(added.associateWith { filters }, timeoutMs).map { it.second }
        return Answer((received + more).filter { it.pubKey == user.pubKey }, writes, first + added)
    }

    private fun profileIn(
        answer: Answer,
        stored: MetadataEvent?,
    ): FoundProfile {
        val newest = answer.events.filterIsInstance<MetadataEvent>().maxByOrNull { it.createdAt }
        val fromStore = stored != null && (newest == null || stored.createdAt > newest.createdAt)
        return FoundProfile(if (fromStore) stored else newest, answer.asked, fromStore)
    }

    private fun newest(
        user: NamedUser,
        kind: Int,
    ) = Filter(authors = listOf(user.pubKey), kinds = listOf(kind), limit = 1)

    private suspend fun stored(
        access: OneShotRelayAccess,
        user: NamedUser,
        kind: Int,
    ): Event? = access.query(newest(user, kind)).firstOrNull()

    private suspend fun verify(
        address: String,
        pubKey: HexKey,
        nip05: INip05Client,
    ): Boolean? {
        val id = Nip05Id.parseLenient(address) ?: return false
        return try {
            nip05.get(id)?.pubkey.equals(pubKey, ignoreCase = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("ProfileLookup", "could not check a NIP-05 address", e)
            null
        }
    }

    const val CODE_RELAYS = 3
}
