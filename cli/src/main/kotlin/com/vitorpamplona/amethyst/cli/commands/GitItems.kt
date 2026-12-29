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
import com.vitorpamplona.amethyst.commons.nip34Git.pr.GitPatchSeries
import com.vitorpamplona.amethyst.commons.nip34Git.pr.GitPullRequestRevisions
import com.vitorpamplona.amethyst.commons.nip34Git.pr.GitPullRequestTip
import com.vitorpamplona.amethyst.commons.nip34Git.status.GitStatuses
import com.vitorpamplona.amethyst.commons.nip34Git.title.GitItemTitles
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.ChunkedRelayReader
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PagedFetchResult
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip32Labeling.LabelEvent
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestUpdateEvent
import com.vitorpamplona.quartz.nip34Git.reply.GitReplyEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusAppliedEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusOpenEvent

/** Reading a repository's issues, patches and pull requests with what is threaded onto them. */
object GitItems {
    /** The most items one command looks through for a status or an id prefix. */
    const val SCAN_LIMIT = 2_000

    /** Idle timeout of the paged reads, tighter than `drainAllPages`' 30s so a dead relay can't stall a list. */
    const val READ_TIMEOUT_MS = 12_000L

    /** Max ids per tag filter: many relays cap tag-filter values around 100, so stay well under. */
    private const val ID_CHUNK = 50

    private const val NAMES_TIMEOUT_MS = 2_500L

    val STATUS_KINDS = listOf(GitStatusEvent.KIND_OPEN, GitStatusEvent.KIND_APPLIED, GitStatusEvent.KIND_CLOSED, GitStatusEvent.KIND_DRAFT)

    class Fetched(
        /** Newest first. */
        val items: List<Event>,
        /** Whether any relay answered. */
        val served: Boolean,
    )

    /** Up to [limit] of [repo]'s items of [kinds], filed under any confirmed member's announcement: nak files under one owner only. */
    suspend fun fetch(
        ctx: Context,
        repo: GitSupport.LoadedRepository,
        kinds: List<Int>,
        limit: Int,
        reader: ChunkedRelayReader = ChunkedRelayReader(repo.relays),
    ): Fetched {
        val coordinates = repo.authority.coordinatesToTag(repo.address).map { it.toValue() }
        val filter = Filter(kinds = kinds, tags = mapOf("a" to coordinates), limit = limit)
        var served = false
        val events = reader.read(listOf(listOf(filter))) { asked -> pages(ctx, reader, asked) { if (it.end in ANSWERED) served = true } }
        val items =
            events
                .filter { it.kind in kinds }
                .distinctBy { it.id }
                .sortedByDescending { it.createdAt }
        return Fetched(items.take(limit), served || items.isNotEmpty())
    }

    /** Every page of [filters]; a relay that lets one time out is no more asked by [reader]. */
    internal suspend fun pages(
        ctx: Context,
        reader: ChunkedRelayReader,
        filters: Map<NormalizedRelayUrl, List<Filter>>,
        onResult: (PagedFetchResult) -> Unit = {},
    ): List<Event> =
        ctx
            .drainAllPages(
                filters,
                idleTimeoutMs = READ_TIMEOUT_MS,
                onRelayResult = { relay, result ->
                    if (result.end in SILENT) reader.giveUpOn(relay)
                    onResult(result)
                },
            ).map { it.second }

    /** Says which relays' statuses and comments a list may lack. */
    fun warnSilent(reader: ChunkedRelayReader) {
        val silent = reader.gaveUpOn
        if (silent.isNotEmpty()) Output.warn("[git] no answer from ${silent.joinToString(", ") { it.url }}: what only they have is missing here")
    }

