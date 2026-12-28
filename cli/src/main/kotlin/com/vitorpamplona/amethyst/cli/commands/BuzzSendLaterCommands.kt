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
import com.vitorpamplona.amethyst.commons.actions.BuzzActions
import com.vitorpamplona.quartz.buzz.slSendLater.ScheduledSendEvent
import com.vitorpamplona.quartz.buzz.slSendLater.ScheduledSendStatusEvent
import com.vitorpamplona.quartz.buzz.slSendLater.SendLaterDescriptor
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.delay

/**
 * `amy buzz send-later …` — NIP-SL: the author signs a channel message dated `T` now and hands it to
 * the relay in a kind-30360 instruction; the relay posts it at `T` and reports in a relay-signed 30361.
 * The relay must advertise `nip-sl` (its `send_later` NIP-11 block names its key and limits).
 */
object BuzzSendLaterCommands {
    private val USAGE =
        """
        |amy buzz send-later schedule RELAY GID <text> (--in SECS | --at T) [--force]
        |    [--reply-to MSG [--broadcast]] [--mention P,P] [--mention-group H,H]
        |    [--file PATH[,PATH]] [--cw REASON] [--expiration T]
        |amy buzz send-later list RELAY
        |amy buzz send-later status RELAY SEND_ID [--wait SECS]
        |amy buzz send-later cancel RELAY SEND_ID
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "buzz send-later",
            tail,
            USAGE,
            mapOf(
                "schedule" to { rest -> schedule(dataDir, rest) },
                "list" to { rest -> list(dataDir, rest) },
                "status" to { rest -> status(dataDir, rest) },
                "cancel" to { rest -> cancel(dataDir, rest) },
            ),
        )

    private suspend fun descriptorOf(
        ctx: Context,
        relay: NormalizedRelayUrl,
    ): SendLaterDescriptor? = SendLaterDescriptor.from(ctx.relayInfo(relay))

    private suspend fun schedule(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val relay = args.positionalOrNull(0)?.let(::buzzRelay) ?: return Output.error("bad_args", USAGE)
        val groupId = args.positionalOrNull(1) ?: return Output.error("bad_args", USAGE)
        if (args.positionalOrNull(2) == null && !args.given("file")) return Output.error("bad_args", USAGE)
        val draft = BuzzComposer.parse(args, args.positionalOrNull(2).orEmpty())
        val inSecs = args.longFlagOrNull("in", min = 0)
        val atArg = args.futureFlag("at")
        val replyTo = args.flag("reply-to")
        val broadcast = args.bool("broadcast")
        if (broadcast && replyTo == null) return Output.error("bad_args", "--broadcast shows a thread reply in the channel too: give --reply-to MSG")
        // Checked before the relay is asked anything: `--force` sends what the relay would refuse, for tests.
        val force = args.bool("force")
        args.rejectUnknown()
        if (inSecs != null && atArg != null) return Output.error("bad_args", "give --in or --at, not both")
        val at = atArg ?: inSecs?.let { TimeUtils.now() + it } ?: return Output.error("bad_args", "give --in SECS or --at TS")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val descriptor = descriptorOf(ctx, relay)
            if (!force) {
                if (descriptor == null) return Output.error("unsupported", "${relay.url} does not advertise ${SendLaterDescriptor.EXTENSION}")
                if (!descriptor.accepting) return Output.error("unsupported", "${relay.url} is not accepting new scheduled sends")
                if (!descriptor.accepts(at, TimeUtils.now())) return Output.error("bad_args", "$at is outside the relay's window (up to ${descriptor.maxNotBeforeDelta}s ahead)")
            }
            val parent = replyTo?.let { BuzzMessageCommands.fetchById(ctx, relay, it) ?: return Output.error("not_found", "message $it is not on ${relay.url}") }
            val composed = draft.compose(ctx, relay, groupId, parent, broadcast, createdAt = at)
            val scheduled = BuzzActions.scheduleSend(ctx.signer, composed.template, at)
            return BuzzMessageCommands.publishOne(
                ctx,
                relay,
                scheduled.instruction,
                mapOf("send_id" to scheduled.sendId, "message_id" to scheduled.message.id, "not_before" to at, "group_id" to groupId, "reply_to" to parent?.id) + composed.fields,
            )
        }
    }

    private suspend fun read(
        ctx: Context,
        relay: NormalizedRelayUrl,
        sendId: String?,
    ): List<Map<String, Any?>> {
        val me = ctx.signer.pubKey
        val relayKey = descriptorOf(ctx, relay)?.relayKey
        val filters =
            if (sendId != null) {
                listOf(
                    Filter(kinds = listOf(ScheduledSendEvent.KIND), authors = listOf(me), tags = mapOf("d" to listOf(sendId))),
                    // NIP-SL: a 30361 is p-gated; the relay serves it only to a filter that names `#p` = me.
                    Filter(
                        kinds = listOf(ScheduledSendStatusEvent.KIND),
                        tags = mapOf("p" to listOf(me), "d" to listOf(ScheduledSendStatusEvent.dFor(me, sendId))),
                    ),
                )
            } else {
                SendLaterDescriptor.followFilters(me, limit = 200)
            }
        val events = ctx.drain(mapOf(relay to filters), 8_000).map { it.second }
        val instructions =
            events
                .filterIsInstance<ScheduledSendEvent>()
                .filter { it.pubKey == me }
                .groupBy { it.sendId() }
                .mapValues { (_, all) -> all.maxBy { it.createdAt } }
        // Only the relay's own key may report on a send.
        val statuses =
            events
                .filterIsInstance<ScheduledSendStatusEvent>()
                .filter { relayKey == null || it.pubKey == relayKey }
                .filter { it.author() == me }
                .groupBy { it.sendId() }
                .mapValues { (_, all) -> all.maxBy { it.createdAt } }
        return (instructions.keys + statuses.keys.filterNotNull()).distinct().map { id ->
            val instruction = instructions[id]
            val status = statuses[id]
            val message: Event? = instruction?.message()
            mapOf(
                "send_id" to id,
                "generation" to instruction?.generation(),
                "cancelled" to (instruction?.isCancel() == true),
                "not_before" to instruction?.notBefore(),
                "message_id" to message?.id,
                "content" to message?.content,
                "status" to status?.status(),
                "reason" to status?.reason(),
                "status_generation" to status?.generation(),
                "posted_id" to status?.messageId(),
                "status_author" to status?.pubKey,
            )
        }
    }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val relay = args.positionalOrNull(0)?.let(::buzzRelay) ?: return Output.error("bad_args", USAGE)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val rows = read(ctx, relay, null)
            Output.emit(mapOf("relay" to relay.url, "count" to rows.size, "sends" to rows))
            return 0
        }
    }

    /** `status RELAY SEND_ID [--wait SECS]`: the send's latest state; with `--wait`, until the relay reports on it. */
    private suspend fun status(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val relay = args.positionalOrNull(0)?.let(::buzzRelay) ?: return Output.error("bad_args", USAGE)
        val sendId = args.positionalOrNull(1) ?: return Output.error("bad_args", USAGE)
        val waitSecs = args.longFlag("wait", 0)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val deadline = TimeUtils.now() + waitSecs
            var row = read(ctx, relay, sendId).firstOrNull()
            while (row?.get("status") == null && TimeUtils.now() < deadline) {
                delay(1_000)
                row = read(ctx, relay, sendId).firstOrNull()
            }
            if (row == null) return Output.error("not_found", "no send $sendId on ${relay.url}")
            Output.emit(row + ("relay" to relay.url))
            return 0
        }
    }

    private suspend fun cancel(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val relay = args.positionalOrNull(0)?.let(::buzzRelay) ?: return Output.error("bad_args", USAGE)
        val sendId = args.positionalOrNull(1) ?: return Output.error("bad_args", USAGE)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val current =
                ctx
                    .drain(mapOf(relay to listOf(Filter(kinds = listOf(ScheduledSendEvent.KIND), authors = listOf(ctx.signer.pubKey), tags = mapOf("d" to listOf(sendId))))), 8_000)
                    .map { it.second }
                    .filterIsInstance<ScheduledSendEvent>()
                    .maxByOrNull { it.createdAt }
            // Without the stored instruction, generation 2 still names "the one after the first".
            val generation = (current?.generation() ?: 1) + 1
            // The cancel must win NIP-01 ordering against the stored generation.
            val createdAt = maxOf(TimeUtils.now(), (current?.createdAt ?: 0) + 1)
            val signed = ctx.signer.sign(ScheduledSendEvent.buildCancel(sendId, generation, createdAt))
            return BuzzMessageCommands.publishOne(ctx, relay, signed, mapOf("send_id" to sendId, "generation" to generation))
        }
    }
}
