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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.nip34Git.authority.GitAuthority
import com.vitorpamplona.amethyst.commons.nip34Git.state.GitCurrentState
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.FetchAllResult
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip34Git.git.GitHttpAuth
import com.vitorpamplona.quartz.nip34Git.gitThreadRootId
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestUpdateEvent
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryMembership
import com.vitorpamplona.quartz.nip34Git.state.GitRepositoryStateEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusEvent

/**
 * Shared, protocol-free glue for the `amy git` (NIP-34) sub-verbs — event-id
 * parsing, loading a repository or an event, relay routing, and the read-side
 * summaries. Every real Nostr piece lives in quartz's `nip34Git` package; this
 * object only parses CLI input and shapes the `--json` result maps.
 */
object GitSupport {
    /** Decode a `note1…` / `nevent1…` / 64-hex event reference to its raw event id. */
    fun resolveEventId(input: String): String? = RawEventSupport.eventIdOrNull(input)

    /** The `["a", …]` coordinate value of a repository announcement (`30617:pubkey:identifier`). */
    fun repoCoordinate(addr: Address): String = Address.assemble(GitRepositoryEvent.KIND, addr.pubKeyHex, addr.dTag)

    /**
     * Cache-first fetch of any event by its raw [idHex], draining the query
     * relays only on a store miss. Used to resolve the patch / PR / issue a
     * status, comment, or thread view targets: an event looked up by id never changes.
     * [hints] and [author]'s own relays are asked too, unless `--relay` says where to look.
     */
    suspend fun fetchEvent(
        ctx: Context,
        idHex: String,
        args: Args,
        hints: Set<NormalizedRelayUrl> = emptySet(),
        author: HexKey? = null,
    ): Event? {
        val filter = Filter(ids = listOf(idHex), limit = 1)
        ctx.store
            .query<Event>(filter)
            .firstOrNull()
            ?.let { return it }
        ctx.drain(relaysToAsk(ctx, args, hints, author).associateWith { listOf(filter) })
        return ctx.store.query<Event>(filter).firstOrNull()
    }

    /**
     * Where to look for a repository or an event nobody has shown us yet: `--relay` alone when given,
     * else the usual relays, its [hints] and its [author]'s write relays.
     */
    suspend fun relaysToAsk(
        ctx: Context,
        args: Args,
        hints: Set<NormalizedRelayUrl> = emptySet(),
        author: HexKey? = null,
    ): Set<NormalizedRelayUrl> {
        val usual = RawEventSupport.queryTargets(ctx, args)
        if (RawEventSupport.relayFlag(args).isNotEmpty()) return usual
        val own = author?.let { EventLocator.authorOutboxRelays(NoteSupport.access(ctx), it, RELAY_IDLE_MS) }.orEmpty()
        return usual + hints + own
    }

    /** The repository this issue / patch / PR / status refers to, as an [ATag] (or null). */
    fun repositoryOf(event: Event): ATag? =
        when (event) {
            is GitIssueEvent -> event.repository()
            is GitPatchEvent -> event.repository()
            is GitPullRequestEvent -> event.repository()
            is GitPullRequestUpdateEvent -> event.repository()
            is GitStatusEvent -> event.repository()
            is GitRepositoryEvent -> ATag(event.kind, event.pubKey, event.dTag(), null)
            else -> null
        }

    /**
     * The issue, patch or pull request whose discussion [event] is part of: itself, the item a
     * status or update is about, or the root of a comment, whichever client wrote it (nak names the
     * root by id only). Null when [event] belongs to none, or its item can't be found.
     */
    suspend fun itemOf(
        ctx: Context,
        event: Event,
        args: Args,
    ): Event? {
        val root = if (event is CommentEvent) event.rootEventIds().lastOrNull() else event.gitThreadRootId()
        return if (root == null || root == event.id) event.takeIf { root != null } else fetchEvent(ctx, root, args)
    }

