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
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip05DnsIdentifiers.INip05Client
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Id
import com.vitorpamplona.quartz.nip19Bech32.entities.NProfile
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
        val filter = Filter(authors = listOf(user.pubKey), kinds = listOf(MetadataEvent.KIND), limit = 1)
        val stored = access.query(filter).firstNotNullOfOrNull { it as? MetadataEvent }
        if (stored != null && !refresh && named.isEmpty()) return FoundProfile(stored, emptySet(), fromStore = true)

        val relays = readTargets(access, user, timeoutMs, named, refresh)
        val received = access.fetch(relays, filter, timeoutMs).mapNotNull { it.second as? MetadataEvent }
        val newest = received.filter { it.pubKey == user.pubKey }.maxByOrNull { it.createdAt }
        val fromStore = stored != null && (newest == null || stored.createdAt > newest.createdAt)
        return FoundProfile(if (fromStore) stored else newest, relays, fromStore)
    }

    /** The newest [ProfileExtras] of [user]: their follow list from their relays, their NIP-05 from its domain. */
    suspend fun extras(
        access: OneShotRelayAccess,
        user: NamedUser,
        profile: MetadataEvent?,
        nip05: INip05Client,
        timeoutMs: Long,
        refresh: Boolean = false,
    ): ProfileExtras =
        coroutineScope {
            val verified = async { profile?.contactMetaData()?.nip05?.let { verify(it, user.pubKey, nip05) } }
            val writes = EventLocator.authorOutboxRelays(access, user.pubKey, timeoutMs, refresh, user.relays)
            val filter = Filter(authors = listOf(user.pubKey), kinds = listOf(ContactListEvent.KIND), limit = 1)
            val stored = access.query(filter).firstOrNull()
            val follows =
                if (stored != null && !refresh) {
                    stored
                } else {
                    val received = access.fetch(readTargets(access, user, timeoutMs), filter, timeoutMs).map { it.second }
                    (received + listOfNotNull(stored)).maxByOrNull { it.createdAt }
                }
            ProfileExtras(writes, verified.await(), (follows as? ContactListEvent)?.verifiedFollowKeySet()?.size)
        }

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
