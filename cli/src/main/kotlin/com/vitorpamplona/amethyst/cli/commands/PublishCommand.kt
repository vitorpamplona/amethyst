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
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.verify

/**
 * `amy publish [EVENT-JSON] [--relay URL[,URL…]]` — broadcast a pre-made,
 * already-signed event (nak's `publish`). The event JSON comes from the
 * positional argument or from stdin when omitted or `-`.
 *
 * The event is verified before broadcast — a bad id/signature is rejected
 * rather than published. Targets default to the account's outbox when
 * `--relay` is not given.
 */
object PublishCommand {
    val USAGE: String =
        """
        |amy publish — broadcast a pre-made signed event
        |
        |  publish [EVENT-JSON] [--relay URL[,URL…]]   broadcast a pre-made signed event (verified
        |                                                first; reads stdin when the arg is omitted/`-`;
        |                                                targets default to the account's outbox);
        |                                                amy's own {"event": …} results work too
        |       [--outbox]                            also to the author's write relays and the read
        |                                                relays of everyone it tags (p, P); instead of
        |                                                the account's outbox when no --relay is given
        |       [--dry-run | --confirm]                show the relays and send nothing | ask at
        |                                                the terminal first
        |       [--timeout SECS] [--pre-auth]          wait this long for OKs (15) | log in to
        |                                                the relays (NIP-42) before sending
        |  publish --file PATH --relay URL             stream a file of events, one JSON per line (.gz
        |       [--in-flight N] [--skip N] [--take N]  read gzipped; `-` is stdin) with N awaiting their
        |       [--no-verify] [--progress SECS]        OK at once (default 512); prints counts by OK
        |       [--timeout SECS]                       reason, ev/s and OK round-trip percentiles
        """.trimMargin()

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            return Output.help(USAGE)
        }
        val args = Args(rest, booleanFlags = setOf("confirm"))
        if (args.flag("file") != null) return PublishFileCommand.run(dataDir, args)
        args.positionalOrNull(0)
        val sending = RawPublish(args)
        val relays = RawEventSupport.relayFlag(args)
        RawEventSupport.rejectUnknown(args)
        val json = RawEventSupport.eventJsonOf(RawEventSupport.readArgOrStdin(args, "event JSON"))
        if (json.isEmpty()) return Output.error("bad_args", "no event JSON on the argument or stdin")

        val event =
            try {
                Event.fromJson(json)
            } catch (e: Exception) {
                return Output.error("bad_args", "could not parse event JSON: ${e.message}")
            }
        if (!event.verify()) {
            return Output.error("invalid_event", "event id/signature does not verify — refusing to publish")
        }

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val targets = sending.targets(ctx, event, relays)
            val fields = mapOf("event_id" to event.id, "kind" to event.kind)
            if (sending.dryRun) {
                Output.emit(fields + sending.preview(ctx, targets))
                return 0
            }
            val sent = sending.send(ctx, event, targets)
            sent.exit?.let { return it }
            Output.emit(fields + sent.fields)
            return 0
        }
    }
}
