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
package com.vitorpamplona.amethyst.commons.nip34Git.merge

import com.vitorpamplona.amethyst.commons.gitRepo.dal.isSeriesRoot
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip34Git.authority.GitAuthority
import com.vitorpamplona.amethyst.commons.nip34Git.pr.GitPatchSeries
import com.vitorpamplona.amethyst.commons.relayClient.gitRepo.RepositoryItemEssentialKinds
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.hints.AddressHintProvider
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestUpdateEvent
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent

/** What loading an item to merge found. */
sealed interface GitMergeLoad {
    /** [item] and what decides its state are in the cache, as its repository's relays have them now. */
    class Loaded(
        val item: Note,
        val repository: Address,
    ) : GitMergeLoad

    /** No relay asked has the event. */
    object NotFound : GitMergeLoad

    /** The event is not a pull request, nor the first patch of a series. */
    object NotAProposal : GitMergeLoad

    /** The announcement of the repository it is filed against was not found. */
    object NoRepository : GitMergeLoad

    /** None of the repository's relays answered, so a newer tip or a merge by someone else could be missed. */
    object RelaysSilent : GitMergeLoad
}

/**
 * Brings a pull request or patch series into the cache by its id, for a merge asked for away from
 * its screen (by an agent, say), where nothing has loaded it: the item, its repository's
 * announcements, then its updates, revisions, statuses and cover notes. Reads the relays again at
 * every call, so what [GitMerger] then plans starts from the newest of them.
 */
class GitMergeLoader(
    private val account: Account,
    private val cache: LocalCache = account.cache,
    private val authority: GitAuthority = LocalCache.gitAuthority,
    private val relayIdleMs: Long = RELAY_IDLE_MS,
) {
    /** [issues]: an issue is loaded too, for a status on it rather than a merge. */
    suspend fun load(
        id: HexKey,
        hints: Collection<NormalizedRelayUrl> = emptyList(),
        issues: Boolean = false,
    ): GitMergeLoad {
        val readRelays = readRelays(hints)
        if (cache.getNoteIfExists(id)?.event == null) consume(readRelays, listOf(Filter(ids = listOf(id))))
        val item = cache.getNoteIfExists(id) ?: return GitMergeLoad.NotFound
        val event = item.event ?: return GitMergeLoad.NotFound
        if (event !is GitPullRequestEvent && !(event is GitPatchEvent && event.isSeriesRoot()) && !(issues && event is GitIssueEvent)) return GitMergeLoad.NotAProposal

        val repository = GitAuthority.repositoriesOf(event).firstOrNull() ?: return GitMergeLoad.NoRepository
        val repositoryHints = (event as? AddressHintProvider)?.addressHints().orEmpty().mapNotNull { it.relay }
        loadAnnouncements(repository, readRelays + repositoryHints + item.relayUrls())
        val membership = authority.membership(repository) ?: return GitMergeLoad.NoRepository

        val relays = membership.confirmedAnnouncements.flatMapTo(HashSet()) { it.relaysNorm() }.ifEmpty { readRelays + repositoryHints }
        if (!loadThread(item, relays)) return GitMergeLoad.RelaysSilent
        // What gets merged is the latest revision, whose own updates and patches hang on it.
        GitPatchSeries.latestRevision(item, authority)?.let { if (!loadThread(it, relays)) return GitMergeLoad.RelaysSilent }
        return GitMergeLoad.Loaded(item, repository)
    }

    /** Loads [repository]'s announcements, and everyone's they name; false when its own was not found. */
    suspend fun loadRepository(
        repository: Address,
        hints: Collection<NormalizedRelayUrl> = emptyList(),
    ): Boolean {
        loadAnnouncements(repository, readRelays(hints))
        return authority.membership(repository) != null
    }

    private fun readRelays(hints: Collection<NormalizedRelayUrl>) = hints.toSet() + account.outboxRelays.flow.value + account.indexRelays() + announcedRelays()

    /** The relays of the repositories the account announces: where a proposal to them is, whoever wrote it. */
    private fun announcedRelays(): Set<NormalizedRelayUrl> {
        val relays = HashSet<NormalizedRelayUrl>()
        cache.gitRepositories.forEach { _, repository -> repository.announcement(account.signer.pubKey)?.let { relays.addAll(it.relaysNorm()) } }
        return relays
    }

    /**
     * The announcements that decide who maintains [repository]: its own, then those of everyone
     * they name, also on the relays the ones found so far list.
     */
    private suspend fun loadAnnouncements(
        repository: Address,
        from: Set<NormalizedRelayUrl>,
    ) {
        var asked = emptySet<Pair<Address, NormalizedRelayUrl>>()
        repeat(MAX_ANNOUNCEMENT_ROUNDS) {
            val wanted = authority.announcementsToLoad(listOf(repository))
            val relays =
                from +
                    authority
                        .membership(repository)
                        ?.confirmedAnnouncements
                        .orEmpty()
                        .flatMap { it.relaysNorm() }
            val new = wanted.flatMapTo(HashSet()) { address -> relays.map { address to it } } - asked
            if (new.isEmpty()) return
            asked = asked + new
            // Only those with something new to answer: a dead relay is waited for once, not every round.
            consume(new.mapTo(HashSet()) { it.second }, listOf(Filter(kinds = listOf(GitRepositoryEvent.KIND), authors = wanted.map { it.pubKeyHex }.distinct(), tags = mapOf("d" to listOf(repository.dTag)))))
        }
    }

    /** What hangs on [item]; false when no relay answered. */
    private suspend fun loadThread(
        item: Note,
        relays: Set<NormalizedRelayUrl>,
    ): Boolean {
        val id = item.idHex
        val filters =
            listOf(
                Filter(kinds = RepositoryItemEssentialKinds, tags = mapOf("e" to listOf(id))),
                Filter(kinds = listOf(GitPullRequestUpdateEvent.KIND), tags = mapOf("E" to listOf(id))),
                Filter(kinds = listOf(GitPatchEvent.KIND, GitPullRequestEvent.KIND), tags = mapOf("e" to listOf(id))),
            )
        if (!consume(relays, filters)) return false
        val root = item.event as? GitPatchEvent ?: return true
        // A client that threads each patch under the one before it: follow the chain to its end, so
        // a series is never merged with its tail cut off.
        var last: HexKey? = null
        repeat(MAX_SERIES_ROUNDS) {
            val tail = GitPatchSeries.of(item).lastOrNull()?.id ?: return true
            if (tail == last) return true
            last = tail
            if (tail != id && !consume(relays, listOf(Filter(kinds = listOf(GitPatchEvent.KIND), authors = listOf(root.pubKey), tags = mapOf("e" to listOf(tail)))))) return false
        }
        return true
    }

    /** Fetches [filters] from [relays] into the cache; whether any relay answered. */
    private suspend fun consume(
        relays: Set<NormalizedRelayUrl>,
        filters: List<Filter>,
    ): Boolean {
        if (relays.isEmpty()) return false
        val result = account.client.fetchAllWithHooks(filters = relays.associateWith { filters }, idleTimeoutMs = relayIdleMs) { _, _ -> true }
        result.events.forEach { (relay, event) -> cache.justConsume(event, relay, wasVerified = false) }
        return result.anyRelayServed
    }

    companion object {
        /** Small queries: a relay quiet this long has nothing more to send. */
        private const val RELAY_IDLE_MS = 5_000L
        private const val MAX_ANNOUNCEMENT_ROUNDS = 4
        private const val MAX_SERIES_ROUNDS = 50
    }
}
