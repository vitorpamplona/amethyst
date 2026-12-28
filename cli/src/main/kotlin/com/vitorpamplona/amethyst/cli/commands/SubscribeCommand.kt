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

import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.PreAuth
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.CaughtUpResume
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.ResumePolicy
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.resume
import com.vitorpamplona.quartz.nip01Core.relay.client.single.newSubId
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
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
 * Each event is signature-verified before printing, and printed once however many relays send it.
 */
object SubscribeCommand {
    val USAGE: String =
        """
        |amy subscribe — live stream: print each event as it arrives
        |
        |  subscribe [--kind K[,K]] [--author U[,U]]   same filter flags as fetch. Does not stop
        |         [--id ID[,ID]] [--tag e=ID,p=PK,…]    at EOSE; streams until --timeout SECS
        |         [--since TS] [--until TS] [--limit N]  elapse, the process is interrupted,
        |         [--search TEXT] [--relay URL[,URL…]]  or until nobody reads its output.
        |         [--timeout SECS] [--no-verify] [RELAY…]
        |         [--filter JSON|-]                     NIP-01 filters as JSON, as in fetch; several
        |                                                go into one subscription. Without a filter
        |                                                flag they are read from stdin until it ends.
        |         [--new]                              only what arrives after the stored events
        |         [--limit-events N]                   stop after N printed events (--limit caps
        |                                               what each relay sends from its store)
        |         [--references [--nevent-always]]      a nevent or naddr per event instead of the
        |                                                event, with the relay it came from as hint
        |
        |  Under --json the output is an NDJSON stream: one raw signed-event
        |  JSON object per line on stdout, in arrival order (not a single
        |  wrapping object). --jsonl prints each event exactly as its relay
        |  sent it. Events with a wrong id or signature are dropped, unless
        |  --no-verify prints them with a warning on stderr; an event several
        |  relays send is printed once. When a relay drops and comes back, what it
        |  received meanwhile is asked for and printed too, with --new as well.
        |
        |  A relay that refuses or can't be reached is a warning on stderr. When every relay
        |  refused, or none answered by --timeout (without one: none could be reached for 60
        |  seconds), the exit code is 1 with `no_relay_served`.
        |
        |${RawEventSupport.VALUES_HELP}
        """.trimMargin()

    private const val PRE_AUTH_TIMEOUT_MS = 15_000L

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help") {
            return Output.help(USAGE)
        }
        val args = RawEventSupport.filterArgs(rest)
        val timeoutMs = args.timeoutMsOrNull()
        val unverified = args.bool("no-verify")
        val references = args.bool("references")
        val neventAlways = args.bool("nevent-always")
        val onlyNew = args.bool("new")
        val stopAfter = args.longFlagOrNull("limit-events", min = 1)
        val filters = FilterInputs.of(args, RawEventSupport.filterInput(args))
        val named = RawEventSupport.targetRelays(args)
        val preAuth = PreAuth.requested(args)
        args.rejectUnknown()
        if (neventAlways && !references) throw BadArgs("--nevent-always goes with --references")
        if (references && Output.mode == Output.Mode.JSONL) throw BadArgs("--jsonl prints the events, --references a code for each: use one")

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val targets = QueryTargets.of(ctx, named)
            if (targets.all.isEmpty()) return Output.error("no_relays", "no relays available; pass --relay or run `amy relay add`")
            if (targets.relays.isEmpty()) return RelayError.noneServed(targets.refused)
            RelayError.warn(targets.refused)

            return filters.all(ctx::requireUserHex) { all ->
                if (onlyNew && all.any { it.limit != null }) throw BadArgs("a filter's limit caps the stored events, which --new skips: use --limit-events")
                // One event per line is all of stdout here, so what came of each login is on stderr alone.
                val _ = PreAuth.run(ctx, preAuth, targets.relays, PRE_AUTH_TIMEOUT_MS)
                val resume = StreamResume()
                val asked = if (onlyNew) all.map(resume::onlyNewest) else all
                stream(ctx, asked, targets, timeoutMs) { scope ->
                    LiveStream(ctx.client, targets.relays, asked, scope, unverified, onlyNew, stopAfter, resume) { relay, event ->
                        if (references) reference(relay, event, neventAlways) else Output.streamed(event)
                    }
                }
            }
        }
    }

    /** A code per line, as `fetch --references`; an object with it under `--json`. */
    private fun reference(
        relay: NormalizedRelayUrl,
        event: Event,
        neventAlways: Boolean,
    ) {
        val code = EventReferences.code(event, listOf(relay), neventAlways)
        if (Output.mode == Output.Mode.TEXT) Output.bare(code) else Output.emit(mapOf("reference" to code, "id" to event.id, "relay" to relay.url))
    }

    /** Prints what matches any of [filters], all in one subscription, until [timeoutMs], the stream is over or nobody reads any more. */
    private suspend fun stream(
        ctx: Context,
        filters: List<Filter>,
        targets: QueryTargets,
        timeoutMs: Long?,
        listener: (CoroutineScope) -> LiveStream,
    ): Int =
        coroutineScope {
            val subId = newSubId()
            val stream = listener(this)
            ctx.client.subscribe(subId, targets.relays.associateWith { filters }, stream)
            try {
                Output.whileOpen { follow(stream, timeoutMs) }
            } finally {
                ctx.client.unsubscribe(subId)
                coroutineContext.cancelChildren()
            }
            // A stream that some relay served has done its job, however it ended.
            if (stream.anyServed || Output.isClosed) 0 else emitWithRelayErrors(mapOf("count" to 0), targets.all, targets.refused + stream.failures())
        }

    /**
     * Streams until [timeoutMs] is over or the stream itself is. Relays that can't be reached are retried
     * by the client, so without a timeout they get [CONNECT_GRACE_MS] to come up before a run
     * with nobody else to listen to gives up.
     */
    private suspend fun follow(
        stream: LiveStream,
        timeoutMs: Long?,
    ) {
        if (timeoutMs != null) {
            withTimeoutOrNull(timeoutMs) { stream.over.await() }
        } else {
            withTimeoutOrNull(CONNECT_GRACE_MS) { stream.over.await() }
            if (!stream.allFailed) stream.over.await()
        }
    }

    private const val CONNECT_GRACE_MS = 60_000L
}

