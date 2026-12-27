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
import com.vitorpamplona.amethyst.commons.goals.actions.ZapGoalTemplates
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventRef
import com.vitorpamplona.amethyst.commons.relays.dialableWriteRelays
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip75ZapGoals.ZapGoalEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * `amy goal …`, NIP-75 zap goals: `create` builds one with commons' [ZapGoalTemplates] (the app's
 * new-goal screen), counted on your outbox relays; `show` tallies one from the relays it names, and
 * `list` prints a user's.
 */
object ZapGoalCommand {
    val USAGE: String =
        """
        |Zap goals (NIP-75):
        |  goal create --amount SATS [DESCRIPTION]    publish a kind:9041 goal, counted on your
        |    [--summary S] [--image URL]                outbox relays
        |    [--website URL] [--closed-at UNIX]
        |    [--relay URL]
        |  goal show EVENT [--limit N] [--relay R]    a goal and its progress: checked zaps from its
        |    [--explorer URL] [--timeout SECS]          own relays, none made after it closed
        |  goal list [USER] [--limit N] [--relay R]   USER's goals (yours by default), newest first
        |    [--timeout SECS]
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "goal",
            tail,
            "goal <create|show|list>",
            mapOf(
                "create" to { rest -> create(dataDir, rest) },
                "show" to { rest -> show(dataDir, rest) },
                "list" to { rest -> list(dataDir, rest) },
            ),
            help = USAGE,
        )

    private fun describe(goal: ZapGoalEvent): Map<String, Any?> =
        mapOf(
            "event_id" to goal.id,
            "pubkey" to goal.pubKey,
            "description" to goal.content,
            "summary" to goal.summary(),
            "image" to goal.image(),
            "goal_sats" to goal.amount()?.let { it / 1000 },
            "closed_at" to goal.closedAt(),
            "closed" to (goal.closedAt()?.let { it <= TimeUtils.now() } ?: false),
            "created_at" to goal.createdAt,
            "relays" to
                goal
                    .relays()
                    ?.relays
                    .orEmpty()
                    .map { it.url },
            "beneficiaries" to goal.beneficiaries().map { mapOf("id" to it.mainId(), "weight" to it.weight) },
            "linked_event" to goal.goalEventId(),
            "linked_address" to goal.goalAddressId(),
        )

    private suspend fun show(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val target = args.positional(0, "event")
        val limit = args.intFlag("limit", 500)
        require(limit > 0) { "--limit must be positive" }
        val explorer = args.flag("explorer")
        val timeoutMs = args.timeoutMs(8)
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        EventRef.parse(target)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val goal = ZapReadCommands.locate(ctx, target, timeoutMs) as? ZapGoalEvent ?: return Output.error("bad_args", "$target is not a zap goal (kind:${ZapGoalEvent.KIND})")
            val (all, relays) = ZapReadCommands.load(ctx, goal, args, limit, explorer, timeoutMs)
            // NIP-75: a zap made after closed_at does not count.
            val tally = goal.closedAt()?.let { all.until(it) } ?: all
            Output.emit(
                describe(goal) +
                    ZapReadCommands.progress((goal.amount() ?: 0L) / 1000, tally.totalMillisats / 1000) +
                    ZapReadCommands.totals(tally) +
                    mapOf(
                        "after_close" to all.zaps.size - tally.zaps.size,
                        "queried_relays" to relays,
                        "zaps" to tally.zaps.map(ZapReadCommands::describe),
                    ),
            )
            return 0
        }
    }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val userArg = args.positionalOrNull(0)
        val limit = args.intFlag("limit", 50)
        require(limit > 0) { "--limit must be positive" }
        val timeoutMs = args.timeoutMs(8)
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val user = userArg?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val filter = Filter(kinds = listOf(ZapGoalEvent.KIND), authors = listOf(user), limit = limit)
            val relays = RawEventSupport.queryTargets(ctx, args) + ctx.relaysOf(user)?.dialableWriteRelays().orEmpty()
            ctx.drain(relays.associateWith { listOf(filter) }, timeoutMs)
            val goals =
                ctx.store
                    .query<Event>(filter)
                    .filterIsInstance<ZapGoalEvent>()
                    .sortedByDescending { it.createdAt }
            Output.emit(mapOf("user" to user, "count" to goals.size, "goals" to goals.map(::describe)))
            return 0
        }
    }

    private suspend fun create(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val description = ActionSupport.text(args, 0).orEmpty()
        val amount = args.flag("amount")?.toLongOrNull() ?: return Output.error("bad_args", "goal create needs --amount SATS")
        val closedAtRaw = args.flag("closed-at")
        val closedAt = closedAtRaw?.toLongOrNull()
        if (closedAtRaw != null && closedAt == null) return Output.error("bad_args", "--closed-at is unix seconds")
        val summary = args.flag("summary")
        val image = args.flag("image")
        val website = args.flag("website")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val outbox = ctx.outboxRelays()
            val template =
                ZapGoalTemplates.goal(description, amount, outbox.ifEmpty { relays }, closedAt, image, summary, website)
                    ?: return@use Output.error("bad_args", "--amount must be positive")
            ActionSupport.broadcastLikeTheApp(ctx, template, relays, { mapOf("amount_sats" to amount) })
        }
    }
}