    /** What is threaded onto some items: their statuses, renames and labels by `e`, their comments and PR updates by `E`. */
    class Threads(
        private val events: List<Event>,
        private val authority: GitAuthority,
    ) {
        private val statuses = events.filterIsInstance<GitStatusEvent>()
        private val labels = events.filterIsInstance<LabelEvent>()
        private val updates = events.filterIsInstance<GitPullRequestUpdateEvent>().groupBy { it.parentPullRequestId() }

        @Suppress("DEPRECATION") // legacy kind:1622 replies still arrive.
        private val replies: Map<HexKey?, List<Event>> =
            events.filter { it is CommentEvent || it is GitReplyEvent }.groupBy { if (it is CommentEvent) it.rootEventIds().lastOrNull() else (it as GitReplyEvent).rootIssueOrPatch() }

        fun statusOf(item: Event): GitStatusEvent? =
            GitStatuses
                .latestAuthorised(statuses, item, authority)

        fun statusesOf(item: Event): List<GitStatusEvent> = statuses.filter { it.rootEventId() == item.id }.sortedBy { it.createdAt }

        fun repliesTo(item: Event): List<Event> = replies[item.id].orEmpty().sortedBy { it.createdAt }

        fun tipOf(item: GitPullRequestEvent): GitPullRequestTip = GitPullRequestRevisions.tipOf(item, updates[item.id].orEmpty(), authority)

        /** The latest title, a rename's when there is one, else the first line of the text for an item that has no subject. */
        fun titleOf(item: Event): String? =
            GitItemTitles.titleOf(item, labels.filter { label -> label.tags.any { it.size > 1 && it[0] == "e" && it[1] == item.id } }, authority)
                ?: firstLineOf(item)
    }

    /** What stands in for the title of an issue or pull request that has none. */
    internal fun firstLineOf(item: Event): String? =
        item
            .takeIf { it is GitIssueEvent || it is GitPullRequestEvent }
            ?.content
            ?.lineSequence()
            ?.map { it.trim() }
            ?.firstOrNull { it.isNotEmpty() }
            ?.take(MAX_TITLE)

    /** Everything threaded onto [items], paged so that a busy item's oldest status isn't cut off. */
    @Suppress("DEPRECATION") // legacy kind:1622 replies still arrive.
    suspend fun threadsOf(
        ctx: Context,
        reader: ChunkedRelayReader,
        items: List<Event>,
        authority: GitAuthority,
    ): Threads {
        val filters =
            items.map { it.id }.chunked(ID_CHUNK).map { ids ->
                listOf(
                    Filter(kinds = STATUS_KINDS + listOf(LabelEvent.KIND, GitReplyEvent.KIND), tags = mapOf("e" to ids)),
                    Filter(kinds = listOf(CommentEvent.KIND, GitPullRequestUpdateEvent.KIND), tags = mapOf("E" to ids)),
                )
            }
        val events = reader.read(filters) { asked -> pages(ctx, reader, asked) }
        return Threads(events.distinctBy { it.id }, authority)
    }

    /** The keys of [item] in a list or a thread, as its thread has changed them. */
    fun summary(
        item: Event,
        threads: Threads,
    ): Map<String, Any?> {
        val status = threads.statusOf(item)
        val applied = status as? GitStatusAppliedEvent
        val tip = (item as? GitPullRequestEvent)?.let { pr -> tipKeys(pr, threads.tipOf(pr)) }.orEmpty()
        return GitSupport.targetSummary(item) + tip +
            mapOf(
                "short_id" to item.id.take(SHORT_ID),
                "title" to threads.titleOf(item),
                "status" to GitSupport.statusLabel(status?.kind ?: GitStatusOpenEvent.KIND),
                "comment_count" to threads.repliesTo(item).size,
                "merge_commit" to applied?.mergeCommit(),
                "applied_as_commits" to applied?.appliedAsCommits().orEmpty(),
            )
    }

    /** Where a pull request is now: `current_commit` and `clone` are its tip's, `original_commit` what it opened with. */
    private fun tipKeys(
        pr: GitPullRequestEvent,
        tip: GitPullRequestTip,
    ): Map<String, Any?> =
        mapOf(
            "current_commit" to tip.commit,
            "clone" to tip.cloneUrls,
            "merge_base" to tip.mergeBase,
            "original_commit" to pr.currentCommit(),
            "tip_event_id" to tip.eventId,
        )

