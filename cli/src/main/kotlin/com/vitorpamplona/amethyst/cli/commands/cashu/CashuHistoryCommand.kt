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
package com.vitorpamplona.amethyst.cli.commands.cashu

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.quartz.nip60Cashu.history.CashuSpendingHistoryEvent
import com.vitorpamplona.quartz.utils.runCatchingCancellable

/** `amy cashu history`: the wallet's kind:7376 records, newest first, from the local store. */
internal object CashuHistoryCommand {
    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val limit = args.intFlag("limit", 50)
        val since = args.longFlag("since", 0L)
        val until = args.longFlag("until", Long.MAX_VALUE)
        val sync = args.bool("sync")
        args.rejectUnknown()
        args.rejectExtraPositionals(0)
        require(limit > 0) { "--limit must be positive" }
        Context.open(dataDir).use { ctx ->
            if (sync) ctx.cashu.sync()
            val matching = ctx.cashuSnapshot().history.filter { it.createdAt in since..until }
            Output.emit(mapOf("total" to matching.size, "history" to matching.take(limit).map { describe(ctx, it) }))
            return 0
        }
    }

    /** One entry; `readable` is false when the signer could not open it, instead of leaving it out of the count. */
    private suspend fun describe(
        ctx: Context,
        entry: CashuSpendingHistoryEvent,
    ): Map<String, Any?> {
        val base =
            mapOf(
                "event_id" to entry.id,
                "created_at" to entry.createdAt,
                "nutzap_senders" to entry.nutzapSenders(),
            )
        return base +
            runCatchingCancellable {
                mapOf(
                    "readable" to true,
                    "direction" to entry.direction(ctx.signer)?.code,
                    "amount" to entry.amount(ctx.signer),
                    "unit" to entry.unit(ctx.signer),
                    "references" to entry.tokenReferences(ctx.signer).map { mapOf("event_id" to it.eventId, "marker" to it.marker) },
                )
            }.getOrElse { mapOf("readable" to false) }
    }
}
