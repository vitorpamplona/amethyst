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
import com.vitorpamplona.marmot.foundation.appEvents.MarmotAppEvent
import com.vitorpamplona.marmot.foundation.appEvents.MarmotMessageReferences
import com.vitorpamplona.marmot.foundation.appEvents.MarmotPolls
import com.vitorpamplona.marmot.foundation.appEvents.MarmotReport
import com.vitorpamplona.quartz.utils.TimeUtils

/** The `marmot message` verbs that read a chat: list, show, poll-results and watch. */
object MessageReadCommands {
    private const val FIRST_SYNC_MS = 8_000L
    private const val SYNC_MS = 3_000L

    /** `--kind N[,N]`. */
    internal fun kinds(args: Args): Set<Int> =
        args
            .flag("kind")
            ?.split(',')
            ?.map { it.trim().toIntOrNull() ?: throw IllegalArgumentException("--kind takes kind numbers, got '$it'") }
            ?.toSet()
            .orEmpty()

    suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        // Default 50 newest messages; `--limit 0` restores the old dump-everything.
        val limitFlag = args.intFlag("limit", 50)
        val since = args.flag("since")?.let { DmReadCommands.pastTime(it, "--since") }
        val before = args.flag("before")?.let { DmReadCommands.pastTime(it, "--before") }
        val authorInput = args.flag("author")
        val kinds = kinds(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val group = args.positionalOrNull(0) ?: return Output.error("bad_args", "message list <gid> [--limit N]")
        val limit = if (limitFlag <= 0) Int.MAX_VALUE else limitFlag
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(group)
            val author = authorInput?.let { ctx.requireUserHex(it) }
            ctx.syncIncoming()
            if (!ctx.marmot.isMember(gid)) return Output.error("not_member", "not a member of group $gid")

            val filtered = since != null || before != null || author != null || kinds.isNotEmpty()
            val rows = MarmotMessageRows.load(ctx, gid)
            val items =
                if (!filtered) {
                    rows.all()
                } else {
                    rows.events
                        .filter { event ->
                            (since == null || event.createdAt >= since) &&
                                (before == null || event.createdAt < before) &&
                                (author == null || event.pubKey == author) &&
                                (kinds.isEmpty() || event.kind in kinds)
                        }.map { rows.row(it) }
                }
            Output.emit(mapOf("group_id" to gid, "messages" to items.takeLast(limit)))
            return 0
        }
    }

    /** `message show <gid> <event_id>`: one message with everything the chat says about it. */
    suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.size != 2) return Output.error("bad_args", "message show <gid> <event_id>")
        return withRows(dataDir, rest[0]) { ctx, gid, rows ->
            val event = rows.event(rest[1]) ?: return@withRows Output.error("not_found", "no stored message ${rest[1]} in group $gid")
            val related = rows.events.filter { it.id !in rows.deleted }
            val poll = MarmotPolls.parsePoll(event)
            Output.emit(
                mapOf("group_id" to gid) + rows.row(event) +
                    mapOf(
                        "original_content" to event.content.takeIf { event.id !in rows.deleted },
                        "epoch" to ctx.marmot.storedEpochs(gid)[event.id],
                        "edits" to
                            related
                                .filter { MarmotMessageRows.editTarget(it) == event.id && it.pubKey == event.pubKey }
                                .map { mapOf("event_id" to it.id, "content" to it.content, "created_at" to it.createdAt) },
                        "reactions" to
                            related
                                .filter { MarmotMessageReferences.reactionTarget(it) == event.id }
                                .map { mapOf("event_id" to it.id, "author" to it.pubKey, "content" to it.content, "created_at" to it.createdAt) },
                        "replies" to related.filter { MarmotMessageReferences.replyTarget(it) == event.id }.map { it.id },
                        "reports" to
                            related.mapNotNull { report ->
                                MarmotReport.referenceOf(report)?.takeIf { it.target == event.id }?.let {
                                    mapOf("event_id" to report.id, "author" to report.pubKey, "reason" to it.reason.code, "content" to report.content)
                                }
                            },
                    ) + (poll?.let { mapOf("results" to resultFields(ctx, rows.tally(event, it), it)) } ?: emptyMap()),
            )
            0
        }
    }

    /** `message poll-results <gid> <poll_id>`: the counted votes, as the app's poll card shows them. */
    suspend fun pollResults(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.size != 2) return Output.error("bad_args", "message poll-results <gid> <poll_event_id>")
        return withRows(dataDir, rest[0]) { ctx, gid, rows ->
            val poll = rows.event(rest[1]) ?: return@withRows Output.error("not_found", "no stored message ${rest[1]} in group $gid")
            val definition = MarmotPolls.parsePoll(poll) ?: return@withRows Output.error("not_a_poll", "${rest[1]} is not a poll this client can read")
            Output.emit(
                mapOf(
                    "group_id" to gid,
                    "poll_id" to poll.id,
                    "author" to poll.pubKey,
                    "question" to definition.question,
                    "type" to definition.type.nip88,
                    "ends_at" to definition.endsAt,
                ) + resultFields(ctx, rows.tally(poll, definition), definition),
            )
            0
        }
    }

    private fun resultFields(
        ctx: Context,
        tally: MarmotPolls.Tally,
        poll: MarmotPolls.Definition,
    ): Map<String, Any?> {
        val counts = tally.counts()
        return mapOf(
            "open" to poll.isOpen(TimeUtils.now()),
            "voters" to tally.voters,
            "options" to poll.options.map { mapOf("id" to it.id, "label" to it.label, "votes" to (counts[it.id] ?: 0)) },
            "my_vote" to tally.selectionOf(ctx.identity.pubKeyHex).sorted(),
            "votes" to
                tally.votes.values.sortedBy { it.votedAt }.map {
                    mapOf("voter" to it.voter, "options" to it.optionIds.sorted(), "voted_at" to it.votedAt, "event_id" to it.responseId)
                },
        )
    }

    private suspend fun withRows(
        dataDir: DataDir,
        group: String,
        block: suspend (Context, String, MarmotMessageRows) -> Int,
    ): Int =
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(group)
            ctx.syncIncoming()
            if (!ctx.marmot.isMember(gid)) return@use Output.error("not_member", "not a member of group $gid")
            block(ctx, gid, MarmotMessageRows.load(ctx, gid))
        }

    /**
     * `message watch <gid>|--all`: each event the chat gets from now on, one JSON object a line, until
     * `--timeout` or the process is stopped. With `--all` a chat joined meanwhile is watched too, its
     * whole delivered history included.
     */
    suspend fun watch(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val all = args.bool("all")
        val kinds = kinds(args)
        val chatOnly = args.bool("messages")
        val timeoutMs = args.timeoutMsOrNull()
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val group = args.positionalOrNull(0)
        if (all == (group != null)) return Output.error("bad_args", "message watch <gid>|--all [--kind N[,N]] [--messages] [--timeout SECS]")
        // What is already here at the first pass is not news.
        val seen = HashMap<String, HashSet<String>>()
        // How each group's log ended when it was last read.
        val readUpTo = HashMap<String, Pair<Int, String?>>()
        // Groups reported as unreadable, so each is reported once per time it falls out of sync.
        val outOfSync = HashSet<String>()
        var first = true

        suspend fun pass(ctx: Context) {
            ctx.syncIncoming(if (first) FIRST_SYNC_MS else SYNC_MS)
            val gid = group?.let { ctx.resolveGroupId(it) }
            if (first && gid != null && !ctx.marmot.isMember(gid)) throw CliFailure("not_member", "not a member of group $gid")
            val watched = if (gid != null) listOf(gid) else ctx.marmot.activeGroupIds().filterNot { ctx.marmotDevices?.isDeviceGroup(it) == true }
            for (id in watched) {
                val known = seen.getOrPut(id) { HashSet() }
                // Parsing and folding a chat costs its whole history; a pass that brought nothing skips it.
                val stored = ctx.marmot.loadStoredMessages(id)
                val end = stored.size to stored.lastOrNull()
                if (readUpTo.put(id, end) != end) {
                    val rows = MarmotMessageRows.load(ctx, id, stored)
                    rows.events.filter { known.add(it.id) }.forEach { event ->
                        val wanted =
                            !first &&
                                (kinds.isEmpty() || event.kind in kinds) &&
                                (!chatOnly || MarmotAppEvent.isTimelineRow(event.kind, event.pubKey, ctx.identity.pubKeyHex))
                        if (wanted) Output.emit(mapOf("group_id" to id) + rows.row(event))
                    }
                }
                if (!ctx.marmot.isOutOfSync(id)) {
                    outOfSync.remove(id)
                } else if (outOfSync.add(id)) {
                    System.err.println("[watch] group $id is out of sync on this device: its new messages can't be read (amy marmot group reset $id)")
                }
            }
            first = false
        }

        // Never returns a value: it runs until --timeout, or until it is stopped.
        MarmotPasses.until<Unit>(dataDir, timeoutMs) { ctx ->
            pass(ctx)
            null
        }
        return 0
    }
}
