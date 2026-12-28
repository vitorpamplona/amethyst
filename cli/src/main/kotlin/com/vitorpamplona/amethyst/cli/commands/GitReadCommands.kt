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
import com.vitorpamplona.amethyst.commons.nip34Git.thread.GitDiscussion
import com.vitorpamplona.amethyst.commons.nip34Git.thread.GitDiscussionReply
import com.vitorpamplona.amethyst.commons.relayClient.gitRepo.RepositoryCiKinds
import com.vitorpamplona.amethyst.commons.relayClient.gitRepo.filterRepositoryItemEssentials
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.ChunkedRelayReader
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip34Git.ci.jobResult.CiJobResultEvent
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestUpdateEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusAppliedEvent

/**
 * Read-side `amy git` verbs: a repository's issues, patches and pull requests as they stand now
 * (their latest title, labels, status and tip), one item's whole thread, and its CI runs. What
 * counts is decided by [GitItemDetails], the rules the app's screens use. All anonymous-capable.
 */
object GitReadCommands {
    /** For filters read from the store: the shared builder names a relay beside each. */
    private val NO_RELAY = NormalizedRelayUrl("")

    /** Ids per filter: many relays cap a tag filter's values around 100, so stay well under. */
    private const val IDS_PER_FILTER = 50

    /** How many items a filtered list looks through: the filters read what only a loaded item says. */
    private const val MAX_FILTERED = 5_000

    /** Items whose threads are read between two looks at whether a filtered list is full. */
    private const val PAGE = 200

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
        val repoArg = GitRepoArg.of(args)
        val limit = args.intFlag("limit", 100, min = 0)
        val wanted = statusFilter(args)
        val labels = args.listFlag("label").map { it.removePrefix("#").lowercase() }
        val search = args.flag("search")?.trim()?.takeIf { it.isNotEmpty() }
        val author = args.flag("author")
        // A patch after a series' first has no row of its own in the app; --parts shows those too.
        val parts = itemKind == GitPatchEvent.KIND && args.bool("parts")
        RawEventSupport.rejectUnknown(args)

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val authorKey = author?.let { ctx.requireUserHex(it) }
            // The announcement supplies both who counts and the relays the events actually live on:
            // reading only from general relays misses GRASP-hosted repositories.
            val repo = GitSupport.load(ctx, repoArg.resolve(ctx), args)
            val reader = ChunkedRelayReader(repo.relays)

            // One more than asked for tells whether there are more. With a filter, --limit counts
            // what passes it, so older items are looked at until it is full.
            val filtersLoaded = wanted != null || labels.isNotEmpty() || search != null
            val everyItem = filtersLoaded || authorKey != null || itemKind == GitPatchEvent.KIND
            val scan = if (everyItem) MAX_FILTERED else limit + 1
            val found = if (limit == 0) emptyList() else loadItems(ctx, reader, repositoryCoordinateSet(repo.address, repo.authority), itemKind, scan)
            val listed = found.filter { (parts || isListed(it)) && (authorKey == null || it.pubKey == authorKey) }
            val shown = ArrayList<GitItemDetails>()
            for (page in (if (filtersLoaded) listed else listed.take(limit + 1)).chunked(PAGE)) {
                if (shown.size > limit) break
                val related = loadRelated(ctx, reader, page.mapTo(LinkedHashSet()) { it.id })
                // Again from the store: what came with the rest may include an item's own deletion.
                val kept = storedIds(ctx, page)
                page
                    .filter { it.id in kept }
                    .map { details(it, related[it.id].orEmpty(), repo.authority) }
                    .filterTo(shown) { matches(it, wanted, labels, search) }
            }
            val truncated = shown.size > limit || (everyItem && found.size >= MAX_FILTERED)
            val rows = shown.take(limit)
            GitItems.warnSilent(reader)
            val names = GitItems.namesOf(ctx, reader.answering, rows.mapTo(HashSet()) { it.item.pubKey }, args)
            val items = rows.map { summary(it) + mapOf("author_name" to names[it.item.pubKey]) }

            Output.emit(
                mapOf("repository" to GitSupport.repoCoordinate(repo.address), "count" to items.size, "truncated" to truncated, "items" to items) +
                    (if (itemKind == GitPatchEvent.KIND) mapOf("series_parts" to found.count { !isListed(it) }) else emptyMap()) +
                    repo.staleField,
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
    ): List<Event> = loadItems(ctx, ChunkedRelayReader(relays), coordinates, kind, max)

    private suspend fun loadItems(
        ctx: Context,
        reader: ChunkedRelayReader,
        coordinates: Set<String>,
        kind: Int,
        max: Int,
    ): List<Event> {
        val filter = Filter(kinds = listOf(kind), tags = mapOf("a" to coordinates.sorted()), limit = max)
        reader.read(listOf(listOf(filter))) { asked -> GitItems.pages(ctx, reader, asked) }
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
    ): Map<HexKey, List<Event>> = loadRelated(ctx, ChunkedRelayReader(relays), itemIds.toSet())

    private suspend fun loadRelated(
        ctx: Context,
        reader: ChunkedRelayReader,
        itemIds: Set<HexKey>,
    ): Map<HexKey, List<Event>> {
        if (itemIds.isEmpty()) return emptyMap()
        reader.read(itemIds.chunked(IDS_PER_FILTER).map { relatedFilters(NO_RELAY, it.toSet()) }) { asked -> GitItems.pages(ctx, reader, asked) }
        return GitItemDetails.relatedByItem(ctx.store.query<Event>(relatedFilters(NO_RELAY, itemIds)), itemIds)
    }

