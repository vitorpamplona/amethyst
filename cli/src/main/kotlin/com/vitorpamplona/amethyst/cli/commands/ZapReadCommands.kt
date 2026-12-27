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
import com.vitorpamplona.amethyst.cli.lnurlTransport
import com.vitorpamplona.amethyst.cli.onchainBackend
import com.vitorpamplona.amethyst.cli.zapContext
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventRef
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.NotificationsLoader
import com.vitorpamplona.amethyst.commons.service.lnurl.HttpLnurlEndpointResolver
import com.vitorpamplona.amethyst.commons.service.zaps.ZapEntry
import com.vitorpamplona.amethyst.commons.service.zaps.ZapJudge
import com.vitorpamplona.amethyst.commons.service.zaps.ZapStanding
import com.vitorpamplona.amethyst.commons.service.zaps.ZapTally
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip57Zaps.zapraiser.zapraiserAmount
import com.vitorpamplona.quartz.nip75ZapGoals.ZapGoalEvent
import com.vitorpamplona.quartz.utils.toDoubleValue
import kotlinx.coroutines.CancellationException

/**
 * `amy zap list|received|verify`: the zaps an event or a person got over every rail, each judged as
 * the app judges it before counting it ([ZapJudge]). A receipt nobody can vouch for is listed but
 * not counted; a forged one is only numbered.
 */
internal object ZapReadCommands {
    private const val DEFAULT_LIMIT = 200

    /** One [ZapJudge] for [ctx]'s account: LNURL providers over HTTP, the explorer, and its own key for private zaps. */
    fun judge(
        ctx: Context,
        explorer: String?,
        timeoutMs: Long,
    ): ZapJudge =
        ZapJudge(
            receiptCheck = NotificationsLoader.receiptCheck(NoteSupport.access(ctx), HttpLnurlEndpointResolver(ctx.lnurlTransport()), timeoutMs),
            onchain = ctx.onchainBackend(explorer),
            openPrivate = { request ->
                try {
                    if (ctx.anonymous) null else ctx.signer.decryptZapEvent(request)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    // Not for this account: it stays an anonymous zap.
                    null
                }
            },
        )

    fun describe(zap: ZapEntry): Map<String, Any?> =
        mapOf(
            "event_id" to zap.event.id,
            "kind" to zap.event.kind,
            "rail" to zap.rail.code,
            "sender" to zap.sender,
            "recipient" to zap.recipient,
            "amount_sats" to zap.amountMillisats / 1000,
            "comment" to zap.comment,
            "status" to zap.standing.code,
            "counted" to zap.standing.counted,
            "reason" to zap.reason,
            "private" to zap.isPrivate,
            "poll_option" to zap.pollOption,
            "created_at" to zap.event.createdAt,
        )

    fun totals(tally: ZapTally): Map<String, Any?> =
        mapOf(
            "total_sats" to tally.totalMillisats / 1000,
            "counted" to tally.counted.size,
            "count" to tally.zaps.size,
            "forged" to tally.forged,
        )

    /** The zaps of [event], asked of where their receipts go: its author's inbox, ours, and a goal's own relays. */
    suspend fun load(
        ctx: Context,
        event: Event,
        args: Args,
        limit: Int,
        explorer: String?,
        timeoutMs: Long,
    ): Pair<ZapTally, List<String>> {
        val goalRelays = (event as? ZapGoalEvent)?.relays()?.relays.orEmpty()
        val own = if (ctx.anonymous) emptySet() else ctx.nip65ReadRelays()
        val relays = RawEventSupport.queryTargets(ctx, args) + goalRelays + ctx.zapContext(timeoutMs).inboxRelaysOf(event.pubKey) + own
        return ZapTally.load(NoteSupport.access(ctx), relays, ZapTally.filtersFor(event, limit), judge(ctx, explorer, timeoutMs), timeoutMs) to relays.map { it.url }
    }

    suspend fun locate(
        ctx: Context,
        input: String,
        timeoutMs: Long,
    ): Event {
        // A bad reference throws, which is a bad_args.
        val ref = EventRef.parse(input)
        return EventLocator.locate(NoteSupport.access(ctx), ref, refresh = false, timeoutMs = timeoutMs)?.event
            ?: throw CliFailure("not_found", "event $input not found in the store or on relays")
    }

    suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val target = args.positional(0, "event")
        val limit = args.intFlag("limit", DEFAULT_LIMIT)
        require(limit > 0) { "--limit must be positive" }
        val explorer = args.flag("explorer")
        val timeoutMs = args.timeoutMs(8)
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        EventRef.parse(target)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val event = locate(ctx, target, timeoutMs)
            val (tally, relays) = load(ctx, event, args, limit, explorer, timeoutMs)
            val raiser = event.zapraiserAmount()?.takeIf { it > 0 }
            Output.emit(
                mapOf("event_id" to event.id, "queried_relays" to relays) +
                    totals(tally) +
                    (raiser?.let { mapOf("zapraiser" to progress(it, tally.totalMillisats / 1000)) }.orEmpty()) +
                    mapOf("zaps" to tally.zaps.map(::describe)),
            )
            return 0
        }
    }

    /** How far [raisedSats] is towards [goalSats]. */
    fun progress(
        goalSats: Long,
        raisedSats: Long,
    ): Map<String, Any?> =
        mapOf(
            "goal_sats" to goalSats,
            "raised_sats" to raisedSats,
            "left_sats" to (goalSats - raisedSats).coerceAtLeast(0),
            "percent" to if (goalSats > 0) raisedSats * 100 / goalSats else 0,
        )

    suspend fun received(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val userArg = args.positionalOrNull(0)
        val limit = args.intFlag("limit", DEFAULT_LIMIT)
        require(limit > 0) { "--limit must be positive" }
        val since = args.flag("since")?.let { requireNotNull(it.toLongOrNull()) { "--since expects unix seconds, got '$it'" } }
        val until = args.flag("until")?.let { requireNotNull(it.toLongOrNull()) { "--until expects unix seconds, got '$it'" } }
        val explorer = args.flag("explorer")
        val timeoutMs = args.timeoutMs(8)
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val user = userArg?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val relays = RawEventSupport.queryTargets(ctx, args) + ctx.zapContext(timeoutMs).inboxRelaysOf(user)
            val tally = ZapTally.load(NoteSupport.access(ctx), relays, listOf(ZapTally.filterForUser(user, limit, since, until)), judge(ctx, explorer, timeoutMs), timeoutMs)
            Output.emit(
                mapOf("user" to user, "queried_relays" to relays.map { it.url }) +
                    totals(tally) +
                    mapOf(
                        "by_sender" to tally.bySender().map { mapOf("pubkey" to it.sender, "sats" to it.amount.toDoubleValue().toLong()) },
                        "zaps" to tally.zaps.map(::describe),
                    ),
            )
            return 0
        }
    }

    suspend fun verify(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val target = args.positional(0, "event")
        val explorer = args.flag("explorer")
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)
        EventRef.parse(target)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val event = locate(ctx, target, timeoutMs)
            val zap = judge(ctx, explorer, timeoutMs).judge(event) ?: return Output.error("bad_args", "a kind:${event.kind} is not a zap (${ZapTally.KINDS.joinToString(", ")})")
            Output.emit(mapOf("valid" to (zap.standing != ZapStanding.FORGED)) + describe(zap))
            return 0
        }
    }
}
