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

import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.PreAuth
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.single.newSubId
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/**
 * `amy subscribe [<same filter flags as fetch>] [--relay URL[,URL…]]
 *                [--timeout SECS]`
 *
 * The live-streaming half of nak's `req`: open a subscription and print each
 * matching event as it arrives — one object per line (NDJSON under `--json`).
 * Unlike `fetch` it does not stop at EOSE; it streams until `--timeout` SECS
 * elapse, or until the process is interrupted when no timeout is given.
 *
 * Each event is signature-verified before printing, and printed once however many relays send it.
 */
object SubscribeCommand {
    val USAGE: String =
        """
        |amy subscribe — live stream: print each event as it arrives
        |
        |  subscribe [--kind K[,K]] [--author U[,U]]   same filter flags as fetch. Does not stop
        |         [--id ID[,ID]] [--tag e=ID,p=PK,…]    at EOSE; streams until --timeout SECS
        |         [--since TS] [--until TS] [--limit N]  elapse or the process is interrupted.
        |         [--search TEXT] [--relay URL[,URL…]]  or until nobody reads its output.
        |         [--timeout SECS] [--no-verify] [RELAY…]
        |         [--filter JSON|-]                     NIP-01 filters as JSON, as in fetch; several
        |                                                go into one subscription. Without a filter
        |                                                flag they are read from stdin until it ends.
        |         [--references [--nevent-always]]      a nevent or naddr per event instead of the
        |                                                event, with the relay it came from as hint
        |
        |  Under --json the output is an NDJSON stream: one raw signed-event
        |  JSON object per line on stdout, in arrival order (not a single
        |  wrapping object). --jsonl prints each event exactly as its relay
        |  sent it. Events with a wrong id or signature are dropped, unless
        |  --no-verify prints them with a warning on stderr; an event several
        |  relays send is printed once.
        |
        |  A relay that refuses or can't be reached is a warning on stderr. When every relay
        |  refused, or none answered by --timeout (without one: none could be reached for 60
        |  seconds), the exit code is 1 with `no_relay_served`.
        |
        |${RawEventSupport.VALUES_HELP}
        """.trimMargin()

    private const val PRE_AUTH_TIMEOUT_MS = 15_000L

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help") {
            return Output.help(USAGE)
        }
        val args = RawEventSupport.filterArgs(rest)
        val timeoutMs = args.timeoutMsOrNull()
        val unverified = args.bool("no-verify")
        val references = args.bool("references")
        val neventAlways = args.bool("nevent-always")
        val filters = FilterInputs.of(args, RawEventSupport.filterInput(args))
        val named = RawEventSupport.targetRelays(args)
        val preAuth = PreAuth.requested(args)
        args.rejectUnknown()
        if (neventAlways && !references) throw BadArgs("--nevent-always goes with --references")
        if (references && Output.mode == Output.Mode.JSONL) throw BadArgs("--jsonl prints the events, --references a code for each: use one")

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val relays = RawEventSupport.queryTargets(ctx, named)
            if (relays.isEmpty()) return Output.error("no_relays", "no relays available; pass --relay or run `amy relay add`")

            return filters.all(ctx::requireUserHex) { all ->
                // One event per line is all of stdout here, so what came of each login is on stderr alone.
                val _ = PreAuth.run(ctx, preAuth, relays, PRE_AUTH_TIMEOUT_MS)
                stream(ctx, all, relays, timeoutMs, unverified) { relay, event -> if (references) reference(relay, event, neventAlways) else Output.streamed(event) }
            }
        }
    }

    /** A code per line, as `fetch --references`; an object with it under `--json`. */
    private fun reference(
        relay: NormalizedRelayUrl,
        event: Event,
        neventAlways: Boolean,
    ) {
        val code = EventReferences.code(event, listOf(relay), neventAlways)
        if (Output.mode == Output.Mode.TEXT) Output.bare(code) else Output.emit(mapOf("reference" to code, "id" to event.id, "relay" to relay.url))
    }

    /** Prints what matches any of [filters], all in one subscription, until [timeoutMs], no relay is left or nobody reads any more. */
    private suspend fun stream(
        ctx: Context,
        filters: List<Filter>,
        relays: Set<NormalizedRelayUrl>,
        timeoutMs: Long?,
        unverified: Boolean,
        print: (NormalizedRelayUrl, Event) -> Unit,
    ): Int =
        coroutineScope {
            val subId = newSubId()
            val stream = LiveStream(ctx.client, relays, filters, this, unverified, print)
            ctx.client.subscribe(subId, relays.associateWith { filters }, stream)
            try {
                Output.whileOpen { follow(stream, timeoutMs) }
            } finally {
                ctx.client.unsubscribe(subId)
                coroutineContext.cancelChildren()
            }
            // A stream that some relay served has done its job, however it ended.
            if (stream.anyServed || Output.isClosed) 0 else emitWithRelayErrors(mapOf("count" to 0), relays, stream.failures())
        }

    /**
     * Streams until [timeoutMs] is over or no relay is left. Relays that can't be reached are retried
     * by the client, so without a timeout they get [CONNECT_GRACE_MS] to come up before a run
     * with nobody else to listen to gives up.
     */
    private suspend fun follow(
        stream: LiveStream,
        timeoutMs: Long?,
    ) {
        if (timeoutMs != null) {
            withTimeoutOrNull(timeoutMs) { stream.allRefused.await() }
        } else {
            withTimeoutOrNull(CONNECT_GRACE_MS) { stream.allRefused.await() }
            if (!stream.allFailed) stream.allRefused.await()
        }
    }

    private const val CONNECT_GRACE_MS = 60_000L
}
