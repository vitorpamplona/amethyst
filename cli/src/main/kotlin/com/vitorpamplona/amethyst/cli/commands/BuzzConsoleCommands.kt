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
import com.vitorpamplona.amethyst.commons.model.buzz.AgentFleetAggregator
import com.vitorpamplona.quartz.buzz.amTurnMetrics.AgentTurnMetricEvent
import com.vitorpamplona.quartz.buzz.aoObserver.ObserverFrameEvent
import com.vitorpamplona.quartz.buzz.aoObserver.tags.FrameTag
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter

/** `amy buzz console|observe` — what my agents cost and what they are doing now, as the app's Agent Console shows it. */
object BuzzConsoleCommands {
    /**
     * `buzz console [--relays R,R] [--timeout SECS]` → fetches my kind-44200 turn metrics
     * (`#p` = me), NIP-44-decrypts them, and aggregates fleet + per-agent cost via the same
     * [AgentFleetAggregator] the app's Agent Console uses.
     */
    suspend fun console(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val relaysFlag = args.flag("relays")
        val timeoutMs = args.timeoutMs(15)
        args.rejectExtraPositionals(0)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.identity.pubKeyHex
            val relays = BuzzWorkspaceRelays.of(ctx, relaysFlag)

            val filter = Filter(kinds = listOf(AgentTurnMetricEvent.KIND), tags = mapOf("p" to listOf(me)))
            val decrypted =
                ctx
                    .drain(relays.associateWith { listOf(filter) }, timeoutMs, pendingOnAuthRequired = true)
                    .map { it.second }
                    .filterIsInstance<AgentTurnMetricEvent>()
                    .distinctBy { it.id }
                    .mapNotNull { e -> e.decryptOrNull(ctx.signer)?.let { (e.agentPubKey() ?: e.pubKey) to it } }
            val metrics = AgentFleetAggregator.aggregate(decrypted)

            Output.emit(
                mapOf(
                    "total_cost_usd" to metrics.totals.costUsd,
                    "total_tokens" to metrics.totals.totalTokens,
                    "input_tokens" to metrics.totals.inputTokens,
                    "output_tokens" to metrics.totals.outputTokens,
                    // null = never reported (NIP-AM: an omitted cache component is unknown, not zero)
                    "cache_read_tokens" to metrics.totals.cacheReadTokens,
                    "cache_write_tokens" to metrics.totals.cacheWriteTokens,
                    "turns" to metrics.totalTurns,
                    "sessions" to metrics.totalSessions,
                    "agents" to metrics.agents.size,
                    "estimated" to metrics.hasUnreliableEstimates,
                    "relays" to relays.map { it.url },
                    "breakdown" to
                        metrics.agents.map {
                            mapOf(
                                "agent" to it.agentPubKey,
                                "cost_usd" to it.totals.costUsd,
                                "tokens" to it.totals.totalTokens,
                                "input_tokens" to it.totals.inputTokens,
                                "output_tokens" to it.totals.outputTokens,
                                "cache_read_tokens" to it.totals.cacheReadTokens,
                                "cache_write_tokens" to it.totals.cacheWriteTokens,
                                "turns" to it.turns,
                                "sessions" to it.sessions,
                                "models" to it.models.sorted(),
                                "harnesses" to it.harnesses.sorted(),
                                "last_activity" to it.lastActivity,
                            )
                        },
                ),
            )
            return 0
        }
    }

    /**
     * `buzz observe RELAY [--live SECS]` → my agents' encrypted telemetry (kind 24200) as it arrives
     * in the next SECS (30). The frames are ephemeral: the relay keeps none, so there is no history.
     */
    suspend fun observe(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val relay = args.positionalOrNull(0)?.let(::buzzRelay) ?: return Output.error("bad_args", "buzz observe RELAY [--live SECS]")
        val liveSecs = args.longFlag("live", 30)
        require(liveSecs > 0) { "--live takes a number of seconds above 0" }
        args.rejectExtraPositionals(1)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = listOf(ctx.identity.pubKeyHex)
            // A read first, so the connection is signed in before the live REQ.
            ctx.drain(mapOf(relay to listOf(Filter(kinds = listOf(AgentTurnMetricEvent.KIND), tags = mapOf("p" to me), limit = 1))), 8_000)
            val filter = Filter(kinds = listOf(ObserverFrameEvent.KIND), tags = mapOf("p" to me))
            val live = BuzzMessageCommands.watchLive(ctx, relay, filter, liveSecs * 1000, ephemeral = true) { filter.match(it) }
            val frames =
                live.events.filterIsInstance<ObserverFrameEvent>().filter { it.frame() == FrameTag.TELEMETRY }.mapNotNull { frame ->
                    val telemetry = frame.decryptTelemetryOrNull(ctx.signer) ?: return@mapNotNull null
                    mapOf(
                        "id" to frame.id,
                        "agent" to (frame.agentPubKey() ?: frame.pubKey),
                        "seq" to telemetry.seq,
                        "timestamp" to telemetry.timestamp,
                        "kind" to telemetry.kind,
                        "channel" to telemetry.channelId,
                        "session_id" to telemetry.sessionId,
                        "turn_id" to telemetry.turnId,
                        "payload" to telemetry.payload,
                    )
                }
            Output.emit(mapOf("relay" to relay.url, "count" to frames.size, "frames" to frames, "closed" to live.closed))
            return 0
        }
    }
}
