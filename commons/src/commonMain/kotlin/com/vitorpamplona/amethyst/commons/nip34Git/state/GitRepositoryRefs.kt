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
package com.vitorpamplona.amethyst.commons.nip34Git.state

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip34Git.GitPrivateRepositoryAuth
import com.vitorpamplona.amethyst.commons.nip34Git.authority.GitAuthority
import com.vitorpamplona.amethyst.commons.nip34Git.merge.GitMergeLoader
import com.vitorpamplona.amethyst.commons.nip34Git.merge.GitMergeTargets
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.DEFAULT_TRANSPORT_RETRIES
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndCollectResults
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip34Git.git.GIT_ZERO_OID
import com.vitorpamplona.quartz.nip34Git.git.GitHttpTransport
import com.vitorpamplona.quartz.nip34Git.git.GitPushClient
import com.vitorpamplona.quartz.nip34Git.git.GitRefUpdate
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip34Git.state.GitRepositoryStateEvent
import com.vitorpamplona.quartz.nip34Git.state.tags.HeadTag
import com.vitorpamplona.quartz.nip34Git.state.tags.RefTag
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlin.coroutines.cancellation.CancellationException

/** What ngit appends to an annotated tag's name for the commit it points at, as git lists it: `refs/tags/v1^{}`. */
const val PEELED_SUFFIX = "^{}"

/**
 * The branches and tags of a NIP-34 repository as its maintainers signed them (kind 30618), and
 * changing them: a new state, signed on top of the newest one, then each ref moved on the
 * repository's GRASP servers, which take a push only when the signed state says so.
 */
