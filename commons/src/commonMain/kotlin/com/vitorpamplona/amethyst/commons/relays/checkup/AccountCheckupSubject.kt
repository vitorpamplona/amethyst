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

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.nip65ListOf
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageEvent
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageRelayListEvent
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException

/** The app's account as the Checkup sees it: its lists, its LocalCache copy, its clients and NIP-11 cache. */
class AccountCheckupSubject(
    private val deps: RelayToolsDeps,
) : RelayCheckupSubject {
    private val account: Account get() = deps.account

    override val pubKey: HexKey get() = account.pubKey
    override val signer: NostrSigner get() = account.signer

    override fun relaysIn(role: RelayRole): List<NormalizedRelayUrl> = account.relaysIn(role).distinct()

    override fun isBlocked(relay: NormalizedRelayUrl): Boolean = relay in account.blockedRelayList.flow.value

    override fun canDial(relay: NormalizedRelayUrl): Boolean = deps.canDial(relay)

    override fun relaysAtOnce(most: Int): Int = deps.relaysAtOnce(most)

    override fun crawlClient(): INostrClient = deps.crawlClient()

    override fun anonymousClient(): INostrClient = deps.anonymousClient()

    override suspend fun relayInfo(relay: NormalizedRelayUrl): Nip11Answer =
        RelayCheckupSubject.boundedNip11 { onInfo, onError ->
            account.cache.appHost.nip11Cache.loadRelayInfo(
                relay = relay,
                onInfo = onInfo,
                onError = { _, code, message -> onError(message ?: code.name.lowercase().replace('_', ' ')) },
            )
        }

    override fun latestOwn(kind: Int): Event? =
        when (kind) {
            MetadataEvent.KIND -> account.userMetadata.getUserMetadataEvent()
            ContactListEvent.KIND -> account.kind3FollowList.getFollowListEvent()
            AdvertisedRelayListEvent.KIND -> account.nip65RelayList.getNIP65RelayList()
            DmRelayListEvent.KIND -> account.dmRelayList.getDMRelayList()
            KeyPackageRelayListEvent.KIND -> account.keyPackageRelayList.getKeyPackageRelayList()
            KeyPackageEvent.KIND -> account.myKeyPackageEvents().maxByOrNull { it.createdAt }
            else -> null
        }

    override suspend fun saveLists(lists: Map<RelayRole, List<NormalizedRelayUrl>>): Set<RelayRole> {
        val saved = LinkedHashSet<RelayRole>()
        // What the lists were made from, before the first save waits for the signer.
        val shown = lists.keys.associateWith { relaysIn(it).toSet() }
        val outbox = lists[RelayRole.OUTBOX]
        val inbox = lists[RelayRole.INBOX]
        if (outbox != null || inbox != null) {
            // One kind 10002 holds both directions: one publish, so the second never undoes the first.
            val ok =
                try {
                    account.sendNip65RelayList(
                        nip65ListOf(
                            writes = (outbox ?: relaysIn(RelayRole.OUTBOX)).toSet(),
                            reads = (inbox ?: relaysIn(RelayRole.INBOX)).toSet(),
                        ),
                    )
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("AccountCheckupSubject", "Could not save the NIP-65 relay list", e)
                    false
                }
            if (ok) {
                if (outbox != null) saved += RelayRole.OUTBOX
                if (inbox != null) saved += RelayRole.INBOX
            }
        }
        lists.forEach { (role, relays) ->
            if (role != RelayRole.OUTBOX && role != RelayRole.INBOX && account.saveRelays(role, relays, shown.getValue(role))) saved += role
        }
        return saved
    }

    override suspend fun ownCopy(filter: Filter): List<Event> {
        // The cache's own filter uses its kind + author index for addressables instead of walking every note.
        return account.cache
            .filter(filter)
            .mapNotNull { it.event }
            .distinctBy { it.id }
    }

    override suspend fun knownKindOf(id: HexKey): Int? =
        account.cache
            .getNoteIfExists(id)
            ?.event
            ?.kind

    override suspend fun followsSample(n: Int): List<HexKey> {
        val follows =
            account.kind3FollowList.flow.value.authors
                .filter { it != account.pubKey }
        // Follows whose relay list the app holds first: an indexer missing one of those is really missing it.
        val (known, unknown) = follows.shuffled().partition { latestKnown(AdvertisedRelayListEvent.KIND, it) != null }
        return (known + unknown).take(n)
    }

    override suspend fun latestKnown(
        kind: Int,
        author: HexKey,
    ): Event? =
        account.cache
            .getAddressableNoteIfExists(Address(kind, author, ""))
            ?.event

    override fun searchName(): String? =
        account.userProfile().metadataOrNull()?.bestName()
            ?: super.searchName()
}
