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
import com.vitorpamplona.amethyst.commons.nip34Git.authority.GitAuthority
import com.vitorpamplona.amethyst.commons.nip34Git.thread.GitDiscussion
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.ChunkedRelayReader
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestUpdateEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusAppliedEvent

/**
 * Read-side `amy git` verbs — list a repository's issues / patches / pull
 * requests with their derived status, and print one collaboration thread with
 * its status timeline and comments. All read-only (anonymous-capable).
 */
object GitReadCommands {
    /** Items read for a filtered list between two looks at whether it is full. */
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
        RawEventSupport.rejectUnknown(args)

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val repo = GitSupport.load(ctx, repoArg.resolve(ctx), args)

            val reader = ChunkedRelayReader(repo.relays)

            // One more than asked for tells whether there are more. With a filter, --limit counts
            // what passes it, so older items are looked at until it is full.
            val scan = if (wanted == null) limit + 1 else GitItems.SCAN_LIMIT
            val found = if (limit == 0) emptyList() else GitItems.fetch(ctx, repo, listOf(itemKind), scan, reader).items
            val shown = ArrayList<Pair<Event, Map<String, Any?>>>()
            var truncated = if (wanted == null) found.size > limit else found.size >= GitItems.SCAN_LIMIT
            for (page in (if (wanted == null) found.take(limit) else found).chunked(PAGE)) {
                if (shown.size >= limit) {
                    truncated = true
                    break
                }
                val threads = GitItems.threadsOf(ctx, reader, page, repo.authority)
                shown += page.map { it to GitItems.summary(it, threads) }.filter { (_, summary) -> wanted == null || summary["status"] in wanted }
            }
            if (shown.size > limit) truncated = true
            val kept = shown.take(limit)
            GitItems.warnSilent(reader)
            val names = GitItems.namesOf(ctx, reader.answering, kept.mapTo(HashSet()) { it.first.pubKey }, args)
            val items = kept.map { (event, summary) -> summary + mapOf("author_name" to names[event.pubKey]) }

            Output.emit(mapOf("repository" to GitSupport.repoCoordinate(repo.address), "count" to items.size, "truncated" to truncated, "items" to items) + repo.staleField)
            return 0
        }
    }

    /**
     * `amy git thread TARGET` — an issue, patch or pull request with its status timeline, its
     * comments (replies to comments included, and legacy kind:1622 replies) and, for a pull
     * request, the updates that moved its tip. A comment, status or update shows the item it is about.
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
            val item = GitSupport.itemOf(ctx, named, args) ?: named
            val repo = GitSupport.repositoryFor(ctx, item, args)
            val relays = repo?.relays ?: RawEventSupport.queryTargets(ctx, args)
            val reader = ChunkedRelayReader(relays)
            val threads = GitItems.threadsOf(ctx, reader, listOf(item), repo?.authority ?: GitAuthority.EMPTY)
            GitItems.warnSilent(reader)
            val discussion = GitDiscussion.of(item.id, threads.repliesTo(item))
            val tip = (item as? GitPullRequestEvent)?.let { threads.tipOf(it) }

            Output.emit(
                GitItems.summary(item, threads) +
                    mapOf(
                        "content" to item.content,
                        "status_events" to
                            threads.statusesOf(item).map { status ->
                                val applied = status as? GitStatusAppliedEvent
                                mapOf(
                                    "event_id" to status.id,
                                    "status" to GitSupport.statusLabel(status.kind),
                                    "author" to status.pubKey,
                                    "created_at" to status.createdAt,
                                ) + (if (applied == null) emptyMap() else mapOf("merge_commit" to applied.mergeCommit(), "applied_as_commits" to applied.appliedAsCommits()))
                            },
                        "comments" to
                            discussion.map {
                                mapOf(
                                    "event_id" to it.event.id,
                                    "kind" to it.event.kind,
                                    "author" to it.event.pubKey,
                                    "created_at" to it.event.createdAt,
                                    "content" to it.event.content,
                                    "parent_id" to it.parentId,
                                    "depth" to it.depth,
                                )
                            },
                    ) +
                    (if (tip == null) emptyMap() else mapOf("revisions" to tip.updates.map(::revision))) +
                    (if (named.id == item.id) emptyMap() else mapOf("requested_id" to named.id)) +
                    repo?.staleField.orEmpty(),
            )
            return 0
        }
    }

    private fun revision(update: GitPullRequestUpdateEvent): Map<String, Any?> =
        mapOf(
            "event_id" to update.id,
            "author" to update.pubKey,
            "created_at" to update.createdAt,
            "commit" to update.currentCommit(),
            "merge_base" to update.mergeBase(),
            "clone" to update.cloneUrls(),
        )

    // ------------------------------------------------------------------

    /** Translate `--status a,b` plus the `--open/--applied/--closed/--draft/--all` bools into a wanted set (null = all). */
    private fun statusFilter(args: Args): Set<String>? {
        val explicit = args.listFlag("status").toMutableSet()
        if (args.bool("open")) explicit.add("open")
        if (args.bool("applied")) explicit.add("applied")
        if (args.bool("closed")) explicit.add("closed")
        if (args.bool("draft")) explicit.add("draft")
        args.bool("all") // consumed; means "no filter"
        return explicit.takeIf { it.isNotEmpty() }
    }
}
