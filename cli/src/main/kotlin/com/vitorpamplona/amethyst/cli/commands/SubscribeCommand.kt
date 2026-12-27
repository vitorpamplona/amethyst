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

import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.PreAuth
import com.vitorpamplona.quartz.nip01Core.relay.client.single.newSubId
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
        val input = RawEventSupport.filterInput(args)
        val named = RawEventSupport.targetRelays(args)
        val preAuth = PreAuth.requested(args)
        args.rejectUnknown()

        Context.openOrAnonymous(dataDir).use { ctx ->
            val filter = RawEventSupport.buildFilter(ctx, input)
            ctx.prepare()
            val relays = RawEventSupport.queryTargets(ctx, named)
            if (relays.isEmpty()) return Output.error("no_relays", "no relays available; pass --relay or run `amy relay add`")

            // One event per line is all of stdout here, so what came of each login is on stderr alone.
            val _ = PreAuth.run(ctx, preAuth, relays, PRE_AUTH_TIMEOUT_MS)

            return coroutineScope {
                val subId = newSubId()
                val stream = LiveStream(ctx.client, relays, this, unverified)
                ctx.client.subscribe(subId, relays.associateWith { listOf(filter) }, stream)
                try {
                    Output.whileOpen { follow(stream, timeoutMs) }
                } finally {
                    ctx.client.unsubscribe(subId)
                    coroutineContext.cancelChildren()
                }
                // A stream that some relay served has done its job, however it ended.
                if (stream.anyServed || Output.isClosed) 0 else emitWithRelayErrors(mapOf("count" to 0), relays, stream.failures())
            }
        }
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
