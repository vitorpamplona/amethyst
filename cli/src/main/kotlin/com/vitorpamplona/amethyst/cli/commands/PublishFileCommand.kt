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
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.DEFAULT_STREAM_IN_FLIGHT
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * `amy publish --file PATH [--relay URL…|--outbox]`: stream signed events from a file, a fifo or stdin
 * (`-`) to every named relay at once ([PublishFanOut]), the account's outbox without one, up to
 * `--in-flight` unanswered per relay. Each is parsed (for its id) and verified ([PublishSource]), then
 * sent as it was read, never re-serialized, and as soon as it arrives. Built for backfills, ingest
 * benchmarks and live bridges (`amy subscribe … | amy publish --file - …`): the summary counts every OK
 * by its reason and reports the OK round trip's percentiles. Events that fail to parse or verify are
 * counted and never sent. Unlike a plain `publish`, nothing goes into amy's own store.
 */
object PublishFileCommand {
    suspend fun run(
        dataDir: DataDir,
        args: Args,
    ): Int {
        val path = args.requireFlag("file")
        val relays = RawEventSupport.relayFlag(args)
        val outbox = args.bool("outbox")
        val inFlight = args.intFlag("in-flight", DEFAULT_STREAM_IN_FLIGHT)
        val skip = args.longFlag("skip", 0)
        val take = args.longFlag("take", Long.MAX_VALUE)
        val verify = !args.bool("no-verify")
        val progressSecs = args.longFlag("progress", 0)
        val idleMs = args.timeoutMs(30)
        args.rejectUnknown()
        if (inFlight < 1) throw BadArgs("--in-flight must be at least 1")

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val targets = if (outbox) relays else relays.ifEmpty { ctx.outboxRelays() }
            if (!outbox && targets.isEmpty()) return Output.error("no_relays", "no outbox relays configured; pass --relay or run `amy relay add`")
            val allowed = ctx.dialable(targets)
            (targets - allowed).forEach { Output.warn("${it.url} is not dialed: it is in your blocked relay list, or outside AMY_LOCAL_ONLY") }
            if (!outbox && allowed.isEmpty()) return Output.error("no_relays", "none of the relays may be dialed")

            val source = PublishSource(path, skip, take, verify)
            val total = PublishTally()
            val fanOut = PublishFanOut(ctx, inFlight, idleMs, total)
            val routes = if (outbox) OutboxRoutes(ctx, fallback = allowed) else null
            val started = System.nanoTime()
            coroutineScope {
                val progress = if (progressSecs > 0) launch { reportProgress(total, started, progressSecs * 1000) } else null
                try {
                    if (routes != null) fanOut.run(source.events(routes::learn), only = null, routes::of) else fanOut.run(source.events(), only = allowed) { allowed }
                } finally {
                    progress?.cancel()
                }
            }
            val elapsedMs = (System.nanoTime() - started) / 1_000_000
            val lanes = fanOut.used
            Output.emit(summary(lanes, total, source, routes, started, elapsedMs, single = !outbox && targets.size == 1))
            // A stall left part of the file unsent, and a dropped line is one the relay lacks: a script
            // that goes by the exit code must not take either for a whole copy. So is a run nothing landed from.
            val sent = lanes.sumOf { it.sent }
            val nothingLanded = total.accepted.get() + total.duplicates.get() == 0L && sent > 0
            return if (lanes.any { it.stalled } || source.dropped() > 0 || (routes?.unrouted?.get() ?: 0) > 0 || nothingLanded) 1 else 0
        }
    }

    private suspend fun reportProgress(
        tally: PublishTally,
        started: Long,
        everyMs: Long,
    ) {
        var lastOks = 0L
        var lastAt = started
        while (true) {
            delay(everyMs)
            val now = System.nanoTime()
            val oks = tally.answered()
            val rate = (oks - lastOks) * 1_000_000_000.0 / (now - lastAt)
            System.err.println(
                "publish: ${(now - started) / 1_000_000_000}s $oks answered (" +
                    "${tally.accepted.get()} accepted, ${tally.duplicates.get()} duplicate, ${tally.refused.get()} refused, " +
                    "${tally.unanswered.get()} unanswered) ${"%.0f".format(rate)} ev/s",
            )
            lastOks = oks
            lastAt = now
        }
    }

    /** With one relay, its answers and the source's counts. With several, the totals, and each relay's own under `relays`. */
    private fun summary(
        lanes: List<PublishFanOut.Lane>,
        total: PublishTally,
        source: PublishSource,
        routes: OutboxRoutes?,
        started: Long,
        elapsedMs: Long,
        single: Boolean,
    ): Map<String, Any?> {
        val answeringMs = total.answeringMs(started) ?: elapsedMs
        val head = if (single) mapOf("relay" to lanes.first().relay.url) else emptyMap()
        val counted = head + answers(total, lanes.sumOf { it.sent })
        val read =
            linkedMapOf(
                "unparseable" to source.unparseable.get(),
                "bad_signatures" to source.badSignatures.get(),
                "stalled" to lanes.any { it.stalled },
                "bytes" to source.bytes.get(),
                "elapsed_ms" to elapsedMs,
            ) + speed(total, answeringMs) +
                mapOf("mb_per_sec" to if (answeringMs > 0) Math.round(source.bytes.get() / 1000.0 / answeringMs * 100) / 100.0 else 0.0) +
                roundTrips(total)
        if (single) return counted + read + failure(lanes.first())
        return counted + read + (routes?.let { mapOf("unrouted" to it.unrouted.get()) } ?: emptyMap()) +
            mapOf(
                "relays" to
                    lanes.map { lane ->
                        mapOf("relay" to lane.relay.url) + answers(lane.tally, lane.sent) +
                            mapOf("stalled" to lane.stalled, "unsent" to lane.unsent.get()) + failure(lane) +
                            speed(lane.tally, lane.tally.answeringMs(started) ?: elapsedMs) + roundTrips(lane.tally)
                    },
            )
    }

    private fun failure(lane: PublishFanOut.Lane): Map<String, String> = lane.failure?.let { mapOf("failure" to it) } ?: emptyMap()

    private fun answers(
        tally: PublishTally,
        sent: Int,
    ): Map<String, Any?> =
        linkedMapOf(
            "sent" to sent,
            "accepted" to tally.accepted.get(),
            "duplicate" to tally.duplicates.get(),
            "refused" to tally.refused.get(),
            "unanswered" to tally.unanswered.get(),
            "refused_reasons" to tally.reasons(),
        )

    private fun speed(
        tally: PublishTally,
        answeringMs: Long,
    ): Map<String, Any?> = linkedMapOf("answering_ms" to answeringMs, "events_per_sec" to if (answeringMs > 0) Math.round(tally.answered() * 1000.0 / answeringMs) else 0)

    private fun roundTrips(tally: PublishTally): Map<String, Any?> {
        val ms = tally.latencies()

        fun pct(p: Double): Long = if (ms.isEmpty()) 0 else ms[((ms.size - 1) * p).toInt()]
        return mapOf("ok_ms" to linkedMapOf("p50" to pct(0.50), "p90" to pct(0.90), "p99" to pct(0.99), "max" to (ms.lastOrNull() ?: 0)))
    }
}
