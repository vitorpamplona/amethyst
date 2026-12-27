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
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.newSubId
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.awaitCancellation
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
 * Each event is signature-verified before printing; bad ones are dropped.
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
        |         [--timeout SECS] [RELAY…]
        |         [--filter JSON|-]                     NIP-01 filters as JSON, as in fetch; several
        |                                                go into one subscription. Without a filter
        |                                                flag they are read from stdin until it ends.
        |         [--references [--nevent-always]]      a nevent or naddr per event instead of the
        |                                                event, with the relay it came from as hint
        |
        |  Under --json the output is an NDJSON stream: one raw signed-event
        |  JSON object per line on stdout, in arrival order (not a single
        |  wrapping object). --jsonl prints each event exactly as its relay
        |  sent it. Bad-signature events are dropped.
        """.trimMargin()

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help") {
            return Output.help(USAGE)
        }
        val args = RawEventSupport.filterArgs(rest)
        val timeoutMs = args.timeoutMsOrNull()
        val references = args.bool("references")
        val neventAlways = args.bool("nevent-always")
        val filters = FilterInputs.of(args, RawEventSupport.buildFilter(args))
        val named = RawEventSupport.targetRelays(args)
        args.rejectUnknown()
        if (neventAlways && !references) throw BadArgs("--nevent-always goes with --references")
        if (references && Output.mode == Output.Mode.JSONL) throw BadArgs("--jsonl prints the events, --references a code for each: use one")

        return filters.all { stream(dataDir, it, named, timeoutMs) { relay, event -> if (references) reference(relay, event, neventAlways) else Output.streamed(event) } }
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

    /** Prints what matches any of [filters], all in one subscription, until [timeoutMs] or nobody reads any more. */
    private suspend fun stream(
        dataDir: DataDir,
        filters: List<Filter>,
        named: Set<NormalizedRelayUrl>,
        timeoutMs: Long?,
        print: (NormalizedRelayUrl, Event) -> Unit,
    ): Int {
        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val relays = RawEventSupport.queryTargets(ctx, named)
            if (relays.isEmpty()) return Output.error("no_relays", "no relays available; pass --relay or run `amy relay add`")

            val subId = newSubId()
            val listener =
                object : SubscriptionListener {
                    override suspend fun onEvent(
                        event: Event,
                        isLive: Boolean,
                        relay: NormalizedRelayUrl,
                        forFilters: List<Filter>?,
                    ) {
                        if (event.verify()) print(relay, event)
                    }
                }

            ctx.client.subscribe(subId, relays.associateWith { filters }, listener)
            try {
                Output.whileOpen {
                    if (timeoutMs == null) awaitCancellation()
                    val _ = withTimeoutOrNull(timeoutMs) { awaitCancellation() }
                }
            } finally {
                ctx.client.unsubscribe(subId)
            }
            return 0
        }
    }
}
