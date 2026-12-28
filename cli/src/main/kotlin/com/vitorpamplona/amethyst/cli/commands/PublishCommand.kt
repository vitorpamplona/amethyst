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
import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.InputReader
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.forEachInput
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventRef
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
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
        |       [wss://RELAY…]                         relays can also be plain arguments
        |       [--outbox]                             also to the author's write relays and the read
        |                                                relays of everyone it tags (p, P), unless it is
        |                                                a list of people (kind 3, a mute list); instead of
        |                                                the account's outbox when no --relay is given
        |       [--dry-run | --confirm]                show the relays and send nothing | ask at
        |                                                the terminal first
        |       [--timeout SECS] [--pre-auth]          wait this long for OKs (15) | log in to
        |                                                the relays (NIP-42) before sending
        |  publish EVENT… [same flags]                 send events again, by their code (note, nevent,
        |                                                naddr, 64-hex): to --relay, or everywhere the
        |                                                app's Broadcast would
        |  publish --file PATH|- [--relay URL…]        stream many events to every relay at once, with
        |       [--in-flight N] [--skip N] [--take N]  N per relay awaiting their OK (default 512).
        |       [--no-verify] [--progress SECS]        PATH is JSON lines (.gz read gzipped), a fifo or
        |       [--timeout SECS]                       `<(command)`, `-` is stdin; each is sent as it
        |                                                arrives, so `amy subscribe … | amy publish
        |                                                --file - …` is a live bridge. Prints counts by
        |                                                OK reason, ev/s and OK round-trip percentiles,
        |                                                for several relays the totals and each one's
        |                                                own. A relay silent for --timeout is cut off;
        |                                                from a pipe it is tried again with what it
        |                                                never answered.
        |                                                Exits 1 when a line was dropped, a relay cut
        |                                                off, an event unanswered or nothing landed. Not stored by amy.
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
        val args = Args(rest, booleanFlags = setOf("confirm"))
        if (args.flag("file") != null) return PublishFileCommand.run(dataDir, args)
        val (words, events) = args.positional.partition { RawEventSupport.relayArgument(it, schemeRequired = true) != null }
        val relays = RawEventSupport.targetRelays(args, words, schemeRequired = true)
        val sending = RawPublish(args)
        val refs = events.mapNotNull(::refOrNull)
        if (refs.isNotEmpty()) {
            if (refs.size < events.size) throw BadArgs("give event codes or event JSON, not both")
            val locateMs = args.timeoutMs(8)
            args.rejectUnknown()
            return broadcast(dataDir, refs, relays, sending, locateMs)
        }
        val inputs = InputReader.jsonValues(events, "event JSON")
        args.rejectUnknown()

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            return sending.forEach(inputs, RawPublish::kindIn) { publish(ctx, it, relays, sending) }
        }
    }

    /** Sends [json] and returns how to report it: several are sent at once, and reported in order. */
    private suspend fun publish(
        ctx: Context,
        json: String,
        relays: Set<NormalizedRelayUrl>,
        sending: RawPublish,
    ): suspend () -> Int {
        val event =
            try {
                Event.fromJson(json)
            } catch (e: Exception) {
                return { Output.error("bad_args", "could not parse event JSON: ${e.message}") }
            }
        if (!event.verify()) {
            return { Output.error("invalid_event", "event id/signature does not verify — refusing to publish") }
        }

        val targets = sending.targets(ctx, event, relays)
        val fields = mapOf("event_id" to event.id, "kind" to event.kind)
        if (sending.dryRun) {
            val preview = sending.preview(ctx, event, targets)
            return { report(fields + preview) }
        }
        val sent = sending.send(ctx, event, targets)
        return { sent.failure() ?: report(fields + sent.fields) }
    }

    private fun report(result: Map<String, Any?>): Int {
        Output.emit(result)
        return 0
    }

    /** An event named by its code; null when the argument is an event's JSON (or `-`). */
    private fun refOrNull(arg: String): EventRef? = if (RawEventSupport.isJsonOrStdin(arg)) null else EventRef.parse(arg)

    /**
     * Sends events somebody already published again, as the app's Broadcast does: found in the
     * store or on relays, then to `--relay` or everywhere the app would route it.
     */
    private suspend fun broadcast(
        dataDir: DataDir,
        refs: List<EventRef>,
        named: Set<NormalizedRelayUrl>,
        sending: RawPublish,
        locateMs: Long,
    ): Int {
        Context.openOrAnonymous(dataDir).use { ctx ->
            if (ctx.anonymous && named.isEmpty() && !sending.toOutbox) throw BadArgs("with no account there is no relay to pick: pass --relay URL")
            ctx.prepare()
            val byCode = refs.associateBy { it.input }
            return forEachInput(InputReader.lines(byCode.keys.toList(), "event")) { code ->
                broadcastOne(ctx, byCode[code] ?: EventRef.parse(code), named, sending, locateMs)
            }
        }
    }

    private suspend fun broadcastOne(
        ctx: Context,
        ref: EventRef,
        named: Set<NormalizedRelayUrl>,
        sending: RawPublish,
        locateMs: Long,
    ): Int {
        val found = PrivateNotes.locatePublic(ctx, ref, refresh = false, locateMs) ?: return Output.error("not_found", "event not found: ${ref.input}")
        val event = found.event
        val targets =
            if (named.isNotEmpty() || sending.toOutbox) {
                sending.targets(ctx, event, named)
            } else {
                val notes = OneShotNoteCache(NoteSupport.access(ctx), locateMs)
                val note = notes.add(event, found.seenOn) ?: return Output.error("not_found", "event was deleted: ${ref.input}")
                NoteSupport.requireGroupHost(notes, event, emptySet())?.let { return it }
                notes.addUsers(NoteSupport.addressedPeople(event) + event.pubKey, fetchMissing = true, alsoAsk = found.seenOn)
                NoteSupport.route(ctx, notes) { it.computeRelayListToBroadcast(note) }
            }
        val fields = mapOf("event_id" to event.id, "kind" to event.kind, "source" to found.source)
        if (sending.dryRun) return report(fields + sending.preview(ctx, event, targets))
        val sent = sending.send(ctx, event, targets)
        return sent.failure() ?: report(fields + sent.fields)
    }
}
