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
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.scheduledposts.DrainReport
import com.vitorpamplona.amethyst.commons.scheduledposts.ScheduledPost
import com.vitorpamplona.amethyst.commons.scheduledposts.ScheduledPostPublisher
import com.vitorpamplona.amethyst.commons.scheduledposts.ScheduledPostStatus
import com.vitorpamplona.amethyst.commons.scheduledposts.ScheduledPostStore
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.utils.TimeUtils
import java.io.File
import java.io.IOException

/**
 * `amy notes scheduled <list|cancel|publish-now|run-due>`: the posts `--at` parked, kept and
 * sent by the app's own [ScheduledPostStore] and [ScheduledPostPublisher]. amy runs no daemon:
 * `run-due` is what a cron line calls.
 */
object ScheduledCommands {
    val USAGE: String =
        """
        |amy notes scheduled: posts parked with `--at WHEN` (notes post|reply|quote|fork|comment|message)
        |
        |  notes scheduled list [--all]           waiting and failed posts; --all adds sent and cancelled
        |  notes scheduled cancel ID…             never send them
        |  notes scheduled publish-now ID…        send them (and anything else due) right away
        |  notes scheduled run-due                send what is due; amy runs no daemon, so call this from cron
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "notes scheduled",
            tail,
            "notes scheduled <list|cancel|publish-now|run-due>",
            mapOf(
                "list" to { rest -> list(dataDir, rest) },
                "cancel" to { rest -> cancel(dataDir, rest) },
                "publish-now" to { rest -> publishNow(dataDir, rest) },
                "run-due" to { rest -> runDue(dataDir, rest) },
            ),
            help = USAGE,
        )

    fun store(dataDir: DataDir) = ScheduledPostStore(File(dataDir.appDir, "scheduled_posts.json").path)

    /** Parks [post], or fails: a schedule nobody will find is not one. */
    suspend fun save(
        dataDir: DataDir,
        post: ScheduledPost,
    ) = try {
        store(dataDir).add(post)
    } catch (e: IOException) {
        throw CliFailure("not_saved", "${e.message}; nothing was scheduled")
    }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val all = args.bool("all")
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        val done = setOf(ScheduledPostStatus.SENT, ScheduledPostStatus.CANCELLED)
        val posts = store(dataDir).list().filter { all || it.status !in done }.sortedBy { it.publishAtSec }
        Output.emit(mapOf("count" to posts.size, "posts" to posts.map(::describe)))
        return 0
    }

    private fun describe(post: ScheduledPost): Map<String, Any?> {
        val event = runCatching { Event.fromJson(post.signedEventJson) }.getOrNull()
        return mapOf(
            "scheduled_id" to post.id,
            "status" to post.status.name.lowercase(),
            "publish_at" to post.publishAtSec,
            "event_id" to event?.id,
            "kind" to event?.kind,
            "content" to event?.content,
            "relays" to post.relayUrls,
            "attempts" to post.attemptCount,
            "last_error" to post.lastError,
            "scheduled_at" to post.createdAtSec,
        )
    }

    /** The rows [ids] name, or a bad_args for the first that names none. */
    private suspend fun rows(
        store: ScheduledPostStore,
        ids: List<String>,
    ): List<ScheduledPost> {
        val all = store.list()
        return ids.distinct().map { id -> all.firstOrNull { it.id == id } ?: throw IllegalArgumentException("no scheduled post $id (see `amy notes scheduled list --all`)") }
    }

    private suspend fun cancel(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.rejectUnknown()
        if (args.positional.isEmpty()) return Output.error("bad_args", "notes scheduled cancel ID…")
        val store = store(dataDir)
        val rows = rows(store, args.positional)
        rows.firstOrNull { it.status == ScheduledPostStatus.SENT }?.let {
            return Output.error("no_change", "${it.id} was already sent; delete the note with `amy notes delete`")
        }
        val cancelled = rows.filter { store.cancel(it.id) }.map { it.id }
        if (cancelled.isEmpty()) return Output.error("no_change", "nothing was cancelled: a post being sent right now can't be, and the list has to be writable")
        Output.emit(mapOf("cancelled" to cancelled, "count" to cancelled.size))
        return 0
    }

    private suspend fun publishNow(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.rejectUnknown()
        if (args.positional.isEmpty()) return Output.error("bad_args", "notes scheduled publish-now ID…")
        val store = store(dataDir)
        rows(store, args.positional).forEach { row ->
            if (row.status == ScheduledPostStatus.SENT) return Output.error("no_change", "${row.id} was already sent")
        }
        args.positional.distinct().forEach { store.publishNow(it) }
        return drain(dataDir, store)
    }

    private suspend fun runDue(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        return drain(dataDir, store(dataDir))
    }

    private suspend fun drain(
        dataDir: DataDir,
        store: ScheduledPostStore,
    ): Int {
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val publisher =
                ScheduledPostPublisher(
                    store = store,
                    client = ctx.client,
                    // Where it was routed when it was written, as the apps' workers send it.
                    resolveRelays = { emptySet() },
                    consume = { event, _, extras -> (extras + event).forEach { ctx.verifyAndStore(it) } },
                )
            val report: DrainReport = publisher.drainDue(TimeUtils.now())
            val fields =
                mapOf(
                    "published" to report.published,
                    "failed" to report.failed,
                    // No relay answered: still pending, the next run tries again.
                    "retry_later" to report.skipped,
                    "posts" to
                        report.details.map {
                            mapOf("scheduled_id" to it.id, "event_id" to it.eventId, "status" to it.status.name.lowercase(), "published_to" to it.publishedTo, "error" to it.error)
                        },
                )
            if (report.published == 0 && report.failed + report.skipped > 0) {
                return Output.error(if (report.failed > 0) "rejected" else "timeout", "no relay took any of the ${report.failed + report.skipped} due posts", extra = fields)
            }
            Output.emit(fields)
            return 0
        }
    }
}