    /** Display names of [authors], asked of [relays] with little patience: a list must not wait for them. */
    suspend fun namesOf(
        ctx: Context,
        relays: Set<NormalizedRelayUrl>,
        authors: Set<HexKey>,
        args: Args,
    ): Map<HexKey, String> {
        if (authors.isEmpty()) return emptyMap()
        val everywhere = if (RawEventSupport.relayFlag(args).isEmpty()) relays + ctx.indexRelays() else relays
        val missing = authors.filter { nameOf(ctx, it) == null }
        if (missing.isNotEmpty()) {
            val filters = missing.chunked(NAMES_CHUNK).map { Filter(kinds = listOf(MetadataEvent.KIND), authors = it) }
            ctx.drain(everywhere.associateWith { filters }, NAMES_TIMEOUT_MS)
        }
        return authors.mapNotNull { author -> nameOf(ctx, author)?.let { author to it } }.toMap()
    }

    suspend fun metadataOf(
        ctx: Context,
        pubKey: HexKey,
    ): MetadataEvent? = ctx.store.query<MetadataEvent>(Filter(kinds = listOf(MetadataEvent.KIND), authors = listOf(pubKey), limit = 1)).firstOrNull()

    suspend fun nameOf(
        ctx: Context,
        pubKey: HexKey,
    ): String? = metadataOf(ctx, pubKey)?.contactMetaData()?.let { it.displayName ?: it.name }?.takeIf { it.isNotBlank() }

    /**
     * [root]'s series in order. ngit tags every patch with the root, but a client that only marks
     * `reply` threads each patch under the one before, so the chain is followed relay by relay
     * until it stops: a series is never applied or merged with its tail cut off.
     */
    suspend fun seriesOf(
        ctx: Context,
        root: GitPatchEvent,
        known: List<GitPatchEvent>,
        relays: Set<NormalizedRelayUrl>,
    ): List<GitPatchEvent> {
        val found = LinkedHashMap<String, GitPatchEvent>()

        fun belongs(patch: GitPatchEvent) =
            patch.id != root.id && patch.pubKey == root.pubKey && !patch.isCoverLetter() && !patch.isRootRevision() &&
                (patch.seriesRootId() == null || patch.seriesRootId() == root.id)
        known.filter(::belongs).forEach { found[it.id] = it }
        var chain = GitPatchSeries.chain(root, found.values)
        // ngit tags every patch with the root, so a series whose patches all carry it is complete.
        if (found.isNotEmpty() && found.values.all { it.seriesRootId() == root.id } && chain.size == found.size + 1) return chain
        repeat(MAX_SERIES_ROUNDS) {
            val last = chain.last()
            val next = Filter(kinds = listOf(GitPatchEvent.KIND), authors = listOf(root.pubKey), tags = mapOf("e" to listOf(last.id)))
            ctx.drain(relays.associateWith { listOf(next) }, GitSupport.RELAY_IDLE_MS)
            val before = found.size
            ctx.store
                .query<GitPatchEvent>(next)
                .filter(::belongs)
                .forEach { found[it.id] = it }
            val longer = GitPatchSeries.chain(root, found.values)
            if (found.size == before || longer.size == chain.size) return longer
            chain = longer
        }
        return chain
    }

    private val ANSWERED = setOf(PagedFetchResult.End.DRAINED, PagedFetchResult.End.LIMIT_REACHED)
    private val SILENT = setOf(PagedFetchResult.End.IDLE, PagedFetchResult.End.CANNOT_CONNECT)
    private const val MAX_SERIES_ROUNDS = 64
    private const val NAMES_CHUNK = 100
    internal const val SHORT_ID = 8
    private const val MAX_TITLE = 200
}
