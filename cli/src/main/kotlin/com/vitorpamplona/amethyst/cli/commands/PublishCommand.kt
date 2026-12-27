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
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

/**
 * `amy publish [EVENT-JSON…] [--relay URL[,URL…]]` — broadcast pre-made,
 * already-signed events (nak's `publish`). The event JSON comes from the
 * positional arguments or from stdin when omitted or `-`.
 *
 * Each event is verified before broadcast — a bad id/signature is rejected
 * rather than published. Targets default to the account's outbox when
 * `--relay` is not given.
 */
object PublishCommand {
    val USAGE: String =
        """
        |amy publish — broadcast a pre-made signed event
        |
        |  publish [EVENT-JSON…] [--relay URL[,URL…]]  broadcast pre-made signed events (verified
        |                                                first; reads stdin when the arg is omitted/`-`;
        |                                                targets default to the account's outbox). Each
        |                                                gives a result, and is kept in amy's store.
        |  publish --file PATH|- [--relay URL…]        stream many events to every relay at once, with
        |       [--in-flight N] [--skip N] [--take N]  N per relay awaiting their OK (default 512).
        |       [--no-verify] [--progress SECS]        PATH is JSON lines (.gz read gzipped), a fifo or
        |       [--timeout SECS]                       `<(command)`, `-` is stdin; each is sent as it
        |                                                arrives, so `amy subscribe … | amy publish
        |                                                --file - …` is a live bridge. Prints counts by
        |                                                OK reason, ev/s and OK round-trip percentiles,
        |                                                for several relays the totals and each one's
        |                                                own. A relay silent for --timeout is cut off.
        |                                                Exits 1 when a line was dropped, a relay cut
        |                                                off or nothing landed. Not stored by amy.
        |       [--outbox]                             send each to the write relays of its author's
        |                                                NIP-65 list; --relay is then for authors
        |                                                without one
        """.trimMargin()

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            return Output.help(USAGE)
        }
        val args = Args(rest)
        if (args.flag("file") != null) return PublishFileCommand.run(dataDir, args)
        val inputs = InputReader.jsonValues(args, "event JSON")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            return forEachInput(inputs) { publish(ctx, it, relays) }
        }
    }

    private suspend fun publish(
        ctx: Context,
        json: String,
        relays: Set<NormalizedRelayUrl>,
    ): Int {
        val event =
            try {
                Event.fromJson(json)
            } catch (e: Exception) {
                return Output.error("bad_args", "could not parse event JSON: ${e.message}")
            }
        if (!event.verify()) {
            return Output.error("invalid_event", "event id/signature does not verify — refusing to publish")
        }

        val targets = relays.ifEmpty { ctx.outboxRelays() }
        if (targets.isEmpty()) {
            return Output.error("no_relays", "no outbox relays configured; pass --relay or run `amy relay add`")
        }
        val ack = ctx.publish(event, targets)
        RawEventSupport.publishGuard(ack, event.id)?.let { return it }
        Output.emit(
            mapOf(
                "event_id" to event.id,
                "kind" to event.kind,
            ) + RawEventSupport.ackFields(ack) + EventReferences.field(event, ack),
        )
        return 0
    }
}
