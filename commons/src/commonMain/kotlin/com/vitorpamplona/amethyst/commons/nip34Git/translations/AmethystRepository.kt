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
package com.vitorpamplona.amethyst.commons.nip34Git.translations

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposalTarget
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposals
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.SubPurpose
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.taggedAs
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip34Git.state.GitRepositoryStateEvent
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The Amethyst repository a translation fix goes to: always the official announcement, never one
 * found in the cache, so a forged announcement can't send the user's fix (and their signature)
 * somewhere else. Its maintainers and their signed state come from relays each time, since the
 * branch's tip moves with every merge.
 */
object AmethystRepository {
    /** Vitor Pamplona's key, which announces the repository. */
    const val OWNER = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"
    const val IDENTIFIER = "amethyst"

    val ADDRESS = Address(GitRepositoryEvent.KIND, OWNER, IDENTIFIER)

    /** `nostr://` as `git clone` and ngit take it. */
    const val NOSTR_URL = "nostr://npub1gcxzte5zlkncx26j68ez60fzkvtkm9e0vrwdcvsjakxf9mu9qewqlfnj5z/relay.ngit.dev/amethyst"

    /** Where the repository's events are: its GRASP servers' relays, and two big general ones. */
    val RELAYS: List<NormalizedRelayUrl> =
        listOf("wss://relay.ngit.dev", "wss://gitnostr.com", "wss://relay.damus.io", "wss://nos.lol").mapNotNull { RelayUrlNormalizer.normalizeOrNull(it) }

    private const val IDLE_MS = 4_000L
    private const val TIMEOUT_MS = 20_000L

    /**
     * The repository as a proposal target: its maintainers' announcements and signed state, from
     * [RELAYS], the account's index relays and the relays the announcements name. Null when no
     * relay answered with the announcement.
     */
    suspend fun target(
        account: Account,
        proposals: GitProposals,
    ): GitProposalTarget? {
        val client = account.client.taggedAs(SubPurpose.TOPIC_FEED, "Translation fix")
        val asked = (RELAYS + account.indexRelays()).toSet()
        val announcements = Filter(kinds = listOf(GitRepositoryEvent.KIND), tags = mapOf("d" to listOf(IDENTIFIER)))
        fetchInto(account, client, asked, announcements)

        val note = account.cache.getOrCreateAddressableNote(ADDRESS)
        val announcement = note.event as? GitRepositoryEvent ?: return null
        val membership = account.cache.gitAuthority.membership(ADDRESS)
        val maintainers = membership?.confirmedMaintainers ?: listOf(OWNER)
        val repositoryRelays = (membership?.confirmedAnnouncements ?: listOf(announcement)).flatMapTo(LinkedHashSet()) { it.relaysNorm() }
        val states = Filter(kinds = listOf(GitRepositoryStateEvent.KIND), authors = maintainers, tags = mapOf("d" to listOf(IDENTIFIER)))
        fetchInto(account, client, asked + repositoryRelays, states)
        return proposals.targetFor(note)
    }

    /** Asks [relays] for [filter] and keeps what verifies in the account's cache. */
    private suspend fun fetchInto(
        account: Account,
        client: INostrClient,
        relays: Set<NormalizedRelayUrl>,
        filter: Filter,
    ) {
        // Each event is verified (a relay could forge a newer state) and stored as it arrives, so
        // what came before the deadline stays even when a slow relay keeps the fetch open past it.
        withTimeoutOrNull(TIMEOUT_MS) {
            client.fetchAllWithHooks(filters = relays.associateWith { listOf(filter) }, idleTimeoutMs = IDLE_MS) { _, event ->
                if (filter.match(event) && event.verify()) account.cache.justConsume(event, null, wasVerified = true)
                false
            }
        }
    }
}