    /** [loadRelated] asking each relay only about [wanted]'s ids for it: an id of a private repository names it. */
    internal suspend fun loadRelated(
        ctx: Context,
        wanted: Map<NormalizedRelayUrl, Set<HexKey>>,
        itemIds: Set<HexKey>,
    ): Map<HexKey, List<Event>> {
        if (itemIds.isEmpty()) return emptyMap()
        ctx.drainAllPages(wanted.filterValues { it.isNotEmpty() }.mapValues { (relay, ids) -> relatedFilters(relay, ids) }, idleTimeoutMs = GitItems.READ_TIMEOUT_MS)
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
        /** Null for an item that names no repository. */
        val repo: GitSupport.LoadedRepository?,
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
        val repo = GitSupport.repositoryFor(ctx, target, args, hints)
        val authority = repo?.authority ?: GitAuthority.EMPTY
        val relays = repo?.relays ?: GitSupport.relaysToAsk(ctx, args, hints)
        val reader = ChunkedRelayReader(relays)
        val related = loadRelated(ctx, reader, setOf(target.id))
        GitItems.warnSilent(reader)
        return LoadedItem(details(target, related[target.id].orEmpty(), authority), repo, authority, relays)
    }

    /** An item as a row: what it says now, with the title it was opened with beside a new one. */
    internal fun summary(details: GitItemDetails): Map<String, Any?> {
        val base = GitSupport.targetSummary(details.item)
        val original = base["subject"]
        val applied = details.status as? GitStatusAppliedEvent
        val pullRequest = details.item as? GitPullRequestEvent
        return base +
            mapOf(
                "short_id" to details.item.id.take(GitItems.SHORT_ID),
                "title" to (details.title ?: GitItems.firstLineOf(details.item)),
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
                "merge_commit" to applied?.mergeCommit(),
                "applied_as_commits" to applied?.appliedAsCommits().orEmpty(),
            ) +
            if (pullRequest != null) {
                // `current_commit` and `clone` are the latest update's, `original_commit` what it opened with.
                mapOf(
                    "current_commit" to details.currentCommit,
                    "merge_base" to details.mergeBase,
                    "clone" to details.cloneUrls,
                    "original_commit" to pullRequest.currentCommit(),
                    "tip_event_id" to (details.updates.lastOrNull() ?: details.item).id,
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
        val ref = GitItemRef.of(args, args.positional(0, "target-event-id"))
        RawEventSupport.rejectUnknown(args)

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val named = ref.fetch(ctx, args)
            val target = GitSupport.itemOf(ctx, named, args, ref.hints) ?: named
            val loaded = loadItem(ctx, target, args, ref.hints)
            val details = loaded.details
            val series = (target as? GitPatchEvent)?.let { GitItems.seriesOf(ctx, it, ctx.store.query(Filter(kinds = listOf(GitPatchEvent.KIND), authors = listOf(it.pubKey), tags = mapOf("e" to listOf(it.id)))), loaded.relays) }
            val discussion = GitDiscussion.of(target.id, details.comments.map { it.event }).associateBy { it.event.id }

            Output.emit(
                summary(details) +
                    mapOf(
                        "repository" to loaded.repo?.address?.toValue(),
                        "content" to target.content,
                        "cover_note" to details.coverNotes.lastOrNull()?.content,
                        "status_event_id" to details.status?.id,
                        "status_events" to
                            details.statusEvents.map {
                                eventFields(it) + mapOf("status" to GitSupport.statusLabel(it.kind), "content" to it.content) +
                                    ((it as? GitStatusAppliedEvent)?.let { applied -> mapOf("merge_commit" to applied.mergeCommit(), "applied_as_commits" to applied.appliedAsCommits()) }.orEmpty())
                            },
                        "comments" to details.comments.map { commentFields(it, discussion.getValue(it.event.id)) },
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
                            mapOf("revisions" to details.updates.map(::revision))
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
                    } +
                    (if (named.id == target.id) emptyMap() else mapOf("requested_id" to named.id)) +
                    loaded.repo?.staleField.orEmpty(),
            )
            return 0
        }
    }

    private fun eventFields(event: Event): Map<String, Any?> = mapOf("event_id" to event.id, "author" to event.pubKey, "created_at" to event.createdAt)

    private fun revision(update: GitPullRequestUpdateEvent): Map<String, Any?> = eventFields(update) + mapOf("commit" to update.currentCommit(), "merge_base" to update.mergeBase(), "clone" to update.cloneUrls())

    private fun commentFields(
        comment: GitThreadComment,
        place: GitDiscussionReply,
    ): Map<String, Any?> {
        val location = comment.location
        return eventFields(comment.event) +
            mapOf("kind" to comment.event.kind, "content" to comment.event.content, "parent_id" to place.parentId, "depth" to place.depth) +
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
        val ref = GitItemRef.of(args, args.positional(0, "pr-or-patch-id"))
        val logs = args.bool("logs")
        val all = args.bool("all")
        RawEventSupport.rejectUnknown(args)

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val target = ref.fetch(ctx, args)
            if (target !is GitPullRequestEvent && target !is GitPatchEvent) return Output.error("bad_args", "${ref.text} is not a pull request or patch")
            val loaded = loadItem(ctx, target, args, ref.hints)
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
        val explicit = args.listFlag("status").mapTo(LinkedHashSet()) { it.lowercase() }
        (explicit - STATUSES).firstOrNull()?.let { throw BadArgs("--status takes ${STATUSES.joinToString(", ")}, not '$it'") }
        if (args.bool("open")) explicit.add("open")
        if (args.bool("applied")) explicit.add("applied")
        if (args.bool("closed")) explicit.add("closed")
        if (args.bool("draft")) explicit.add("draft")
        if (args.bool("all")) return null
        return explicit.takeIf { it.isNotEmpty() }
    }

    private val STATUSES = setOf("open", "applied", "closed", "draft")
}