    /**
     * The repository [event] belongs to: the one it names, or its item does. A comment on the
     * repository itself names it as its root address.
     */
    suspend fun locatorOf(
        ctx: Context,
        event: Event,
        args: Args,
    ): RepoLocator? {
        val named =
            repositoryOf(event)
                ?: (event as? CommentEvent)?.rootAddress()?.firstOrNull { it.kind == GitRepositoryEvent.KIND }?.let { ATag(it.kind, it.pubKeyHex, it.dTag, null) }
                ?: itemOf(ctx, event, args)?.takeIf { it.id != event.id }?.let(::repositoryOf)
        return named?.let { RepoLocator(Address(it.kind, it.pubKeyHex, it.dTag), setOfNotNull(it.relay)) }
    }

    /** [load] for the repository [event] belongs to, or null when it names none. */
    suspend fun repositoryFor(
        ctx: Context,
        event: Event,
        args: Args,
    ): LoadedRepository? = locatorOf(ctx, event, args)?.let { load(ctx, it, args) }

    /**
     * Where to deliver a collaboration event: the repo announcement's advertised
     * `relays` (the NIP-34 monitored set), else the explicit `--relay` flag, else
     * the account outbox. [repo] is the fetched announcement, or null when it
     * couldn't be resolved.
     */
    suspend fun deliveryTargets(
        ctx: Context,
        repo: GitRepositoryEvent?,
        args: Args,
    ): Set<NormalizedRelayUrl> {
        val flag = RawEventSupport.relayFlag(args)
        if (flag.isNotEmpty()) return flag
        val advertised =
            repo
                ?.relays()
                ?.mapNotNull { RelayUrlNormalizer.normalizeOrNull(it) }
                ?.toSet()
                .orEmpty()
        if (advertised.isNotEmpty()) return advertised
        // Falling back to the account outbox: the repo couldn't be resolved or
        // advertises no relays, so a maintainer watching only the repo's NIP-34
        // relays may never see this event. Say so instead of reporting silent success.
        Output.warn(
            "[git] no repository relays known — delivering to your outbox. " +
                "A maintainer watching only the repo's relays may not see this; pass --relay to target them.",
        )
        return ctx.outboxRelays()
    }

    /** A repository as its maintainers see it: every announcement under the identifier, who counts, where it lives and its signed states. */
    class LoadedRepository(
        val address: Address,
        /** The announcement at [address]; null when no relay and not the store has it. */
        val lead: GitRepositoryEvent?,
        val announcements: Map<HexKey, GitRepositoryEvent>,
        /** Null exactly when [lead] is. */
        val membership: GitRepositoryMembership?,
        /** Where its events are read: the relays asked for the announcement plus those the confirmed announcements name. */
        val relays: Set<NormalizedRelayUrl>,
        /** The maintainers' newest state, and whether it is sure to be the current one. */
        val state: GitCurrentState,
        /** The relays that answered when asked for the states (or the verb's own filters). */
        val statesAnswered: Set<NormalizedRelayUrl>,
        val authority: GitAuthority,
        /** No relay answered for the announcement: this is the copy in the store, which may be old. */
        val stale: Boolean,
        /** Which relay returned which of the repository's announcements and states. */
        val seen: List<Pair<NormalizedRelayUrl, Event>>,
        /** The relays that answered, with or without an event. */
        val answered: Set<NormalizedRelayUrl>,
    ) {
        /** What a relay returned just now, not what was merely stored. */
        val served: List<Event> get() = seen.map { it.second }.distinctBy { it.id }

        val confirmed: List<GitRepositoryEvent> get() = membership?.confirmedAnnouncements.orEmpty()

        /** GRASP-08: its git requests carry a NIP-98 header and its events stay on its own relays. */
        val isPrivate get() = confirmed.any { it.isPrivate() }

        /** The NIP-98 signer for a private repository's git requests, else null. */
        fun httpAuth(ctx: Context): GitHttpAuth? = if (isPrivate) GitHttpAuth(ctx.signer) else null

        /** `stale: true` for the result of a verb that had to use the stored announcement, or a state that may not be the current one. */
        val staleField: Map<String, Any?> get() = if (stale || !state.isCurrent) mapOf("stale" to true) else emptyMap()

        fun requireLead(text: String): GitRepositoryEvent = lead ?: throw GitFailure("not_found", "no repository announcement found for $text")
    }

    /** Small queries: a relay quiet this long has nothing more to send. */
    const val RELAY_IDLE_MS = 3_000L

