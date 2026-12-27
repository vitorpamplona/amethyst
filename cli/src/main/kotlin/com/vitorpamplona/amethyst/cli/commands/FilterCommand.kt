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

import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output

/**
 * `amy filter [--kind …] [--author …] [--id …] [--tag …] [--since/--until TS]
 *             [--limit N] [--search TEXT]` — assemble a NIP-01 filter JSON
 * from flags and print it (nak's `filter`): for piping into another tool, or to see
 * what `fetch`/`subscribe` would send. Same flag grammar as those.
 *
 * Local: only a person given by name (`name@domain`, a bare domain, an alias) opens a
 * [Context], to look them up.
 */
object FilterCommand {
    val USAGE: String =
        """
        |amy filter — assemble + print a NIP-01 filter JSON (no query sent)
        |
        |  filter [--kind K[,K]] [--author U[,U]]      same flags as fetch/subscribe. Local, but
        |         [--id ID[,ID]] [--tag e=ID,p=PK,…]    for one lookup when a person is given by
        |         [--since TS] [--until TS]             name (name@domain or a bare domain).
        |         [--limit N] [--search TEXT]
        |
        |${RawEventSupport.VALUES_HELP}
        """.trimMargin()

    suspend fun run(
        dataDir: () -> DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help") {
            return Output.help(USAGE)
        }
        val args = RawEventSupport.filterArgs(rest)
        val input = RawEventSupport.filterInput(args)
        // Checked so a pasted `fetch` line works here, but a filter names no relay.
        RawEventSupport.targetRelays(args)
        args.rejectUnknown()
        val filter =
            if (input.hasNames) {
                Context.openOrAnonymous(dataDir()).use { ctx -> RawEventSupport.buildFilter(ctx, input) }
            } else {
                input.toFilter { error("no name in $it") }
            }
        Output.emit(CliJson.parse(filter.toJson()))
        return 0
    }
}
