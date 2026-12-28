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
import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.nip34Git.GitPrivateRepositoryAuth
import com.vitorpamplona.amethyst.commons.nip34Git.authority.GitAuthority
import com.vitorpamplona.amethyst.commons.nip34Git.repository.repositoryRelays
import com.vitorpamplona.amethyst.commons.nip34Git.state.GitCurrentState
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.FetchAllResult
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip32Labeling.LabelEvent
import com.vitorpamplona.quartz.nip34Git.git.GitHttpAuth
import com.vitorpamplona.quartz.nip34Git.git.GitHttpClient
import com.vitorpamplona.quartz.nip34Git.git.OkHttpGitTransport
import com.vitorpamplona.quartz.nip34Git.gitThreadRootId
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestUpdateEvent
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryMembership
import com.vitorpamplona.quartz.nip34Git.review.GitReviewEvent
import com.vitorpamplona.quartz.nip34Git.state.GitRepositoryStateEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusEvent
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag

/**
 * Shared, protocol-free glue for the `amy git` (NIP-34) sub-verbs — event-id
 * parsing, loading a repository or an event, relay routing, and the read-side
 * summaries. Every real Nostr piece lives in quartz's `nip34Git` package; this
 * object only parses CLI input and shapes the `--json` result maps.
 */
object GitSupport {
    /** How far a comment is followed up to the item it is about. */
    private const val MAX_PARENTS = 4

    /** Decode a `note1…` / `nevent1…` / 64-hex event reference to its raw event id. */
    fun resolveEventId(input: String): String? = RawEventSupport.eventIdOrNull(input)

    /** The `["a", …]` coordinate value of a repository announcement (`30617:pubkey:identifier`). */
    fun repoCoordinate(addr: Address): String = Address.assemble(GitRepositoryEvent.KIND, addr.pubKeyHex, addr.dTag)

    /**
     * Cache-first fetch of any event by its raw [idHex], draining the query
     * relays only on a store miss. Used to resolve the patch / PR / issue a
     * status, comment, or thread view targets: an event looked up by id never changes.
     * [hints] and [author]'s own relays are asked too, unless `--relay` says where to look.
     * The id of a note this account got in private is never asked for.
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
        PrivateNotes.refuseToAsk(ctx, idHex)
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

    /** The event whose thread [event] is in, whichever client wrote it (nak names a comment's root by id only). */
    private fun parentIdOf(event: Event): String? =
        when (event) {
            is CommentEvent -> event.rootEventIds().lastOrNull() ?: event.replyEventIds().firstOrNull()
            is GitReviewEvent -> event.reviewedEventId()
            is LabelEvent -> event.labeledEvents().firstOrNull()
            else -> event.gitThreadRootId()
        }

    /**
     * The issue, patch or pull request whose discussion [event] is part of: itself, the item a
     * status, update, review or label is about, or the root of a comment. Null when [event] belongs
     * to none, or its item can't be found.
     */
    suspend fun itemOf(
        ctx: Context,
        event: Event,
        args: Args,
        hints: Set<NormalizedRelayUrl> = emptySet(),
    ): Event? {
        var current = event
        repeat(MAX_PARENTS) {
            val parent = parentIdOf(current)
            if (parent == null || parent == current.id) return current.takeIf { parent != null }
            current = fetchEvent(ctx, parent, args, hints) ?: return null
            if (current.kind in GitAuthority.ITEM_KINDS) return current
        }
        return null
    }

    /**
     * The repository [event] belongs to: the one it names, or its item does. A comment on the
     * repository itself names it as its root address.
     */
    suspend fun locatorOf(
        ctx: Context,
        event: Event,
        args: Args,
        hints: Set<NormalizedRelayUrl> = emptySet(),
    ): RepoLocator? {
        val named =
            repositoryOf(event)
                ?: (event as? CommentEvent)?.rootAddress()?.firstOrNull { it.kind == GitRepositoryEvent.KIND }?.let { ATag(it.kind, it.pubKeyHex, it.dTag, null) }
                ?: itemOf(ctx, event, args, hints)?.takeIf { it.id != event.id }?.let(::repositoryOf)
        return named?.let { RepoLocator(Address(it.kind, it.pubKeyHex, it.dTag), hints + setOfNotNull(it.relay)) }
    }

