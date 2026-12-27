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
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.gitRepo.dal.isFiledUnder
import com.vitorpamplona.amethyst.commons.gitRepo.dal.isSeriesRoot
import com.vitorpamplona.amethyst.commons.gitRepo.dal.repositoryCoordinateSet
import com.vitorpamplona.amethyst.commons.nip34Git.authority.GitAuthority
import com.vitorpamplona.amethyst.commons.nip34Git.ci.CiRunAttempt
import com.vitorpamplona.amethyst.commons.nip34Git.item.GitItemDetails
import com.vitorpamplona.amethyst.commons.nip34Git.item.GitThreadComment
import com.vitorpamplona.amethyst.commons.relayClient.gitRepo.RepositoryCiKinds
import com.vitorpamplona.amethyst.commons.relayClient.gitRepo.filterRepositoryItemEssentials
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip34Git.ci.jobResult.CiJobResultEvent
import com.vitorpamplona.quartz.nip34Git.gitThreadRootId
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent

/**
 * Read-side `amy git` verbs: a repository's issues, patches and pull requests as they stand now
 * (their latest title, labels, status and tip), one item's whole thread, and its CI runs. What
 * counts is decided by [GitItemDetails], the rules the app's screens use. All anonymous-capable.
 */
object GitReadCommands {
    /** Idle timeout for the list reads — tighter than `drainAllPages`' 30s default so a dead relay can't stall a list. */
    private const val READ_TIMEOUT_MS = 12_000L

    /** For filters read from the store: the shared builder names a relay beside each. */
    private val NO_RELAY = NormalizedRelayUrl("")

    /** Ids per filter: many relays cap a tag filter's values around 100. */
    private const val IDS_PER_FILTER = 100

    /** How many items a filtered list looks through: the filters read what only a loaded item says. */
    private const val MAX_FILTERED = 5_000