    /** Longer for a verb that signs a new state over the current one: it is refused without every relay's answer. */
    const val CURRENT_STATE_IDLE_MS = 10_000L

    /**
     * Loads the repository at [locator] as it is on relays now: the stored copy counts only when no
     * relay answers, and then says so on stderr. The announcements come first (they decide who
     * counts and may name relays not asked yet), then with [withStates] or [extraFilters] the
     * maintainers' states and whatever else the verb reads from the repository's relays.
     *
     * `--relay` replaces where the announcement is looked for; the relays it names are read all the same.
     */
    suspend fun load(
        ctx: Context,
        locator: RepoLocator,
        args: Args,
        withStates: Boolean = false,
        extraFilters: List<Filter> = emptyList(),
        stateIdleMs: Long = RELAY_IDLE_MS,
    ): LoadedRepository {
        val address = locator.address
        val leadFilter = Filter(kinds = listOf(GitRepositoryEvent.KIND), authors = listOf(address.pubKeyHex), tags = mapOf("d" to listOf(address.dTag)))
        val sameNameFilter = Filter(kinds = listOf(GitRepositoryEvent.KIND), tags = mapOf("d" to listOf(address.dTag)))

        suspend fun announcements() = GitRepositoryMembership.latestByAuthor(ctx.store.query<GitRepositoryEvent>(sameNameFilter), address.dTag)

        fun membershipOf(byAuthor: Map<HexKey, GitRepositoryEvent>) = GitRepositoryMembership.resolveFromLead(address.pubKeyHex, address.dTag, byAuthor)

        val seen = ArrayList<Pair<NormalizedRelayUrl, Event>>()
        val answered = HashSet<NormalizedRelayUrl>()

        suspend fun ask(
            filters: Map<NormalizedRelayUrl, List<Filter>>,
            idleMs: Long = RELAY_IDLE_MS,
        ): FetchAllResult =
            ctx.drainResult(filters, idleMs).also {
                seen += it.events
                answered += it.answered()
            }

        val flag = RawEventSupport.relayFlag(args)
        val cached = announcements()[address.pubKeyHex]?.takeIf { flag.isEmpty() }?.relaysNorm().orEmpty()
        val asked = relaysToAsk(ctx, args, locator.hints, address.pubKeyHex) + cached
        val first = ask(asked.associateWith { listOf(leadFilter, sameNameFilter) })
        var served = first.anyRelayServed
        var byAuthor = announcements()

        val named = membershipOf(byAuthor)?.confirmedAnnouncements.orEmpty().flatMapTo(LinkedHashSet()) { it.relaysNorm() } - asked
        if (named.isNotEmpty()) {
            served = ask(named.associateWith { listOf(leadFilter, sameNameFilter) }).anyRelayServed || served
            byAuthor = announcements()
        }
        val lead = byAuthor[address.pubKeyHex]
        val membership = membershipOf(byAuthor)
        val ownRelays = membership?.confirmedAnnouncements.orEmpty().flatMapTo(LinkedHashSet()) { it.relaysNorm() }
        val relays = asked + ownRelays
        val stale = lead != null && !served
        if (stale) Output.warn("[git] no relay answered for ${address.toValue()}: using the copy stored here, which may be old")

        val stateFilter = membership?.let { Filter(kinds = listOf(GitRepositoryStateEvent.KIND), authors = it.confirmedMaintainers, tags = mapOf("d" to listOf(address.dTag))) }
        val more = listOfNotNull(stateFilter.takeIf { withStates }) + extraFilters
        val result = if (more.isEmpty()) null else ask(relays.associateWith { more }, stateIdleMs)
        val statesAnswered = result?.answered().orEmpty()
        val state =
            if (withStates && stateFilter != null) {
                GitCurrentState.of(statesIn(seen, stateFilter), ctx.store.query<GitRepositoryStateEvent>(stateFilter), ownRelays, statesAnswered)
            } else {
                GitCurrentState.NOT_ASKED
            }
        if (!state.isCurrent && !stale) Output.warn("[git] ${whyNotCurrent(state)}: what the maintainers signed may be newer than what is used here")
        return LoadedRepository(
            address = address,
            lead = lead,
            announcements = byAuthor,
            membership = membership,
            relays = relays,
            state = state,
            statesAnswered = statesAnswered,
            authority = GitAuthority.of(mapOf(address.dTag to byAuthor)),
            stale = stale,
            seen = seen,
            answered = answered,
        )
    }