/**
 * What a stream asks a relay for when the client sends its REQ again (a reconnect, the replay after
 * an AUTH). The first REQ goes as given; once the relay finished answering it, a later one asks for
 * everything since the newest event the relay sent, without `limit`, so nothing it received during
 * the outage is missed. A relay that had nothing is asked from the moment the stream began.
 */
internal class StreamResume(
    private val startedAt: Long = TimeUtils.now(),
) : ResumePolicy {
    private val newest = CaughtUpResume()
    private val caughtUp = ConcurrentHashMap.newKeySet<NormalizedRelayUrl>()

    /** What each relay had stored when the stream began, which it may send again after a reconnect. */
    private val storedBefore = ConcurrentHashMap<NormalizedRelayUrl, MutableSet<HexKey>>()

    /** False for what [relay] already had when the stream began: all it sends before the first EOSE. */
    fun isNew(
        relay: NormalizedRelayUrl,
        event: Event,
        isLive: Boolean,
    ): Boolean {
        if (isLive) return true
        val known = storedBefore.getOrPut(relay) { ConcurrentHashMap.newKeySet() }
        if (relay in caughtUp) return event.id !in known
        known.add(event.id)
        return false
    }

    /**
     * [filter] for a stream that skips the stored events. One is the least every relay understands
     * to ask for (`limit: 0` means "no limit" to some). Gift wraps are backdated by up to two days,
     * so a reconnect looks that far back ([resume]): the ones already there have to be known.
     */
    fun onlyNewest(filter: Filter): Filter =
        if (filter.kinds?.contains(GiftWrapEvent.KIND) == true) {
            filter.copy(since = maxOf(filter.since ?: 0, startedAt - TimeUtils.twoDays()))
        } else {
            filter.copy(limit = 1)
        }

    fun filtersFor(
        relay: NormalizedRelayUrl,
        filters: List<Filter>,
    ): List<Filter>? {
        if (relay !in caughtUp) return null
        val unlimited = filters.withoutLimit()
        return resume(relay, unlimited) ?: unlimited
    }

    override fun onEvent(
        relay: NormalizedRelayUrl,
        event: Event,
        isLive: Boolean,
    ) = newest.onEvent(relay, event, isLive)

    override fun onEose(
        relay: NormalizedRelayUrl,
        filters: List<Filter>?,
    ) {
        newest.onEose(relay, filters?.withoutLimit())
        caughtUp.add(relay)
    }

    override fun resumeFrom(
        relay: NormalizedRelayUrl,
        filters: List<Filter>,
    ): Long = newest.resumeFrom(relay, filters) ?: startedAt

    private fun List<Filter>.withoutLimit() = map { it.copy(limit = null) }
}
