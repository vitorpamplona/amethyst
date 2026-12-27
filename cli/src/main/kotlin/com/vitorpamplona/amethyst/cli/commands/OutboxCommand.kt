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
import com.vitorpamplona.amethyst.cli.InputReader
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.forEachInput
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.amethyst.commons.relays.dialableReadRelays
import com.vitorpamplona.amethyst.commons.relays.dialableWriteRelays
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub

/**
 * `amy outbox USER…` — show a user's NIP-65 (kind:10002) read/write relays — the
 * outbox-model relay hints (nak's `outbox`).
 *
 * Reads the local store while its copy was checked lately, and asks relays otherwise
 * (or always with `--refresh`): [EventLocator.authorOutbox].
 */
object OutboxCommand {
    val USAGE: String =
        """
        |amy outbox — show a user's NIP-65 (kind:10002) outbox-model relays
        |
        |  outbox USER… [--refresh]      show each USER's NIP-65 read/write relays (outbox model)
        |        [--read] [--write]       USER: npub|nprofile|hex|name@domain|'~/petname', or - for
        |        [--timeout SECS]         stdin, one per line; several give one result each. The
        |                                  stored list is used for three days, --refresh asks now.
        |                                  --read or --write prints only that list.
        |                                  No answer from any relay is no_relay_served (exit 1).
        """.trimMargin()

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            return Output.help(USAGE)
        }
        val args = Args(rest)
        val refresh = args.bool("refresh")
        val onlyRead = args.bool("read")
        val onlyWrite = args.bool("write")
        val timeoutMs = args.timeoutMs(8)
        val users = InputReader.lines(args, "user")
        args.rejectUnknown()

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            return forEachInput(users) { typed ->
                val outcomes = RelayOutcomes()
                val user = ctx.requireUser(typed)
                EventLocator.authorOutbox(NoteSupport.access(ctx, outcomes::record), user.pubKey, timeoutMs, refresh, user.relays)
                val event = ctx.relaysOf(user.pubKey)
                val who = mapOf("pubkey" to user.pubKey, "npub" to NPub.create(user.pubKey), "found" to (event != null))
                val result =
                    if (event == null) {
                        who
                    } else {
                        val lists =
                            mapOf(
                                // read/write are the relays we may dial for this user; "all" is the list as published.
                                "read" to (event.dialableReadRelays()?.map { it.url } ?: emptyList()),
                                "write" to (event.dialableWriteRelays()?.map { it.url } ?: emptyList()),
                                "all" to event.relaysNorm().map { it.url },
                            )
                        val wanted = setOfNotNull("read".takeIf { onlyRead }, "write".takeIf { onlyWrite }).ifEmpty { lists.keys }
                        who + mapOf("created_at" to event.createdAt) + lists.filterKeys { it in wanted }
                    }
                emitWithRelayErrors(result, outcomes.asked, outcomes.errors, served = event != null)
            }
        }
    }
}