    private const val EOSE = "eose"

    private fun FetchAllResult.answered(): Set<NormalizedRelayUrl> = doneReasons.filterValues { it == EOSE }.keys

    /** The states among [events] that [filter] asks for, each with its relay. */
    fun statesIn(
        events: List<Pair<NormalizedRelayUrl, Event>>,
        filter: Filter,
    ): List<Pair<NormalizedRelayUrl, GitRepositoryStateEvent>> = events.mapNotNull { (relay, event) -> (event as? GitRepositoryStateEvent)?.takeIf(filter::match)?.let { relay to it } }

    private fun whyNotCurrent(state: GitCurrentState): String =
        when {
            state.silentRelays.isNotEmpty() -> "no answer from ${state.silentRelays.joinToString(", ") { it.url }}"
            state.unanswered -> "no relay answered with the signed state"
            else -> "the newest state known here (${state.signed?.event?.id?.take(8)}…) is on none of the repository's relays"
        }

    /**
     * Stops a verb that signs a new state over [state] when that may not be the current one: the new
     * one would drop every branch and tag signed since. [allowStale] is the user's word that it is fine.
     */
    fun requireCurrent(
        state: GitCurrentState,
        allowStale: Boolean,
    ) {
        if (state.isCurrent || allowStale) return
        val remedy = if (state.undelivered && state.silentRelays.isEmpty() && !state.unanswered) "send it with `amy git sync`" else "try again"
        throw GitFailure(
            "timeout",
            "${whyNotCurrent(state)}, and a state signed now could undo what was signed since: $remedy, or pass --allow-stale to build on what is known",
            mapOf("silent_relays" to state.silentRelays.map { it.url }, "newest_known_state" to state.signed?.event?.id),
        )
    }

    /**
     * Parse a `--flag name=commit,other=commit` CSV of `key=value` pairs (used
     * for `git state --branch`/`--tag`). An entry without `=` is a bad-args
     * error so a typo can't silently drop a ref.
     */
    fun keyValueCsv(
        args: Args,
        key: String,
    ): List<Pair<String, String>> =
        args.listFlag(key).map { entry ->
            val idx = entry.indexOf('=')
            require(idx > 0 && idx < entry.length - 1) { "--$key expects name=commit pairs, got '$entry'" }
            entry.take(idx).trim() to entry.substring(idx + 1).trim()
        }

    /** The single-word status of a patch/PR/issue, derived from its status events. */
    fun statusLabel(kind: Int?): String =
        when (kind) {
            GitStatusEvent.KIND_OPEN -> "open"
            GitStatusEvent.KIND_APPLIED -> "applied"
            GitStatusEvent.KIND_CLOSED -> "closed"
            GitStatusEvent.KIND_DRAFT -> "draft"
            null -> "open"
            else -> "open"
        }

    /** A compact `--json`-friendly summary of an issue / patch / PR event. */
    fun targetSummary(event: Event): Map<String, Any?> {
        val base =
            mutableMapOf<String, Any?>(
                "event_id" to event.id,
                "kind" to event.kind,
                "author" to event.pubKey,
                "created_at" to event.createdAt,
            )
        when (event) {
            is GitIssueEvent -> {
                base["type"] = "issue"
                base["subject"] = event.subject()
                base["labels"] = event.topics()
            }

            is GitPatchEvent -> {
                base["type"] = "patch"
                base["subject"] = event.subject()
                base["commit"] = event.commit()
                base["parent_commit"] = event.parentCommit()
                base["root"] = event.isRoot()
            }

            is GitPullRequestEvent -> {
                base["type"] = "pull-request"
                base["subject"] = event.subject()
                base["current_commit"] = event.currentCommit()
                base["clone"] = event.cloneUrls()
                base["branch_name"] = event.branchName()
                base["labels"] = event.labels()
            }

            is GitPullRequestUpdateEvent -> {
                base["type"] = "pull-request-update"
                base["current_commit"] = event.currentCommit()
            }
        }
        return base
    }
}
