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
import com.vitorpamplona.amethyst.cli.AwaitTimeout
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.marmot.RecipientRelayFetcher
import com.vitorpamplona.marmot.foundation.appEvents.MarmotAppEvent
import com.vitorpamplona.marmot.foundation.appEvents.MarmotMessageReferences
import com.vitorpamplona.marmot.foundation.appEvents.MarmotPolls
import com.vitorpamplona.marmot.mip00KeyPackages.KeyPackageFetcher
import com.vitorpamplona.marmot.protocolCore.GroupLifecycleState
import kotlinx.coroutines.delay

/**
 * `await` subcommands. Each polls until a condition is met or the timeout elapses;
 * on timeout we throw [AwaitTimeout] which maps to exit code 124.
 */
object AwaitCommands {
    val USAGE: String =
        """
        |Marmot await verbs (all take --timeout SECS, default 30; exit 124 on timeout):
        |  marmot await key-package NPUB              wait for NPUB's KeyPackage on their relays
        |  marmot await group [--name NAME]           wait until a (named) group is joined
        |  marmot await member GID NPUB               wait until NPUB is a member of GID
        |  marmot await admin GID NPUB                wait until NPUB is an admin of GID
        |  marmot await message GID [--match TEXT]    wait for a message containing TEXT, and matching every
        |    [--author USER] [--kind N[,N]]            other filter given (at least one). A message already
        |    [--after EVENT_ID] [--since T]            here counts, unless --after (the last one you handled)
        |                                              or --since (unix seconds, or a span such as 5m) rules it out
        |  marmot await reaction GID EVENT_ID [EMOJI] wait for a reaction to a message
        |  marmot await edit GID EVENT_ID             wait until a message is edited
        |  marmot await delete GID EVENT_ID           wait until a message is retracted or removed by an admin
        |  marmot await vote GID POLL_ID [--from USER]
        |                                             wait for a (that person's) vote on a poll
        |  marmot await removed GID [NPUB]            wait until NPUB (default: you) is no longer in GID
        |  marmot await disbanded GID                 wait until GID is disbanded
        |  marmot await retention GID SECS            wait until messages of GID expire after SECS (0: never)
        |  marmot await rename GID --name NAME        wait until GID is renamed to NAME
        |  marmot await epoch GID [--min N]           wait until GID's epoch reaches N (default 1)
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "await",
            tail,
            "await <key-package|group|member|admin|removed|message|reaction|edit|delete|vote|rename|epoch|retention|disbanded>",
            help = USAGE,
            routes =
                mapOf(
                    "key-package" to { rest -> awaitKeyPackage(dataDir, rest) },
                    "group" to { rest -> awaitGroup(dataDir, rest) },
                    "member" to { rest -> awaitMember(dataDir, rest) },
                    "admin" to { rest -> awaitAdmin(dataDir, rest) },
                    "message" to { rest -> awaitMessage(dataDir, rest) },
                    "removed" to { rest -> awaitRemoved(dataDir, rest) },
                    "reaction" to { rest -> awaitReaction(dataDir, rest) },
                    "edit" to { rest -> awaitEdit(dataDir, rest) },
                    "delete" to { rest -> awaitDelete(dataDir, rest) },
                    "vote" to { rest -> awaitVote(dataDir, rest) },
                    "disbanded" to { rest -> awaitDisbanded(dataDir, rest) },
                    "retention" to { rest -> awaitRetention(dataDir, rest) },
                    "rename" to { rest -> awaitRename(dataDir, rest) },
                    "epoch" to { rest -> awaitEpoch(dataDir, rest) },
                ),
        )

    private suspend fun awaitKeyPackage(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.isEmpty()) return Output.error("bad_args", "await key-package <npub>")
        val args = Args(rest.drop(1).toTypedArray())
        val timeoutSecs = args.longFlag("timeout", 30)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = ctx.requireUserHex(rest[0])
            // MIP-00: target's KeyPackages live on the relays advertised in
            // their kind:10051 (fallback: kind:10002 write). Resolve the
            // relay lists once up front against bootstrap seeds; the
            // polling loop then asks the same relays on every tick. If the
            // target hasn't published either list yet, fall back to the
            // bootstrap pool so the loop still has something to query.
            val seed = ctx.bootstrapRelays()
            // Cache-first: relay lists are kind:10050 / 10051 / 10002 —
            // all replaceable, served from the local store via the slot
            // shortcut. Falls back to a network drain only if Amy has
            // never observed any of them for `target`.
            val lists =
                ctx.cachedRelayListsOf(target)
                    ?: RecipientRelayFetcher.fetchRelayLists(ctx.client, target, seed)
            val deadline = System.currentTimeMillis() + timeoutSecs * 1000
            while (System.currentTimeMillis() < deadline) {
                // Waits for what `group add` would actually invite with: a
                // valid kind:30443 (a legacy kind:443 alone no longer counts).
                // Settling on any 30443, valid or not, let the wait succeed
                // and the add then fail.
                val lookup =
                    KeyPackageFetcher.fetchForInvite(
                        client = ctx.client,
                        targetPubKey = target,
                        targetOutbox = lists.nip65Write(),
                        myOutbox = seed,
                        targetKeyPackageRelays = lists.keyPackage,
                        idleTimeoutMs = 3_000,
                    )
                if (lookup.relays.isEmpty()) {
                    throw AwaitTimeout("no relays to query for $target (configure relays or bootstrap defaults first)")
                }
                val event = lookup.keyPackage
                if (event != null) {
                    Output.emit(
                        mapOf(
                            "event_id" to event.id,
                            "author" to event.pubKey,
                            "kind" to event.kind,
                            "found_on" to lookup.foundOn(event).map { it.url },
                            "asked" to lookup.relays.map { it.url },
                        ),
                    )
                    return 0
                }
                delay(2_000)
            }
            throw AwaitTimeout("no KeyPackage for $target within ${timeoutSecs}s")
        }
    }

    private suspend fun awaitGroup(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val wantedName = args.flag("name")
        val timeoutSecs = args.longFlag("timeout", 30)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val deadline = System.currentTimeMillis() + timeoutSecs * 1000
            while (System.currentTimeMillis() < deadline) {
                ctx.syncIncoming(timeoutMs = 3_000)
                val match =
                    ctx.marmot.activeGroupIds().firstOrNull { gid ->
                        wantedName == null || ctx.marmot.groupView(gid)?.name == wantedName
                    }
                if (match != null) {
                    Output.emit(
                        mapOf(
                            "group_id" to match,
                            "mls_group_id" to ctx.marmot.mlsGroupIdHex(match),
                            "name" to (ctx.marmot.groupView(match)?.name ?: ""),
                            "epoch" to ctx.marmot.groupEpoch(match),
                        ),
                    )
                    return 0
                }
                delay(1_500)
            }
            throw AwaitTimeout("no group with name=$wantedName within ${timeoutSecs}s")
        }
    }

    private suspend fun awaitMember(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        pollCondition(dataDir, rest, "await member <gid> <npub>", targetIdx = 1) { ctx, rawArgs ->
            val gid = ctx.resolveGroupId(rawArgs[0])
            val target = ctx.requireUserHex(rawArgs[1])
            if (!ctx.marmot.isMember(gid)) {
                null
            } else if (ctx.marmot.memberPubkeys(gid).any { it.pubkey == target }) {
                mapOf("group_id" to gid, "pubkey" to target, "epoch" to ctx.marmot.groupEpoch(gid))
            } else {
                null
            }
        }

    private suspend fun awaitAdmin(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        pollCondition(dataDir, rest, "await admin <gid> <npub>", targetIdx = 1) { ctx, rawArgs ->
            val gid = ctx.resolveGroupId(rawArgs[0])
            val target = ctx.requireUserHex(rawArgs[1])
            if (!ctx.marmot.isMember(gid)) {
                null
            } else if (ctx.marmot
                    .groupView(gid)
                    ?.adminPubkeys
                    ?.contains(target) == true
            ) {
                mapOf("group_id" to gid, "pubkey" to target, "epoch" to ctx.marmot.groupEpoch(gid))
            } else {
                null
            }
        }

    private suspend fun awaitRename(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.isEmpty()) return Output.error("bad_args", "await rename <gid> --name <name>")
        val args = Args(rest.drop(1).toTypedArray())
        val wantedName = args.requireFlag("name")
        val timeoutSecs = args.longFlag("timeout", 30)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(rest[0])
            val deadline = System.currentTimeMillis() + timeoutSecs * 1000
            while (System.currentTimeMillis() < deadline) {
                ctx.syncIncoming(timeoutMs = 3_000)
                val name = ctx.marmot.groupView(gid)?.name
                if (name == wantedName) {
                    Output.emit(mapOf("group_id" to gid, "name" to name, "epoch" to ctx.marmot.groupEpoch(gid)))
                    return 0
                }
                delay(1_500)
            }
            throw AwaitTimeout("group $gid never renamed to $wantedName within ${timeoutSecs}s")
        }
    }

    private suspend fun awaitEpoch(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.isEmpty()) return Output.error("bad_args", "await epoch <gid> --min N")
        val args = Args(rest.drop(1).toTypedArray())
        val min = args.longFlag("min", 1)
        val timeoutSecs = args.longFlag("timeout", 30)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(rest[0])
            val deadline = System.currentTimeMillis() + timeoutSecs * 1000
            while (System.currentTimeMillis() < deadline) {
                ctx.syncIncoming(timeoutMs = 3_000)
                val epoch = ctx.marmot.groupEpoch(gid)
                if (epoch != null && epoch >= min) {
                    Output.emit(mapOf("group_id" to gid, "epoch" to epoch))
                    return 0
                }
                delay(1_500)
            }
            throw AwaitTimeout("group $gid epoch never reached $min within ${timeoutSecs}s")
        }
    }

    private suspend fun awaitMessage(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val needle = args.flag("match")
        val authorInput = args.flag("author")
        val kinds = MessageReadCommands.kinds(args)
        val after = args.flag("after")
        val since = args.flag("since")?.let { DmReadCommands.pastTime(it, "--since") }
        val timeoutSecs = args.longFlag("timeout", 30)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        val group = args.positionalOrNull(0)
        if (group == null || (needle == null && authorInput == null && kinds.isEmpty() && after == null && since == null)) {
            return Output.error("bad_args", "await message <gid> [--match TEXT] [--author USER] [--kind N] [--after EVENT_ID] [--since T]: give at least one filter")
        }
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val gid = ctx.resolveGroupId(group)
            val author = authorInput?.let { ctx.requireUserHex(it) }
            val deadline = System.currentTimeMillis() + timeoutSecs * 1000
            while (System.currentTimeMillis() < deadline) {
                ctx.syncIncoming(timeoutMs = 3_000)
                val rows = MarmotMessageRows.load(ctx, gid)
                // In the order they were stored, so --after means "came in after", whatever its date.
                val held = rows.events
                val from = if (after == null) 0 else held.indexOfFirst { it.id == after }.also { if (it < 0) return Output.error("not_found", "no stored message $after in group $gid") } + 1
                val candidates =
                    held.drop(from).filter { event ->
                        // An edit is no message: its target is, and shows the new text. Asked for by kind, it counts.
                        (if (kinds.isEmpty()) event.kind != MarmotAppEvent.KIND_EDIT else event.kind in kinds) &&
                            event.id !in rows.deleted &&
                            (author == null || event.pubKey == author) &&
                            (since == null || event.createdAt >= since) &&
                            // Without a text to look for, "a message" is a chat row, not a reaction or a vote.
                            (needle != null || kinds.isNotEmpty() || MarmotAppEvent.isTimelineRow(event.kind, event.pubKey, ctx.identity.pubKeyHex))
                    }
                // After a given message, the next one; otherwise the newest.
                val ordered = if (after != null) candidates else candidates.asReversed()
                ordered.firstOrNull { needle == null || rows.content(it).contains(needle) }?.let { event ->
                    Output.emit(
                        mapOf(
                            "group_id" to gid,
                            "id" to event.id,
                            "author" to event.pubKey,
                            "content" to rows.content(event),
                            "kind" to event.kind,
                            "created_at" to event.createdAt,
                        ),
                    )
                    return 0
                }
                delay(1_500)
            }
            throw AwaitTimeout("no message matching ${needle?.let { "'$it'" } ?: "the filters"} in $gid within ${timeoutSecs}s")
        }
    }

    private suspend fun awaitReaction(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        pollCondition(dataDir, rest, "await reaction <gid> <event_id> [emoji]", targetIdx = 1, optional = 1) { ctx, args ->
            onRows(ctx, args) { gid, rows ->
                rows.events
                    .firstOrNull { it.id !in rows.deleted && MarmotMessageReferences.reactionTarget(it) == args[1] && (args.size < 3 || it.content == args[2]) }
                    ?.let { mapOf("group_id" to gid, "target_event_id" to args[1], "id" to it.id, "author" to it.pubKey, "reaction" to it.content) }
            }
        }

    private suspend fun awaitEdit(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        pollCondition(dataDir, rest, "await edit <gid> <event_id>", targetIdx = 1) { ctx, args ->
            onRows(ctx, args) { gid, rows ->
                val target = rows.event(args[1])
                val edited = target != null && target.id !in rows.deleted && rows.row(target)["edited"] == true
                if (target != null && edited) mapOf("group_id" to gid, "id" to target.id, "author" to target.pubKey, "content" to rows.content(target)) else null
            }
        }

    private suspend fun awaitDelete(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        pollCondition(dataDir, rest, "await delete <gid> <event_id>", targetIdx = 1) { ctx, args ->
            onRows(ctx, args) { gid, rows -> if (args[1] in rows.deleted) mapOf("group_id" to gid, "id" to args[1], "deleted" to true) else null }
        }

    private suspend fun awaitVote(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val voterInput = Args(rest).flag("from")
        return pollCondition(dataDir, rest, "await vote <gid> <poll_id> [--from USER]", targetIdx = 1, ownFlags = setOf("from")) { ctx, args ->
            val voter = voterInput?.let { ctx.requireUserHex(it) }
            onRows(ctx, args) { gid, rows ->
                val poll = rows.event(args[1])
                val tally = poll?.let { MarmotPolls.parsePoll(it) }?.let { rows.tally(poll, it) }
                val vote =
                    tally
                        ?.votes
                        ?.values
                        ?.filter { voter == null || it.voter == voter }
                        ?.maxByOrNull { it.votedAt }
                if (vote == null) {
                    null
                } else {
                    mapOf("group_id" to gid, "poll_id" to args[1], "id" to vote.responseId, "voter" to vote.voter, "options" to vote.optionIds.sorted(), "voters" to tally.voters)
                }
            }
        }
    }

    private suspend fun awaitRemoved(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        // A group this account was never in would count as "removed" at once; it must be known first.
        var wasMember = false
        return pollCondition(dataDir, rest, "await removed <gid> [npub]", targetIdx = 0, optional = 1) { ctx, args ->
            val gid = ctx.resolveGroupId(args[0])
            val target = args.getOrNull(1)?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val known = wasMember || ctx.marmot.isMember(gid) || ctx.marmot.groupEpoch(gid) != null || ctx.marmot.loadStoredMessages(gid).isNotEmpty()
            if (known) wasMember = true
            val inIt = ctx.marmot.isMember(gid) && ctx.marmot.memberPubkeys(gid).any { it.pubkey == target }
            if (known && !inIt) mapOf("group_id" to gid, "pubkey" to target, "epoch" to ctx.marmot.groupEpoch(gid)) else null
        }
    }

    private suspend fun awaitDisbanded(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        pollCondition(dataDir, rest, "await disbanded <gid>", targetIdx = 0) { ctx, args ->
            val gid = ctx.resolveGroupId(args[0])
            val lifecycle = ctx.marmot.lifecycle(gid)
            val disbanded = ctx.marmot.groupState(gid)?.isDisbanded == true || lifecycle == GroupLifecycleState.DISBANDED
            if (disbanded) mapOf("group_id" to gid, "disbanded" to true, "lifecycle" to lifecycle.name) else null
        }

    private suspend fun awaitRetention(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int =
        pollCondition(dataDir, rest, "await retention <gid> <secs>", targetIdx = 1) { ctx, args ->
            val wanted = args[1].toLongOrNull() ?: throw IllegalArgumentException("secs must be a whole number of seconds, got '${args[1]}'")
            val gid = ctx.resolveGroupId(args[0])
            if (ctx.marmot.isMember(gid) && ctx.marmot.retentionSeconds(gid) == wanted) {
                mapOf("group_id" to gid, "disappearing_secs" to wanted, "epoch" to ctx.marmot.groupEpoch(gid))
            } else {
                null
            }
        }

    /** [check] over the messages of the group named first in [args]. */
    private suspend fun onRows(
        ctx: Context,
        args: List<String>,
        check: (String, MarmotMessageRows) -> Map<String, Any?>?,
    ): Map<String, Any?>? {
        val gid = ctx.resolveGroupId(args[0])
        return check(gid, MarmotMessageRows.load(ctx, gid))
    }

    /**
     * The poll loop of every condition that is just a check after each sync: it takes [targetIdx] + 1
     * positionals (and up to [optional] more), `--timeout` and [ownFlags], which the caller reads.
     */
    private suspend fun pollCondition(
        dataDir: DataDir,
        rest: Array<String>,
        usage: String,
        targetIdx: Int,
        optional: Int = 0,
        ownFlags: Set<String> = emptySet(),
        check: suspend (Context, List<String>) -> Map<String, Any?>?,
    ): Int {
        val args = Args(rest)
        val timeoutSecs = args.longFlag("timeout", 30)
        ownFlags.forEach { args.flag(it) }
        args.rejectUnknown()
        args.rejectExtraPositionals(targetIdx + 1 + optional)
        val given = args.positional
        if (given.size <= targetIdx) return Output.error("bad_args", usage)
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val deadline = System.currentTimeMillis() + timeoutSecs * 1000
            while (System.currentTimeMillis() < deadline) {
                ctx.syncIncoming(timeoutMs = 3_000)
                val hit = check(ctx, given)
                if (hit != null) {
                    Output.emit(hit)
                    return 0
                }
                delay(1_500)
            }
            throw AwaitTimeout("condition never satisfied within ${timeoutSecs}s ($usage)")
        }
    }
}