    /** [load] for the repository [event] belongs to, or null when it names none. [hints] is where the event was said to be. */
    suspend fun repositoryFor(
        ctx: Context,
        event: Event,
        args: Args,
        hints: Set<NormalizedRelayUrl> = emptySet(),
    ): LoadedRepository? = locatorOf(ctx, event, args, hints)?.let { load(ctx, it, args) }

    /**
     * Where to deliver a collaboration event about something in [repo]: the explicit `--relay` flag,
     * else the repository's own relays (the NIP-34 monitored set, or its GRASP servers'), else the
     * account outbox. [repo] is null for an item that names no repository; then [hints], where the
     * item was said to be, come before the outbox.
     *
     * A private repository's events (GRASP-08) never fall back to the outbox: with nowhere of its own
     * to go, the command fails before anything is sent. One whose announcement wasn't found may be
     * private, so its events go only where it was said to be.
     */
    suspend fun deliveryTargets(
        ctx: Context,
        repo: LoadedRepository?,
        args: Args,
        hints: Set<NormalizedRelayUrl> = emptySet(),
    ): Set<NormalizedRelayUrl> {
        val flag = RawEventSupport.relayFlag(args)
        if (flag.isNotEmpty()) return flag
        val lead = repo?.lead
        val advertised = lead?.repositoryRelays().orEmpty()
        if (advertised.isNotEmpty()) return advertised
        if (repo != null && repo.isPrivate) throw CliFailure("no_relays", "the private repository ${repo.address.dTag} names no relay of its own; pass --relay")
        if (lead == null) {
            val said = hints + repo?.hints.orEmpty()
            if (said.isNotEmpty()) return said
            if (repo != null) throw CliFailure("not_found", "the announcement of ${repo.address.toValue()} was not found, so it may be private: pass --relay to say where to send this")
        }
        // Falling back to the account outbox: the item names no repository, or the
        // repository advertises no relays, so a maintainer watching only its NIP-34
        // relays may never see this event. Say so instead of reporting silent success.
        Output.warn(
            "[git] no repository relays known — delivering to your outbox. " +
                "A maintainer watching only the repo's relays may not see this; pass --relay to target them.",
        )
        return ctx.outboxRelays()
    }

    /**
     * Where the deletion of the user's own event in [repo] goes: where the event went, and for a
     * public repository the outbox too, since the app sends copies there.
     */
    suspend fun deletionTargets(
        ctx: Context,
        repo: LoadedRepository?,
        args: Args,
        hints: Set<NormalizedRelayUrl> = emptySet(),
    ): Set<NormalizedRelayUrl> {
        val targets = deliveryTargets(ctx, repo, args, hints)
        return if (repo?.lead != null && !repo.isPrivate && RawEventSupport.relayFlag(args).isEmpty()) targets + ctx.outboxRelays() else targets
    }

    /** Signs [template], sends it to [targets] and emits [fields] with its id, kind and acks. */
    suspend fun <T : Event> send(
        ctx: Context,
        template: EventTemplate<T>,
        targets: Set<NormalizedRelayUrl>,
        fields: Map<String, Any?>,
    ): Int {
        val signed = ctx.signer.sign(template)
        val ack = ctx.publish(signed, targets)
        RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
        Output.emit(mapOf("event_id" to signed.id, "kind" to signed.kind) + fields + RawEventSupport.ackFields(ack))
        return 0
    }

    /** Every `--imeta 'URL k=v'` (or `A|B`): the attachments of a text that is read later; check them with [requireLinked]. */
    fun imetas(args: Args): List<IMetaTag> = args.flagAll("imeta").flatMap { it.split('|') }.map(NotePostFlags::parseImeta)

    /** Fails on an attachment [text] doesn't link: no client would show it. */
    fun requireLinked(
        imetas: List<IMetaTag>,
        text: String,
    ) = imetas.forEach { if (it.url !in text) throw BadArgs("--imeta ${it.url} is not linked in the text") }

