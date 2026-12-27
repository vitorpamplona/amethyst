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
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.nip34Git.GitPrivateRepositoryAuth
import com.vitorpamplona.amethyst.commons.nip34Git.authority.GitAuthority
import com.vitorpamplona.amethyst.commons.nip34Git.repository.GitRepositoryReference
import com.vitorpamplona.amethyst.commons.nip34Git.repository.repositoryRelays
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.anyRelayServed
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.decodeEventIdAsHexOrNull
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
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
import java.nio.file.Files
import java.nio.file.Path

/**
 * Shared, protocol-free glue for the `amy git` (NIP-34) sub-verbs — address /
 * event-id parsing, cache-first fetch helpers, relay routing, and the read-side
 * summaries. Every real Nostr piece lives in quartz's `nip34Git` package; this
 * object only parses CLI input and shapes the `--json` result maps.
 */
object GitSupport {
    const val REPOSITORY_FORMS = "give an naddr, a nostr:// clone URL, npub:identifier or 30617:pubkey:identifier"

    /** How long a relay may stay silent on a repository's announcement before the stored copy answers. */
    private const val ANNOUNCEMENT_IDLE_MS = 4_000L

    private const val UNIX_TYPE_MASK = 0xF000
    private const val UNIX_FIFO = 0x1000
    private const val UNIX_FILE = 0x8000
    private const val UNIX_SOCKET = 0xC000

    /** How far a comment is followed up to the item, then the repository, it is about. */
    private const val MAX_PARENTS = 4

    /** The repository [input] names, in any form [GitRepositoryReference] reads, with the relays it says to ask. */
    fun repositoryRef(input: String): GitRepositoryReference? = GitRepositoryReference.parse(input)

    /** The REPO positional at [index]; anything that names no repository is `bad_args`. */
    fun requireRepository(
        args: Args,
        index: Int = 0,
    ): GitRepositoryReference {
        val input = args.positional(index, "repository")
        return requireNotNull(repositoryRef(input)) { "'$input' is not a repository: $REPOSITORY_FORMS" }
    }

    /** An event as typed (note / nevent / hex) and the relays and author its nevent names. */
    class EventRef(
        val input: String,
        val id: String,
        val relays: Set<NormalizedRelayUrl> = emptySet(),
    )

    /** Decode a `note1…` / `nevent1…` / 64-hex event reference to its raw event id. */
    fun resolveEventId(input: String): String? = decodeEventIdAsHexOrNull(input.trim().removePrefix("nostr:"))

    /** [resolveEventId], keeping the relays a nevent names. */
    fun eventRef(input: String): EventRef? {
        val id = resolveEventId(input) ?: return null
        val nevent = Nip19Parser.uriToRoute(input.trim())?.entity as? NEvent
        return EventRef(input, id, nevent?.relay.orEmpty().toSet())
    }

    /** The event positional at [index], called [name] in the error; anything else is `bad_args`. */
    fun requireEventRef(
        args: Args,
        index: Int,
        name: String,
    ): EventRef {
        val input = args.positional(index, name)
        return requireNotNull(eventRef(input)) { "expected a note/nevent/64-hex $name, got '$input'" }
    }

    /** The `["a", …]` coordinate value of a repository announcement (`30617:pubkey:identifier`). */
    fun repoCoordinate(addr: Address): String = Address.assemble(GitRepositoryEvent.KIND, addr.pubKeyHex, addr.dTag)

    /**
     * The newest announcement (kind 30617) of [addr], asked of the query relays, [hints] and the
     * relays the stored copy names: an announcement is replaced whenever its owner edits it, so a
     * stored one is only the answer when none of them has a newer one or none answers.
     */
    suspend fun fetchRepo(
        ctx: Context,
        addr: Address,
        args: Args,
        hints: Collection<NormalizedRelayUrl> = emptyList(),
    ): GitRepositoryEvent? {
        val filter =
            Filter(
                kinds = listOf(GitRepositoryEvent.KIND),
                authors = listOf(addr.pubKeyHex),
                tags = mapOf("d" to listOf(addr.dTag)),
                limit = 1,
            )

        suspend fun stored() = ctx.store.query<GitRepositoryEvent>(filter).maxByOrNull { it.createdAt }
        val relays = RawEventSupport.queryTargets(ctx, args) + hints + stored()?.repositoryRelays().orEmpty()
        ctx.drain(relays.associateWith { listOf(filter) }, ANNOUNCEMENT_IDLE_MS)
        return stored()
    }

