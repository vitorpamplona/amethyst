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
import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.newSubId
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * `amy subscribe [<same filter flags as fetch>] [--relay URL[,URL…]]
 *                [--new] [--limit-events N] [--timeout SECS]`
 *
 * The live-streaming half of nak's `req`: open a subscription and print each
 * matching event as it arrives — one object per line (NDJSON under `--json`).
 * Unlike `fetch` it does not stop at EOSE; it streams until `--timeout` SECS
 * elapse, `--limit-events` N were printed, or the process is interrupted.
 *
 * Each event is signature-verified before printing; bad ones are dropped, and one
 * several relays hold is printed once. A relay that refuses or can't be reached is
 * named on stderr; when every relay did and nothing came, the exit is
 * `no_relay_served`.
 */
object SubscribeCommand {
    val USAGE: String =
        """
        |amy subscribe — live stream: print each event as it arrives
        |
        |  subscribe [--kind K[,K]] [--author U[,U]]   same filter flags as fetch. Does not stop
        |         [--id ID[,ID]] [--tag e=ID,p=PK,…]    at EOSE; streams until --timeout SECS
        |         [--since TS] [--until TS] [--limit N]  elapse or the process is interrupted.
        |         [--search TEXT] [--relay URL[,URL…]]
        |         [--filter JSON|-]                     --filter takes whole NIP-01 filters.
        |         [--new]                              only what arrives after the stored events
        |         [--limit-events N] [--timeout SECS]  stop after N printed events (--limit caps
        |                                               what each relay sends from its store)
        |
        |  Under --json the output is an NDJSON stream: one raw signed-event
        |  JSON object per line on stdout, in arrival order (not a single
        |  wrapping object), each event once. Bad-signature events are dropped.
        |  Refusing relays are named on stderr; exits 1 `no_relay_served` when
        |  every relay refused and nothing came.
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
        val timeoutMs = args.timeoutMsOrNull()
        val query = QueryFlags.parse(args)
        val onlyNew = args.bool("new")
        val stopAfter = args.flag("limit-events")?.let { it.toLongOrNull()?.takeIf { n -> n > 0 } ?: return Output.error("bad_args", "--limit-events expects a positive number, got '$it'") }
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        args.rejectRepeated()
        args.rejectExtraPositionals(0)
        if (onlyNew && query.limit != null) return Output.error("bad_args", "--limit caps the stored events, which --new skips; use --limit-events")

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            // --new: one stored event is the least every relay understands to ask for (`limit: 0`
            // means "no limit" to some); whatever comes before EOSE is then dropped.
            val filters = query.filters(ctx).map { if (onlyNew) it.copy(limit = 1) else it }
            val targets = QueryTargets.of(ctx, args)
            if (targets.all.isEmpty()) return Output.error("no_relays", "no relays available; pass --relay or run `amy relay add`")
            if (targets.relays.isEmpty()) return RelayError.noneServed(targets.refused)
            RelayError.warn(targets.refused)

            val errors = ConcurrentHashMap(targets.refused)
            val ended = ConcurrentHashMap.newKeySet<NormalizedRelayUrl>()
            val events = Channel<Event>(Channel.UNLIMITED)

            fun failed(
                relay: NormalizedRelayUrl,
                error: RelayError,
            ) {
                // The client asks again on its own (a reconnect, an AUTH that lands): one warning per reason.
                val last = errors.put(relay, error)
                val answerable = error.reason == RelayError.AUTH_REQUIRED && !ctx.anonymous
                if (!answerable && last?.message != error.message) RelayError.warn(mapOf(relay to error))
            }

            val listener =
                object : SubscriptionListener {
                    override suspend fun onEvent(
                        event: Event,
                        isLive: Boolean,
                        relay: NormalizedRelayUrl,
                        forFilters: List<Filter>?,
                    ) {
                        errors.remove(relay)
                        if (isLive || !onlyNew) events.trySend(event)
                    }

                    override fun onEose(
                        relay: NormalizedRelayUrl,
                        forFilters: List<Filter>?,
                    ) {
                        errors.remove(relay)
                    }

                    override fun onClosed(
                        message: String,
                        relay: NormalizedRelayUrl,
                        forFilters: List<Filter>?,
                    ) {
                        val auth = message.startsWith("auth-required")
                        failed(relay, RelayError(if (auth) RelayError.AUTH_REQUIRED else RelayError.CLOSED, message))
                        if (!auth || ctx.anonymous) ended.add(relay)
                        // Nobody is left to send anything: waiting on would only look alive.
                        if (ended.containsAll(targets.relays)) events.close()
                    }

                    override fun onCannotConnect(
                        relay: NormalizedRelayUrl,
                        message: String,
                        forFilters: List<Filter>?,
                    ) = failed(relay, RelayError(RelayError.UNREACHABLE, message))
                }

            val printed = HashSet<HexKey>()

            suspend fun stream() {
                for (event in events) {
                    if (event.id in printed || !event.verify()) continue
                    printed.add(event.id)
                    Output.emit(CliJson.parse(event.toJson()))
                    if (stopAfter != null && printed.size >= stopAfter) return
                }
            }

            val subId = newSubId()
            ctx.client.subscribe(subId, targets.relays.associateWith { filters }, listener)
            try {
                if (timeoutMs != null) withTimeoutOrNull(timeoutMs) { stream() } else stream()
            } finally {
                ctx.client.unsubscribe(subId)
            }
            if (printed.isEmpty() && errors.keys.containsAll(targets.all)) return RelayError.noneServed(errors)
            return 0
        }
    }
}