class GitRepositoryRefs(
    private val account: Account,
    http: GitHttpTransport,
    private val cache: LocalCache = account.cache,
    private val authority: GitAuthority = LocalCache.gitAuthority,
    /** How long a server may take to process a state its relay just took, before a push retries. */
    private val settleMs: Long = 1_500,
    /** How long a relay may stay silent on the state's read. */
    private val relayIdleMs: Long = RELAY_IDLE_MS,
    /** How long the signed state's publish waits for the relays' OKs. */
    private val publishTimeoutS: Long = PUBLISH_TIMEOUT_S,
    /** How many times a publish re-sends to a relay that hung up or never connected; each adds its grace to the wait. */
    private val publishRetries: Int = DEFAULT_TRANSPORT_RETRIES,
) {
    private val git = GitPushClient(http, "amethyst", GitPrivateRepositoryAuth(account.signer, cache))

    class Snapshot(
        val repository: Address,
        val announcements: List<GitRepositoryEvent>,
        val isMaintainer: Boolean,
        /** The newest state a maintainer signed; null when none ever did. */
        val state: GitRepositoryStateEvent?,
        val targets: GitMergeTargets,
    ) {
        fun commitOf(ref: String): String? = state?.refs()?.firstOrNull { it.name == ref }?.commit
    }

    sealed interface Load {
        class Loaded(
            val snapshot: Snapshot,
        ) : Load

        /** The announcement was not found. */
        object NotFound : Load

        /** No relay of the repository answered: a newer state could be missed, and undone by the next. */
        object RelaysSilent : Load
    }

    /** What became of a change of one ref. */
    class Moved(
        /** The clone URLs that now hold it. */
        val done: List<String>,
        /** The ones that don't, with why. */
        val failed: List<String>,
    )

    suspend fun load(
        repository: Address,
        hints: Collection<NormalizedRelayUrl> = emptyList(),
    ): Load {
        if (!GitMergeLoader(account, cache, authority).loadRepository(repository, hints)) return Load.NotFound
        val membership = authority.membership(repository) ?: return Load.NotFound
        val announcements = membership.confirmedAnnouncements
        val relays = announcements.flatMapTo(HashSet()) { it.relaysNorm() }
        if (relays.isEmpty()) return Load.RelaysSilent
        val filter = Filter(kinds = listOf(GitRepositoryStateEvent.KIND), authors = membership.confirmedMaintainers, tags = mapOf("d" to listOf(repository.dTag)))
        val found = account.client.fetchAllWithHooks(filters = relays.associateWith { listOf(filter) }, idleTimeoutMs = relayIdleMs) { _, _ -> true }
        found.events.forEach { (relay, event) -> cache.justConsume(event, relay, wasVerified = false) }
        if (!found.anyRelayServed) return Load.RelaysSilent
        val states =
            membership.confirmedMaintainers.mapNotNull { maintainer ->
                cache.getAddressableNoteIfExists(Address(GitRepositoryStateEvent.KIND, maintainer, repository.dTag))?.event as? GitRepositoryStateEvent
            }
        return Load.Loaded(
            Snapshot(
                repository = repository,
                announcements = announcements,
                isMaintainer = membership.isMaintainer(account.signer.pubKey),
                state = GitSignedState.latest(states)?.event,
                targets = GitMergeTargets.of(announcements),
            ),
        )
    }

    /** Signs [snapshot]'s state with [changes] made (a null commit removes the ref) and sends it to the repository's relays. */
    suspend fun sign(
        snapshot: Snapshot,
        changes: Map<String, String?>,
        head: String? = null,
    ): GitRepositoryStateEvent = publish(snapshot, edit(snapshot.state, snapshot.repository.dTag, changes, head)).first

    /**
     * Points [ref] at [commit] (null deletes it) in the signed state and on every GRASP server. The
     * servers already hold the commit: no objects are sent. When none of them took it, the state is
     * signed back as it was, so it doesn't promise what no server has.
     */
    suspend fun move(
        snapshot: Snapshot,
        ref: String,
        commit: String?,
    ): Moved {
        val targets = snapshot.targets.grasp
        require(targets.isNotEmpty()) { "no GRASP server to push to" }
        val (signed, accepted) = publish(snapshot, edit(snapshot.state, snapshot.repository.dTag, mapOf(ref to commit)))
        val errors =
            coroutineScope {
                targets
                    .map { target ->
                        async { target.cloneUrl to if (target.relay in accepted) push(target.cloneUrl, ref, commit) else "its relay refused the state" }
                    }.awaitAll()
            }
        val failed = errors.filter { it.second != null }
        if (failed.size == errors.size) publish(snapshot, edit(signed, snapshot.repository.dTag, mapOf(ref to snapshot.commitOf(ref))))
        return Moved(errors.filter { it.second == null }.map { it.first }, failed.map { "${it.first}: ${it.second}" })
    }

    /** Why [cloneUrl] doesn't have [ref] at [commit] after pushing it there; null when it does. */
    private suspend fun push(
        cloneUrl: String,
        ref: String,
        commit: String?,
    ): String? {
        var error: String? = null
        repeat(ATTEMPTS) { attempt ->
            if (attempt > 0) delay(settleMs)
            try {
                val advertised = git.advertisement(cloneUrl)
                val current = advertised.refs[ref]
                if (current == commit) return null
                val report = git.push(cloneUrl, listOf(GitRefUpdate(ref, current ?: GIT_ZERO_OID, commit ?: GIT_ZERO_OID)), emptyList(), advertised)
                // Trust the refs, not the report: a server can say ok and keep the old tip.
                if (report.isSuccess && git.advertisement(cloneUrl).refs[ref] == commit) return null
                error = report.describe().ifBlank { "the server kept $ref as it was" }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: e::class.simpleName
            }
        }
        return error ?: "not pushed"
    }

    /** Signs [template] and sends it to the repository's relays and, unless it is private (GRASP-08), the outbox; and which took it. */
    private suspend fun publish(
        snapshot: Snapshot,
        template: EventTemplate<GitRepositoryStateEvent>,
    ): Pair<GitRepositoryStateEvent, Set<NormalizedRelayUrl>> {
        val state = account.signer.sign(template)
        val own = snapshot.announcements.flatMapTo(HashSet()) { it.relaysNorm() } + snapshot.targets.grasp.map { it.relay }
        val accepted =
            account.client
                .publishAndCollectResults(state, own, timeoutInSeconds = publishTimeoutS, transportRetries = publishRetries)
                .filterValues { it.accepted }
                .keys
        if (accepted.isEmpty()) throw IllegalStateException("none of the repository's relays took the signed state")
        cache.justConsumeMyOwnEvent(state)
        if (snapshot.announcements.none { it.isPrivate() }) account.client.publish(state, account.outboxRelays.flow.value - own)
        return state to accepted
    }

    companion object {
        private const val RELAY_IDLE_MS = 5_000L
        private const val PUBLISH_TIMEOUT_S = 15L
        private const val ATTEMPTS = 3

        /**
         * [previous] with [changes] made to its refs (a null commit removes one) and HEAD on [head]
         * when given; everything else is kept as signed. Dated after [previous] so it replaces it, and
         * after [notBefore], a state that lists nothing to keep but would still win over an older one.
         * A tag that moves or goes takes along the peeled entry ngit writes for it.
         */
        fun edit(
            previous: GitRepositoryStateEvent?,
            dTag: String,
            changes: Map<String, String?>,
            head: String? = null,
            now: Long = TimeUtils.now(),
            notBefore: Long = 0,
        ): EventTemplate<GitRepositoryStateEvent> {
            val kept = previous?.refs().orEmpty().filter { it.name !in changes && it.name.removeSuffix(PEELED_SUFFIX) !in changes }
            val changed = changes.mapNotNull { (name, commit) -> commit?.let { RefTag(name, it, emptyList()) } }
            return GitRepositoryStateEvent.build(
                dTag = dTag,
                refs = kept + changed,
                head = head ?: previous?.head(),
                createdAt = maxOf(now, (previous?.createdAt ?: 0) + 1, notBefore + 1),
            ) {
                previous?.tags?.forEach { tag ->
                    if (tag.isNotEmpty() && tag[0] != "d" && tag[0] != HeadTag.TAG_NAME && !RefTag.isRefTag(tag)) add(tag)
                }
            }
        }
    }
}
