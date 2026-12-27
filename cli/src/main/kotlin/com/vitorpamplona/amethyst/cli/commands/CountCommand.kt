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
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.count
import com.vitorpamplona.quartz.nip45Count.mergeCountResults
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

/**
 * `amy count [<same filter flags as fetch>] [--relay URL[,URL…]] [--timeout SECS]`
 *
 * NIP-45 COUNT: ask each relay how many events match the filter, without
 * downloading them (nak's `count`). Reports each relay's reply plus one `total`:
 * relays that send HyperLogLog registers are united into an estimate without
 * double counting; without registers it is the largest count, since a sum would
 * count an event once per relay that holds it.
 *
 * Thin assembly only: the COUNT round-trip lives in quartz
 * (`INostrClient.count`); this file builds the filter and shapes output.
 */
object CountCommand {
    val USAGE: String =
        """
        |NIP-45 COUNT (per-relay match counts, no event download):
        |  count  [--kind K[,K]] [--author U[,U]]       ask each relay how many events match the
        |         [--id ID[,ID]] [--tag e=ID,p=PK,…]     filter. Same filter flags as fetch.
        |         [--since TS] [--until TS] [--limit N]
        |         [--search TEXT] [--relay URL[,URL…]]
        |         [--timeout SECS] [RELAY…]
        |         [--filter JSON|-]                      NIP-01 filters as JSON, as in fetch: one
        |                                                result each. Without a filter flag they are
        |                                                read from stdin.
        |         [--pre-auth]                           log in to the relays (NIP-42) first.
        |
        |  `total` counts an event held by several relays once: an estimate (`approximate: true`)
        |  from the relays that send HyperLogLog registers (`hll: true`), and never less than the
        |  largest count. When no relay sends them it is the largest count. No answer from any
        |  relay is an error (`no_relay_served`), not a count of 0.
        |
        |${RawEventSupport.VALUES_HELP}
        """.trimMargin()

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help") {
            return Output.help(USAGE)
        }
        val args = RawEventSupport.filterArgs(rest)
        val timeoutMs = args.timeoutMs(15)
        val filters = FilterInputs.of(args, RawEventSupport.filterInput(args))
        val named = RawEventSupport.targetRelays(args)
        val preAuth = PreAuth.requested(args)
        args.rejectUnknown()

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val relays = RawEventSupport.queryTargets(ctx, named)
            if (relays.isEmpty()) return Output.error("no_relays", "no relays available; pass --relay or run `amy relay add`")

            val login = PreAuth.run(ctx, preAuth, relays, timeoutMs)
            return filters.forEach(ctx::requireUserHex) { count(ctx, it, relays, timeoutMs, login) }
        }
    }

    private suspend fun count(
        ctx: Context,
        filter: Filter,
        relays: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
        login: Map<String, Any?>,
    ): Int {
        val results = ctx.client.count(relays.associateWith { listOf(filter) }, timeoutMs)

        // Quartz's count leaves out a relay that refused, failed or stayed silent, without its reason.
        val silent = (relays - results.keys).associateWith { RelayError(NO_COUNT, "gave no count: it refused, could not be reached, or does not support NIP-45") }
        // One relay's own count beats the estimate its registers give; several are united, and the
        // union can't be smaller than what one relay holds.
        val merged = results.values.singleOrNull() ?: mergeCountResults(results.values)
        val total = maxOf(merged?.count ?: 0, results.values.maxOfOrNull { it.count } ?: 0)
        return emitWithRelayErrors(
            mapOf(
                "queried_relays" to relays.map { it.url },
                "responded" to results.size,
                "total" to total,
                "approximate" to (merged?.approximate ?: false),
                "per_relay" to
                    results.map { (relay, res) ->
                        mapOf(
                            "relay" to relay.url,
                            "count" to res.count,
                            "approximate" to res.approximate,
                            "hll" to (res.hll != null),
                        )
                    },
            ) + login,
            relays,
            silent,
            served = results.isNotEmpty(),
        )
    }
}