    /**
     * Where a repository's own announcement goes. A public one: its relays, `--relay` and, without
     * that flag, the outbox its owner's followers read. A private one (GRASP-08): its own relays
     * alone, or `no_relays` when it names none.
     */
    suspend fun announcementTargets(
        ctx: Context,
        tags: TagArray,
        args: Args,
    ): Set<NormalizedRelayUrl> {
        val draft = GitRepositoryEvent("", ctx.identity.pubKeyHex, 0, tags, "", "")
        val own = draft.repositoryRelays()
        if (draft.isPrivate()) {
            if (own.isEmpty()) throw CliFailure("no_relays", "a private repository's announcement goes only to its own relays: give it one with --relay or --grasp")
            return own
        }
        val flag = RawEventSupport.relayFlag(args)
        return own + flag.ifEmpty { ctx.outboxRelays() }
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
        /** Every confirmed maintainer's state that is known, when the states were asked for. */
        val states: List<GitRepositoryStateEvent>,
        /** Where whoever named the repository said it is. */
        val hints: Set<NormalizedRelayUrl>,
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
        val cached = announcements()[address.pubKeyHex]?.takeIf { flag.isEmpty() }?.repositoryRelays().orEmpty()
        val asked = relaysToAsk(ctx, args, locator.hints, address.pubKeyHex) + cached
        val first = ask(asked.associateWith { listOf(leadFilter, sameNameFilter) })
        var served = first.anyRelayServed
        var byAuthor = announcements()

        val named = membershipOf(byAuthor)?.confirmedAnnouncements.orEmpty().flatMapTo(LinkedHashSet()) { it.repositoryRelays() } - asked
        if (named.isNotEmpty()) {
            served = ask(named.associateWith { listOf(leadFilter, sameNameFilter) }).anyRelayServed || served
            byAuthor = announcements()
        }
        val lead = byAuthor[address.pubKeyHex]
        val membership = membershipOf(byAuthor)
        val ownRelays = membership?.confirmedAnnouncements.orEmpty().flatMapTo(LinkedHashSet()) { it.repositoryRelays() }
        val relays = asked + ownRelays
        val stale = lead != null && !served
        if (stale) Output.warn("[git] no relay answered for ${address.toValue()}: using the copy stored here, which may be old")

        val stateFilter = membership?.let { Filter(kinds = listOf(GitRepositoryStateEvent.KIND), authors = it.confirmedMaintainers, tags = mapOf("d" to listOf(address.dTag))) }
        val more = listOfNotNull(stateFilter.takeIf { withStates }) + extraFilters
        val result = if (more.isEmpty()) null else ask(relays.associateWith { more }, stateIdleMs)
        val statesAnswered = result?.answered().orEmpty()
        val states = if (withStates && stateFilter != null) ctx.store.query<GitRepositoryStateEvent>(stateFilter) else emptyList()
        val state =
            if (withStates && stateFilter != null) {
                GitCurrentState.of(statesIn(seen, stateFilter), states, ownRelays, statesAnswered)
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
            states = states,
            hints = locator.hints,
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
     * A git client for the repositories [announcements] describe: requests to a private one carry
     * this account's signed authorization, by the app's rule for which URLs may ask for it
     * ([GitPrivateRepositoryAuth]); every other server learns nothing about who asks.
     */
    fun gitClient(
        ctx: Context,
        announcements: Collection<GitRepositoryEvent>,
    ): GitHttpClient = GitHttpClient(OkHttpGitTransport { ctx.okhttp }, gitAuth(ctx, announcements))

    fun gitAuth(
        ctx: Context,
        announcements: Collection<GitRepositoryEvent>,
    ): GitHttpAuth? {
        val private = announcements.filter { it.isPrivate() }
        if (private.isEmpty() || ctx.anonymous) return null
        val known = EventCache()
        private.forEach { known.justConsume(it, null, true) }
        return GitPrivateRepositoryAuth(ctx.signer, known)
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