    suspend fun issues(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int = listItems(dataDir, rest, GitIssueEvent.KIND)

    suspend fun patches(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int = listItems(dataDir, rest, GitPatchEvent.KIND)

    suspend fun prs(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int = listItems(dataDir, rest, GitPullRequestEvent.KIND)

    /** Shared list path for issues (1621) / patches (1617) / pull requests (1618). */
    private suspend fun listItems(
        dataDir: DataDir,
        rest: Array<String>,
        itemKind: Int,
    ): Int {
        val args = Args(rest)
        val ref = GitSupport.requireRepository(args)
        val limit = args.intFlag("limit", 100)
        val wanted = statusFilter(args)
        val labels = GitSupport.csv(args, "label").map { it.removePrefix("#").lowercase() }
        val search = args.flag("search")?.trim()?.takeIf { it.isNotEmpty() }
        val author = args.flag("author")
        // A patch after a series' first has no row of its own in the app; --parts shows those too.
        val parts = itemKind == GitPatchEvent.KIND && args.bool("parts")
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(1)
        require(limit > 0) { "--limit must be at least 1" }

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val authorKey = author?.let { ctx.requireUserHex(it) }
            val address = ref.address
            // The announcement supplies both who counts and the relays the events actually live on:
            // reading only from general relays misses GRASP-hosted repositories.
            val repo = GitSupport.fetchRepo(ctx, address, args, ref.relays)
            val relays = GitSupport.readTargets(ctx, repo, args, ref.relays)
            val authority = GitSupport.authorityFor(ctx, address, repo, args, ref.relays)
            val coordinates = repositoryCoordinateSet(address, authority)

            val filtersLoaded = wanted != null || labels.isNotEmpty() || search != null
            val everyItem = filtersLoaded || authorKey != null || itemKind == GitPatchEvent.KIND
            val found = loadItems(ctx, relays, coordinates, itemKind, if (everyItem) MAX_FILTERED else limit)
            val listed = found.filter { (parts || isListed(it)) && (authorKey == null || it.pubKey == authorKey) }
            val shown = if (filtersLoaded) listed else listed.take(limit)
            val related = loadRelated(ctx, relays, shown.map { it.id })
            // Again from the store: what came with the rest may include an item's own deletion.
            val kept = storedIds(ctx, shown)
            val items =
                shown
                    .filter { it.id in kept }
                    .map { details(it, related[it.id].orEmpty(), authority) }
                    .filter { matches(it, wanted, labels, search) }
                    .take(limit)
                    .map(::summary)

            Output.emit(
                mapOf("repository" to GitSupport.repoCoordinate(address), "count" to items.size, "items" to items) +
                    if (itemKind == GitPatchEvent.KIND) mapOf("series_parts" to found.count { !isListed(it) }) else emptyMap(),
            )
            return 0
        }
    }

    private fun matches(
        details: GitItemDetails,
        statuses: Set<String>?,
        labels: List<String>,
        search: String?,
    ): Boolean =
        (statuses == null || GitSupport.statusLabel(details.status?.kind) in statuses) &&
            (labels.isEmpty() || details.labels.map { it.lowercase() }.containsAll(labels)) &&
            (search == null || details.title.orEmpty().contains(search, ignoreCase = true) || details.item.content.contains(search, ignoreCase = true))

    /** Whether [item] has a row of its own: a patch does only when it starts a series. */
    internal fun isListed(item: Event): Boolean = item !is GitPatchEvent || item.isSeriesRoot()

    /** The items of [kind] filed under any of [coordinates], newest first, at most [max]. */
    internal suspend fun loadItems(
        ctx: Context,
        relays: Set<NormalizedRelayUrl>,
        coordinates: Set<String>,
        kind: Int,
        max: Int,
    ): List<Event> {
        val filter = Filter(kinds = listOf(kind), tags = mapOf("a" to coordinates.sorted()), limit = max)
        ctx.drainAllPages(relays.associateWith { listOf(filter) }, idleTimeoutMs = READ_TIMEOUT_MS)
        return ctx.store
            .query<Event>(filter)
            .filter { isFiledUnder(it, coordinates) }
            .sortedByDescending { it.createdAt }
    }

    /**
     * What happened to each of [itemIds]: statuses, labels, reviews, cover notes, PR updates,
     * comments and CI runs, and the later versions a series was replaced by.
     */
    internal suspend fun loadRelated(
        ctx: Context,
        relays: Set<NormalizedRelayUrl>,
        itemIds: List<HexKey>,
    ): Map<HexKey, List<Event>> {
        val ids = itemIds.toSet()
        return loadRelated(ctx, relays.associateWith { ids }, ids)
    }

    /** [loadRelated] asking each relay only about [wanted]'s ids for it: an id of a private repository names it. */
    internal suspend fun loadRelated(
        ctx: Context,
        wanted: Map<NormalizedRelayUrl, Set<HexKey>>,
        itemIds: Set<HexKey>,
    ): Map<HexKey, List<Event>> {
        if (itemIds.isEmpty()) return emptyMap()
        ctx.drainAllPages(wanted.filterValues { it.isNotEmpty() }.mapValues { (relay, ids) -> relatedFilters(relay, ids) }, idleTimeoutMs = READ_TIMEOUT_MS)
        return GitItemDetails.relatedByItem(ctx.store.query<Event>(relatedFilters(NO_RELAY, itemIds)), itemIds)
    }

    private fun relatedFilters(
        relay: NormalizedRelayUrl,
        ids: Set<HexKey>,
    ): List<Filter> =
        filterRepositoryItemEssentials(relay, ids, null).map { it.filter } +
            ids.chunked(IDS_PER_FILTER).flatMap {
                listOf(
                    Filter(kinds = RepositoryCiKinds, tags = mapOf("E" to it)),
                    Filter(kinds = listOf(GitPatchEvent.KIND, GitPullRequestEvent.KIND), tags = mapOf("e" to it)),
                )
            }

    private suspend fun storedIds(
        ctx: Context,
        items: List<Event>,
    ): Set<HexKey> = items.map { it.id }.chunked(IDS_PER_FILTER).flatMapTo(HashSet()) { ids -> ctx.store.query<Event>(Filter(ids = ids)).map { it.id } }

    internal fun details(
        item: Event,
        related: List<Event>,
        authority: GitAuthority,
    ) = GitItemDetails(item, related, authority)

    /** An item, its repository, and everything known about it. */
    class LoadedItem(
        val details: GitItemDetails,
        val home: GitSupport.Home,
        val authority: GitAuthority,
        val relays: Set<NormalizedRelayUrl>,
    ) {
        val item: Event get() = details.item
    }

    /** [target] with its repository and thread, as [GitItemDetails] reads them. */
    internal suspend fun loadItem(
        ctx: Context,
        target: Event,
        args: Args,
        hints: Set<NormalizedRelayUrl> = emptySet(),
    ): LoadedItem {
        val home = GitSupport.homeOf(ctx, target, args, hints)
        val authority = home.address?.let { GitSupport.authorityFor(ctx, it, home.lead, args, hints) } ?: GitAuthority.EMPTY
        val own =
            home.address
                ?.let { authority.membership(it) }
                ?.confirmedAnnouncements
                .orEmpty()
        val relays = GitSupport.readTargets(ctx, home.lead, args, hints) + own.flatMap { it.relaysNorm() }
        val related = loadRelated(ctx, relays, listOf(target.id))
        return LoadedItem(details(target, related[target.id].orEmpty(), authority), home, authority, relays)
    }

    /** An item as a row: what it says now, with the title it was opened with beside a new one. */
    internal fun summary(details: GitItemDetails): Map<String, Any?> {
        val base = GitSupport.targetSummary(details.item)
        val original = base["subject"]
        return base +
            mapOf(
                "subject" to if (details.renames.isEmpty()) original else details.title,
                "original_subject" to original.takeIf { details.renames.isNotEmpty() },
                "labels" to details.labels,
                "status" to GitSupport.statusLabel(details.status?.kind),
                "comment_count" to details.comments.size,
                "review_count" to details.reviews.size,
                "ci" to
                    details.ci.state
                        ?.name
                        ?.lowercase(),
            ) +
            if (details.item is GitPullRequestEvent) {
                mapOf(
                    "current_commit" to details.currentCommit,
                    "merge_base" to details.mergeBase,
                    "clone" to details.cloneUrls,
                    "update_count" to details.updates.size,
                )
            } else {
                emptyMap()
            }
    }

    /**
     * `amy git thread TARGET` — an issue, patch or PR with everything that happened to it: status
     * timeline, reviews, renames, labels, cover notes, new commits, CI and the whole discussion,
     * nested answers and inline comments included. A comment, review or status shows the thread it is in.
     */
    suspend fun thread(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = GitSupport.requireEventRef(args, 0, "target-event-id")
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(1)

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val asked = GitSupport.fetchEvent(ctx, ref, args) ?: return Output.error("not_found", "no event found for ${ref.input}")
            val target = itemOf(ctx, asked, args, ref.relays)
            val loaded = loadItem(ctx, target, args, ref.relays)
            val details = loaded.details
            val series = (target as? GitPatchEvent)?.let { GitMergeCommand.seriesOf(ctx, it, ctx.store.query(Filter(kinds = listOf(GitPatchEvent.KIND), authors = listOf(it.pubKey), tags = mapOf("e" to listOf(it.id)))), loaded.relays) }

            Output.emit(
                summary(details) +
                    mapOf(
                        "requested" to asked.id.takeIf { it != target.id },
                        "repository" to loaded.home.address?.toValue(),
                        "content" to target.content,
                        "cover_note" to details.coverNotes.lastOrNull()?.content,
                        "status_event_id" to details.status?.id,
                        "status_events" to
                            details.statusEvents.map {
                                eventFields(it) + mapOf("status" to GitSupport.statusLabel(it.kind), "content" to it.content)
                            },
                        "comments" to details.comments.map(::commentFields),
                        "reviews" to
                            details.reviews.map {
                                eventFields(it) + mapOf("verdict" to it.verdict()?.code, "summary" to it.content, "comment_ids" to it.commentIds())
                            },
                        "renames" to details.renames.map { eventFields(it.event) + mapOf("from" to it.from, "to" to it.to) },
                        "label_events" to details.labelsAdded.map { eventFields(it) + mapOf("labels" to it.hashtagAssociations()) },
                        "cover_notes" to details.coverNotes.map { eventFields(it) + mapOf("content" to it.content) },
                        "ci_runs" to details.ci.workflows.map { runFields(it.current) },
                    ) +
                    when (target) {
                        is GitPullRequestEvent -> {
                            mapOf(
                                "updates" to
                                    details.updates.map {
                                        eventFields(it) + mapOf("commit" to it.currentCommit(), "merge_base" to it.mergeBase(), "clone" to it.cloneUrls())
                                    },
                            )
                        }

                        is GitPatchEvent -> {
                            mapOf(
                                "series" to series.orEmpty().map { mapOf("event_id" to it.id, "subject" to it.subject(), "commit" to it.commit()) },
                                "revisions" to details.seriesRevisions.map { eventFields(it) + mapOf("kind" to it.kind) },
                            )
                        }

                        else -> {
                            emptyMap()
                        }
                    },
            )
            return 0
        }
    }

    /** The issue, patch or PR [event] is about, or [event] itself when it is one or none is found. */
    private suspend fun itemOf(
        ctx: Context,
        event: Event,
        args: Args,
        hints: Set<NormalizedRelayUrl>,
    ): Event {
        if (event is GitIssueEvent || event is GitPatchEvent || event is GitPullRequestEvent) return event
        val rootId = event.gitThreadRootId()?.takeIf { it != event.id } ?: GitSupport.parentIdOf(event) ?: return event
        return GitSupport.fetchEvent(ctx, rootId, args, hints) ?: event
    }

    private fun eventFields(event: Event): Map<String, Any?> = mapOf("event_id" to event.id, "author" to event.pubKey, "created_at" to event.createdAt)

    private fun commentFields(comment: GitThreadComment): Map<String, Any?> {
        val location = comment.location
        return eventFields(comment.event) +
            mapOf("kind" to comment.event.kind, "content" to comment.event.content, "parent_id" to comment.parentId) +
            if (location == null) {
                emptyMap()
            } else {
                mapOf(
                    "path" to location.path,
                    "start_line" to location.startLine,
                    "end_line" to location.endLine,
                    "removed_side" to location.removedSide,
                    "commit" to location.commit,
                    "resolved" to comment.isResolved,
                    "resolution_ids" to comment.resolutions.map { it.id },
                )
            }
    }

    private fun runFields(attempt: CiRunAttempt): Map<String, Any?> =
        mapOf(
            "event_id" to attempt.event.id,
            "workflow" to attempt.workflowPath,
            "coordinator" to attempt.coordinator,
            "state" to attempt.state.name.lowercase(),
            "conclusion" to attempt.conclusion?.code,
            "run_id" to attempt.runId,
            "commit" to attempt.commit,
            "started_at" to attempt.sortTime,
        )

    /**
     * `amy git checks TARGET [--logs] [--all]` — the CI runs on a PR or patch: each workflow's
     * newest attempt (every attempt with `--all`), its jobs, and with `--logs` the end of their logs.
     */
    suspend fun checks(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = GitSupport.requireEventRef(args, 0, "pr-or-patch-id")
        val logs = args.bool("logs")
        val all = args.bool("all")
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(1)

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val target = GitSupport.fetchEvent(ctx, ref, args) ?: return Output.error("not_found", "no event found for ${ref.input}")
            if (target !is GitPullRequestEvent && target !is GitPatchEvent) return Output.error("bad_args", "${ref.input} is not a pull request or patch")
            val loaded = loadItem(ctx, target, args, ref.relays)
            val ci = loaded.details.ci
            val attempts = ci.workflows.flatMap { if (all) it.attempts else listOf(it.current) }
            val quotes = attempts.flatMap { it.jobs }
            val jobFilters =
                quotes
                    .map { it.eventId }
                    .distinct()
                    .chunked(IDS_PER_FILTER)
                    .map { Filter(ids = it, kinds = listOf(CiJobResultEvent.KIND)) }
            if (jobFilters.isNotEmpty()) ctx.drain((loaded.relays + quotes.mapNotNull { it.relay }).associateWith { jobFilters })
            val jobs = if (jobFilters.isEmpty()) emptyMap() else ctx.store.query<CiJobResultEvent>(jobFilters).associateBy { it.id }

            Output.emit(
                mapOf(
                    "target" to target.id,
                    "current_commit" to loaded.details.currentCommit,
                    "state" to ci.state?.name?.lowercase(),
                    "passed" to ci.passed,
                    "count" to ci.workflows.size,
                    "runs" to
                        attempts.map { attempt ->
                            runFields(attempt) +
                                mapOf(
                                    // A run on an older push says nothing about the tip.
                                    "is_current_commit" to (attempt.commit == loaded.details.currentCommit),
                                    "running_jobs" to attempt.inProgressJobs,
                                    "jobs" to
                                        attempt.jobs.map { quote ->
                                            // A job counts as its publisher signed it: the quote names who that is.
                                            val job = jobs[quote.eventId]?.takeIf { quote.publisher == null || it.pubKey == quote.publisher }
                                            mapOf(
                                                "event_id" to quote.eventId,
                                                "job_id" to quote.jobId,
                                                "name" to job?.name(),
                                                "conclusion" to job?.conclusion()?.code,
                                                "exit_code" to job?.exitCode(),
                                                "logs_url" to job?.logsUrl(),
                                                "artifacts" to job?.artifacts()?.map { mapOf("url" to it.url, "file_name" to it.fileName, "name" to it.name) },
                                            ) + if (logs) mapOf("log_tail" to job?.logTail(), "omitted_log_bytes" to job?.omittedLogBytes()) else emptyMap()
                                        },
                                )
                        },
                ),
            )
            return 0
        }
    }

    // ------------------------------------------------------------------

    /** Translate `--status a,b` plus the `--open/--applied/--closed/--draft/--all` bools into a wanted set (null = all). */
    private fun statusFilter(args: Args): Set<String>? {
        val explicit = GitSupport.csv(args, "status").mapTo(LinkedHashSet()) { it.lowercase() }
        (explicit - STATUSES).firstOrNull()?.let { throw IllegalArgumentException("--status takes ${STATUSES.joinToString(", ")}, not '$it'") }
        if (args.bool("open")) explicit.add("open")
        if (args.bool("applied")) explicit.add("applied")
        if (args.bool("closed")) explicit.add("closed")
        if (args.bool("draft")) explicit.add("draft")
        if (args.bool("all")) return null
        return explicit.takeIf { it.isNotEmpty() }
    }

    private val STATUSES = setOf("open", "applied", "closed", "draft")
}
