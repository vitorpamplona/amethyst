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
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.count
import com.vitorpamplona.quartz.nip45Count.mergeCountResults

/**
 * `amy count [<same filter flags as fetch>] [--relay URL[,URL…]] [--timeout SECS]`
 *
 * NIP-45 COUNT: ask each relay how many events match the filter, without
 * downloading them (nak's `count`). Reports each relay's reply plus `total`, quartz's
 * `mergeCountResults`: relays hold the same events, so counts are never summed; it is
 * the largest one, or the HyperLogLog union of the relays that send registers.
 *
 * Thin assembly only: the COUNT round-trip lives in quartz
 * (`INostrClient.count`); this file builds the filter and shapes output.
 */
object CountCommand {
    val USAGE: String =
        """
        |NIP-45 COUNT (per-relay match counts, no event download):
        |  count  [--kind K[,K]] [--author U[,U]]       ask each relay how many events match the
        |         [--id ID[,ID]] [--tag e=ID,p=PK,…]     filter. Same filter flags as fetch;
        |         [--since TS] [--until TS] [--limit N]  --author/--id accept npub/nevent/note/hex.
        |         [--search TEXT] [--relay URL[,URL…]]   `total` is the largest count, or the HLL
        |         [--filter JSON|-] [--timeout SECS]     union when relays send it: never a sum.
        """.trimMargin()

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            System.err.println(USAGE)
            return 0
        }
        val args = Args(rest)
        val timeoutMs = args.timeoutMs(15)
        val query = QueryFlags.parse(args)
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectRepeated()
        args.rejectExtraPositionals(0)

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val filters = query.filters(ctx)
            val targets = QueryTargets.of(ctx, args)
            if (targets.all.isEmpty()) return Output.error("no_relays", "no relays available; pass --relay or run `amy relay add`")
            val relays = targets.relays

            val results = ctx.client.count(relays.associateWith { filters }, timeoutMs)
            val silent = (relays - results.keys).associateWith { RelayError(RelayError.NO_ANSWER, "no COUNT answer (refused, unreachable, or no NIP-45)") }
            val relayErrors = targets.refused + silent
            // Before, this read as "0 events", the one thing nobody had said.
            if (results.isEmpty()) return RelayError.noneServed(relayErrors)
            RelayError.warn(relayErrors)

            val merged = mergeCountResults(results.values)
            Output.emit(
                mapOf(
                    "queried_relays" to relays.map { it.url },
                    "responded" to results.size,
                    "total" to (merged?.count ?: 0),
                    "total_approximate" to (merged?.approximate == true),
                    "per_relay" to
                        results.map { (relay, res) ->
                            mapOf(
                                "relay" to relay.url,
                                "count" to res.count,
                                "approximate" to res.approximate,
                                "hll" to (res.hll != null),
                            )
                        },
                ) + (if (relayErrors.isEmpty()) emptyMap() else mapOf("relay_errors" to RelayError.toMap(relayErrors))),
            )
            return 0
        }
    }
}