    /**
     * Cache-first fetch of any event by its raw [idHex] (an event never changes), asking the query
     * relays and [hints] only on a store miss. Used to resolve the patch / PR / issue a
     * status, comment, or thread view targets.
     */
    suspend fun fetchEvent(
        ctx: Context,
        idHex: String,
        args: Args,
        hints: Collection<NormalizedRelayUrl> = emptyList(),
    ): Event? {
        val filter = Filter(ids = listOf(idHex), limit = 1)
        ctx.store
            .query<Event>(filter)
            .firstOrNull()
            ?.let { return it }
        PrivateNotes.refuseToAsk(ctx, idHex)
        val relays = RawEventSupport.queryTargets(ctx, args) + hints
        ctx.drain(relays.associateWith { listOf(filter) })
        return ctx.store.query<Event>(filter).firstOrNull()
    }

    suspend fun fetchEvent(
        ctx: Context,
        ref: EventRef,
        args: Args,
    ): Event? = fetchEvent(ctx, ref.id, args, ref.relays)

    /** The repository [event] belongs to, and its announcement when one was found. */
    class Home(
        val address: Address?,
        val lead: GitRepositoryEvent?,
        /** Where [event] or its announcement was said to be. */
        val hints: Set<NormalizedRelayUrl>,
    )

    /**
     * The repository [event] belongs to: the one it names, or the one its thread's issue, patch or
     * PR does. A comment, a review or a label names only the item it is about, so that is fetched.
     */
    suspend fun homeOf(
        ctx: Context,
        event: Event,
        args: Args,
        hints: Set<NormalizedRelayUrl> = emptySet(),
    ): Home {
        val address = addressFor(ctx, event, args, hints) ?: return Home(null, null, hints)
        return Home(address, if (event is GitRepositoryEvent) event else fetchRepo(ctx, address, args, hints), hints)
    }

    private suspend fun addressFor(
        ctx: Context,
        event: Event,
        args: Args,
        hints: Set<NormalizedRelayUrl>,
    ): Address? {
        var current = event
        repeat(MAX_PARENTS) {
            if (current is GitRepositoryEvent) return current.address()
            repositoryOf(current)?.let { return Address(it.kind, it.pubKeyHex, it.dTag) }
            (current as? CommentEvent)?.rootAddress()?.firstOrNull { it.kind == GitRepositoryEvent.KIND }?.let { return it }
            val parent = parentIdOf(current)?.takeIf { it != current.id } ?: return null
            current = fetchEvent(ctx, parent, args, hints) ?: return null
        }
        return null
    }

    /** The event whose thread [event] is in, for one that doesn't name its repository. */
    internal fun parentIdOf(event: Event): String? =
        when (event) {
            is CommentEvent -> event.rootEventIds().firstOrNull() ?: event.replyEventIds().firstOrNull()
            is GitReviewEvent -> event.reviewedEventId()
            is LabelEvent -> event.labeledEvents().firstOrNull()
            else -> event.gitThreadRootId()
        }

    /** The repository this issue / patch / PR / status refers to, as an [ATag] (or null). */
    fun repositoryOf(event: Event): ATag? =
        when (event) {
            is GitIssueEvent -> event.repository()
            is GitPatchEvent -> event.repository()
            is GitPullRequestEvent -> event.repository()
            is GitPullRequestUpdateEvent -> event.repository()
            is GitStatusEvent -> event.repository()
            else -> null
        }

    /**
     * Where to deliver a collaboration event: the explicit `--relay` flag, else the repository's
     * own relays (the NIP-34 monitored set, or its GRASP servers'), else [hints], where the item was
     * said to be, else the account outbox. [repo] is the fetched announcement, or null when it
     * couldn't be resolved.
     *
     * A private repository's events (GRASP-08) never fall back to the outbox: with nowhere of its
     * own to go, the command fails before anything is sent.
     */
    suspend fun deliveryTargets(
        ctx: Context,
        repo: GitRepositoryEvent?,
        args: Args,
        hints: Set<NormalizedRelayUrl> = emptySet(),
    ): Set<NormalizedRelayUrl> {
        val flag = RawEventSupport.relayFlag(args)
        if (flag.isNotEmpty()) return flag
        val advertised = repo?.repositoryRelays().orEmpty()
        if (advertised.isNotEmpty()) return advertised
        if (repo?.isPrivate() == true) throw CliFailure("no_relays", "the private repository ${repo.dTag()} names no relay of its own; pass --relay")
        if (repo == null && hints.isNotEmpty()) return hints
        // Falling back to the account outbox: the repo couldn't be resolved or
        // advertises no relays, so a maintainer watching only the repo's NIP-34
        // relays may never see this event. Say so instead of reporting silent success.
        System.err.println(
            "[git] warning: no repository relays known — delivering to your outbox. " +
                "A maintainer watching only the repo's relays may not see this; pass --relay to target them.",
        )
        return ctx.outboxRelays()
    }

