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
import com.vitorpamplona.amethyst.commons.relayManagement.nip43.RelayMembershipActions
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer

/**
 * `amy relay-member join RELAY CLAIM` / `leave RELAY` — NIP-43 membership requests, sent by
 * commons' [RelayMembershipActions] as the app's relay members screen sends them: to that one
 * relay, nowhere else.
 */
object RelayMembershipCommands {
    val USAGE: String =
        """
        |amy relay-member — NIP-43 relay membership
        |
        |  relay-member join RELAY CLAIM    ask RELAY to admit you with the invite code CLAIM
        |  relay-member leave RELAY         ask RELAY to drop you
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "relay-member",
            tail,
            "relay-member <join|leave>",
            mapOf(
                "join" to { rest -> request(dataDir, rest, join = true) },
                "leave" to { rest -> request(dataDir, rest, join = false) },
            ),
            help = USAGE,
        )

    private suspend fun request(
        dataDir: DataDir,
        rest: Array<String>,
        join: Boolean,
    ): Int {
        val args = Args(rest)
        val relay = RelayUrlNormalizer.normalizeOrNull(args.positional(0, "relay")) ?: return Output.error("bad_args", "RELAY is a relay URL")
        val claim = if (join) args.positional(1, "claim").trim() else ""
        if (join && claim.isEmpty()) return Output.error("bad_args", "an empty invite code")
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val template = if (join) RelayMembershipActions.join(claim) else RelayMembershipActions.leave()
            val event = ctx.signer.sign(template)
            RawEventSupport.publishAndEmit(ctx, event, RelayMembershipActions.targets(relay), mapOf("kind" to event.kind, "relay" to relay.url, "request" to if (join) "join" else "leave"))
        }
    }
}