    /**
     * Where an event about something in [home] goes: [deliveryTargets] of its repository. One whose
     * repository is known but whose announcement isn't may be private, so it is sent only where it
     * was said to be, never to the outbox.
     */
    suspend fun deliveryTargets(
        ctx: Context,
        home: Home,
        args: Args,
    ): Set<NormalizedRelayUrl> {
        if (home.address != null && home.lead == null && home.hints.isEmpty() && RawEventSupport.relayFlag(args).isEmpty()) {
            throw CliFailure("not_found", "the announcement of ${home.address.toValue()} was not found, so it may be private: pass --relay to say where to send this")
        }
        return deliveryTargets(ctx, home.lead, args, home.hints)
    }

    /**
     * Where the deletion of the user's own event in [home] goes: where the event went, and for a
     * public repository the outbox too, since the app sends copies there.
     */
    suspend fun deletionTargets(
        ctx: Context,
        home: Home,
        args: Args,
    ): Set<NormalizedRelayUrl> {
        val targets = deliveryTargets(ctx, home, args)
        return if (home.lead?.isPrivate() == false && RawEventSupport.relayFlag(args).isEmpty()) targets + ctx.outboxRelays() else targets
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

    /**
     * The text positional at [index], `-` for stdin, or what is piped in when it is left out. Null
     * when there is neither. A terminal is never waited on; [name] says what is read in the notice a
     * silent pipe would otherwise hide.
     */
    fun text(
        args: Args,
        index: Int,
        name: String,
    ): String? {
        val typed = args.positionalOrNull(index)
        if (typed != null && typed != "-") return typed
        if (typed == null && !stdinIsPiped()) return null
        if (typed == null && System.`in`.available() == 0) System.err.println("[git] reading the $name from stdin (pass \"\" for none)")
        return System.`in`.readBytes().decodeToString()
    }

    /** Whether stdin is a pipe or a file: a terminal or `/dev/null` holds no text anyone meant to send. */
    private fun stdinIsPiped(): Boolean =
        try {
            val type = (Files.getAttribute(Path.of("/dev/stdin"), "unix:mode") as Int) and UNIX_TYPE_MASK
            type == UNIX_FIFO || type == UNIX_FILE || (type == UNIX_SOCKET && System.`in`.available() > 0)
        } catch (_: Exception) {
            System.console() == null && System.`in`.available() > 0
        }

    /** `--imeta 'URL k=v'|…`: the attachments [text] links. One it doesn't is a mistake, since no client would show it. */
    fun imetas(
        args: Args,
        text: String,
    ): List<IMetaTag> =
        args.flag("imeta")?.split('|')?.map(NotePostFlags::parseImeta).orEmpty().onEach {
            require(it.url in text) { "--imeta ${it.url} is not linked in the text" }
        }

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

    /**
     * Where to READ a repo's collaboration events from: the account's query
     * relays (explicit `--relay`, else outbox, else bootstrap) UNION the repo
     * announcement's own relays — the NIP-34 monitored set where
     * patches/issues/statuses actually live — and [hints]. Without the union, a repo hosted on
     * GRASP/git-specific relays (which general relays don't mirror) reads empty.
     */
    suspend fun readTargets(
        ctx: Context,
        repo: GitRepositoryEvent?,
        args: Args,
        hints: Collection<NormalizedRelayUrl> = emptyList(),
    ): Set<NormalizedRelayUrl> = RawEventSupport.queryTargets(ctx, args) + repo?.repositoryRelays().orEmpty() + hints

    /**
     * The [GitAuthority] over the announcements filed under [repository]'s identifier, drained from
     * the repository's relays: whose coordinates an issue, status or patch is also filed under,
     * the same judge the app reads from its cache. [lead] is the announcement already fetched.
     */
    suspend fun authorityFor(
        ctx: Context,
        repository: Address,
        lead: GitRepositoryEvent?,
        args: Args,
        hints: Collection<NormalizedRelayUrl> = emptyList(),
    ): GitAuthority {
        val filter = Filter(kinds = listOf(GitRepositoryEvent.KIND), tags = mapOf("d" to listOf(repository.dTag)))
        ctx.drain(readTargets(ctx, lead, args, hints).associateWith { listOf(filter) })
        val announcements =
            (ctx.store.query<GitRepositoryEvent>(filter) + listOfNotNull(lead))
                .groupBy { it.pubKey }
                .mapValues { (_, events) -> events.maxBy { it.createdAt } }
        return GitAuthority.of(mapOf(repository.dTag to announcements))
    }

    /** A repository as its maintainers see it: every announcement under the identifier, who counts, where it lives and its signed states. */
    class LoadedRepository(
        val lead: GitRepositoryEvent?,
        val announcements: Map<HexKey, GitRepositoryEvent>,
        val membership: GitRepositoryMembership,
        /** The read targets plus every confirmed announcement's relays. */
        val relays: Set<NormalizedRelayUrl>,
        val states: List<GitRepositoryStateEvent>,
        val authority: GitAuthority,
        /** Whether one of the repository's own relays (or, with none known, any relay asked) answered for the states. */
        val statesAnswered: Boolean,
    ) {
        /** GRASP-08: its git requests carry a NIP-98 header and its events stay on its own relays. */
        val isPrivate get() = membership.confirmedAnnouncements.any { it.isPrivate() }

        /** The NIP-98 signer for a private repository's git requests, else null. */
        fun httpAuth(ctx: Context): GitHttpAuth? = if (isPrivate) GitHttpAuth(ctx.signer) else null
    }

    /**
     * Loads the repository at [address]: its announcements (the membership decides whose count),
     * then the confirmed maintainers' signed states, drained together with [extraFilters] from
     * the repository's relays. Null when no announcement resolves.
     */
    suspend fun loadRepository(
        ctx: Context,
        address: Address,
        args: Args,
        idleMs: Long,
        extraFilters: List<Filter> = emptyList(),
        hints: Collection<NormalizedRelayUrl> = emptyList(),
    ): LoadedRepository? {
        val lead = fetchRepo(ctx, address, args, hints)
        val readRelays = readTargets(ctx, lead, args, hints)
        val announcementFilter = Filter(kinds = listOf(GitRepositoryEvent.KIND), tags = mapOf("d" to listOf(address.dTag)))
        ctx.drain(readRelays.associateWith { listOf(announcementFilter) }, idleMs)
        val announcements =
            ctx.store
                .query<GitRepositoryEvent>(announcementFilter)
                .groupBy { it.pubKey }
                .mapValues { (_, events) -> events.maxBy { it.createdAt } }
        val membership = GitRepositoryMembership.resolveFromLead(address.pubKeyHex, address.dTag, announcements) ?: return null
        val own = membership.confirmedAnnouncements.flatMapTo(HashSet()) { it.repositoryRelays() }
        val relays = readRelays + own
        val stateFilter = Filter(kinds = listOf(GitRepositoryStateEvent.KIND), authors = membership.confirmedMaintainers, tags = mapOf("d" to listOf(address.dTag)))
        val answers = ctx.drainResult(relays.associateWith { listOf(stateFilter) + extraFilters }, idleMs).doneReasons
        return LoadedRepository(
            lead = lead,
            announcements = announcements,
            membership = membership,
            relays = relays,
            states = ctx.store.query<GitRepositoryStateEvent>(stateFilter),
            authority = GitAuthority.of(mapOf(address.dTag to announcements)),
            statesAnswered = answers.filterKeys { own.isEmpty() || it in own }.anyRelayServed(),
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

    /** Parse a `--flag a,b,c` CSV flag into a trimmed, non-empty list. */
    fun csv(
        args: Args,
        key: String,
    ): List<String> =
        args
            .flag(key)
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()

    /**
     * Parse a `--flag name=commit,other=commit` CSV of `key=value` pairs (used
     * for `git state --branch`/`--tag`). An entry without `=` is a bad-args
     * error so a typo can't silently drop a ref.
     */
    fun keyValueCsv(
        args: Args,
        key: String,
    ): List<Pair<String, String>> =
        csv(args, key).map { entry ->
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
