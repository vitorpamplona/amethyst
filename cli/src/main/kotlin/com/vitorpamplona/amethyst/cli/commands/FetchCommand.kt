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
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.PreAuth
import com.vitorpamplona.amethyst.cli.UnverifiedEvents
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.UserInput
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.FetchAllResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PageRetryBackoff
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PagedFetchResult
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import java.io.File
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/**
 * `amy fetch [--kind …] [--author …] [--id …] [--tag …] [--since/--until TS]
 *            [--limit N] [--search TEXT] [--relay URL[,URL…]] [--timeout SECS]
 *            [--paginate] [--limit-per-relay N] [--filter JSON|-] [--out FILE|-]`
 *
 *   amy fetch <nevent1…|naddr1…|nprofile1…|npub1…|note1…|name@domain>
 *
 * One-shot query: open a subscription, collect everything until every relay
 * sends EOSE (or nothing has arrived for the timeout — an idle window, so a
 * relay still streaming is never cropped), then print and exit. This is the bounded
 * half of nak's `req`; the live-streaming half is `amy subscribe`.
 *
 * Two modes:
 *  - **filter mode** (flags) — assemble a filter and query `--relay`/outbox.
 *  - **code mode** (a nip19/nip05 positional) — Amethyst's outbox-model
 *    resolution: query the relay hints embedded in the code PLUS the author's
 *    NIP-65 write relays, exactly how the app downloads an event/profile from
 *    a shared link. This is nak's `fetch` (nip19-hint resolution).
 *
 * Results are deduplicated by id, sorted newest-first, capped at `--limit` (default
 * 100 — the SAME on both paths), and emitted as full event JSON under an `events`
 * array. `--limit 0` removes the cap entirely.
 *
 * By default (filter mode) a single `REQ` is drained to EOSE — so a relay that caps
 * its response (strfry's per-`REQ` `limit`, ~500) truncates the result. `--paginate`
 * (alias `--all`) instead walks each relay page-by-page on `until` cursors via the
 * multi-relay [Context.drainAllPages] path, fully draining sets larger than one
 * `REQ`. Both honor the same limit: `--limit N` returns the newest N, absent is 100,
 * and `--limit 0` is unbounded — combined with `--paginate` that drains the entire
 * filter, so mind broad filters. Code mode is always single-shot. Under `--paginate`,
 * `--limit` caps the walk: each page asks for what is still missing, and a relay that
 * refuses that limit (purplepag.es: `limit too high … (max 500)`) is re-asked at its max.
 *
 * Filters may also come as JSON ([FilterInputs]); each is a query of its own, with its own result.
 *
 * `--only-missing` and `--ids-only` compare sets over NIP-77 instead ([FetchDifference]), and
 * `--references` prints a code for each event ([EventReferences]).
 *
 * Under `--jsonl` and `--out` every event is written as it arrives, whatever the limit ([EventSink]).
 *
 * `--paginate --limit 0` streams: each event is written as it arrives instead of being
 * held for sorting, so the walk runs in O(ids) memory however large it gets — in
 * ARRIVAL order (several relays page at once and interleave), not newest-first. Same
 * keys, same single JSON object under `--json`; `count` and `relay_errors` follow the
 * `events` array, and also close a stream that a failure cut short.
 *
 * A paged walk that delivered events and then gave up (refused, unreachable, silent past its
 * re-asks) still writes what arrived and then fails `incomplete` (exit 1); a relay that never
 * finished a plain `REQ` is reported in `relay_errors` as `timeout`.
 */
object FetchCommand {
    /** Output/paging cap for a fetch (either path) when `--limit` is omitted. */
    internal const val DEFAULT_LIMIT = 100

    val USAGE: String =
        """
        |amy fetch — one-shot query: collect until EOSE, print, exit
        |
        |  fetch [--kind K[,K]] [--author U[,U]]       default --limit 100 (0 = unbounded),
        |        [--id ID[,ID]] [--tag e=ID,p=PK,…]     --timeout 8s.
        |        [--since TS] [--until TS] [--limit N]
        |        [--search TEXT] [--relay URL[,URL…]]
        |        [--pre-auth]                           --pre-auth logs in to the relays (NIP-42)
        |                                                before asking, for the ones that show
        |                                                strangers less without saying so.
        |        [--timeout SECS] [--paginate|--all]    --paginate walks each relay page-by-page
        |                                                past its per-REQ cap (alias --all);
        |                                                --limit caps the walk; a relay refusing
        |                                                a big page is re-asked at its max; a
        |                                                dropped connection is resumed where the
        |                                                walk got to (reported as `resumes`); a
        |                                                walk that still stops partway prints
        |                                                what arrived and exits 1 `incomplete`.
        |                                                --paginate --limit 0 streams events in
        |                                                arrival order (not newest-first) and stores
        |                                                none;
        |                                                A --search with words gets one page per
        |                                                relay (hits are ranked; listed in
        |                                                unpaged_relays, `amy sync` gets them all);
        |                                                key:value tokens alone (include:spam) page,
        |                                                except trust-ranked observer:<pubkey>.
        |                                               A plain fetch whose relay stops after some
        |                                                events exits 1 `incomplete` too.
        |        [--limit-per-relay N]                 the newest N of each relay, instead of
        |                                                --limit's N in all.
        |        [--filter JSON|-]                      a NIP-01 filter, or several (one after the
        |                                                other), each merged with the flags: lists
        |                                                are joined, single values replaced. `-` is
        |                                                stdin, which is also read by itself when no
        |                                                filter flag is given (--limit is not one).
        |        [--out FILE|-]                         write the events there as they arrive, one
        |                                                JSON per line (gzipped for .gz), and print
        |                                                only the summary; `-` is stdout, with the
        |                                                summary on stderr, the same as --jsonl.
        |                                                Both come in arrival order, so with --limit
        |                                                N they are the first N, not the newest.
        |        [--only-missing FILE[.gz]]             print only the events that FILE, one event
        |                                                JSON per line, lacks: `fetch --kind 1
        |                                                --only-missing a.jsonl RELAY >> a.jsonl`.
        |                                                Compares over NIP-77, so events you have are
        |                                                not downloaded; no --limit unless you give it.
        |        [--ids-only]                           the ids alone, one per line, each once over
        |                                                all relays (NIP-77; --only-missing combines)
        |        [--references [--nevent-always]]       a shareable nevent or naddr per event, with
        |                                                the relays that sent it as hints. --json has
        |                                                them for each event in `event_relays`.
        |        [--seen-on]                            add `event_relays` to the text form too: which
        |                                                relays sent each event.
        |        [--no-verify]                          print events with a wrong id or signature
        |                                                too, list them in invalid_ids, and store
        |                                                nothing.
        |  fetch CODE… [filter flags] [--relay URL] [--refresh]
        |                                               each CODE on the relays it names, its author's
        |        write relays and --relay. CODE is an nevent, naddr, note, nprofile, npub, event id,
        |        name@domain or bare domain, or - to read them from stdin, one per line. A person's
        |        code gives their profile, or with --kind what they wrote; the other filter flags
        |        narrow it. Several codes print one result each, and exit 1 if any failed.
        |        --refresh asks again where the author writes instead of using the list from the
        |        last three days.
        |
        |${RawEventSupport.VALUES_HELP}
        |
        |  Relays can also be plain arguments: `fetch --kind 1 wss://relay.example`. Short flags:
        |  -k kind, -a author, -i id, -t NAME=VALUE, -e/-p/-d/-h VALUE for those tags, -s since,
        |  -u until, -l limit. TS is unix seconds, a date (2024-03-01, yesterday: the whole day)
        |  or a span (2h, "3 days ago"). A --tag value may hold commas; `--tag e=ID,p=PK` is two.
        |  With --jsonl, stdout is the bare events, one per line, and the rest goes to stderr.
        """.trimMargin()

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help") {
            return Output.help(USAGE)
        }
        val args = RawEventSupport.filterArgs(rest)
        // `--limit`: omitted → the filter's own, else DEFAULT_LIMIT, on BOTH the plain and --paginate
        // paths; `0` → unbounded (drain everything — only useful with --paginate).
        val explicitLimit = args.intFlagOrNull("limit", min = 0)
        val perRelay = args.intFlagOrNull("limit-per-relay", min = 1)
        val unverified = args.bool("no-verify")
        val timeoutMs = args.timeoutMs(8)
        val paginate = args.bool("paginate") || args.bool("all")
        val out = args.flag("out")
        val show =
            Show(
                references = args.bool("references"),
                neventAlways = args.bool("nevent-always"),
                idsOnly = args.bool("ids-only"),
                missingFrom = args.flag("only-missing")?.let(FetchDifference::knownFile),
                seenOn = args.bool("seen-on"),
            )
        val refresh = args.bool("refresh")
        val input = RawEventSupport.filterInput(args)
        val words = sortWords(args)
        val filters = FilterInputs.of(args, input, stdin = words.codes.isEmpty())
        val preAuth = PreAuth.requested(args)
        args.rejectUnknown()
        if (out != null && Output.mode == Output.Mode.JSONL) return Output.error("bad_args", "--jsonl and --out both say where the events go: use one")
        show.check(eventsGoTo = if (out != null) "--out" else "--jsonl".takeIf { Output.mode == Output.Mode.JSONL }, paginate, out)

        if (words.codes.isNotEmpty()) {
            CODE_EXCLUDES.firstOrNull(args::given)?.let { throw BadArgs("--$it can't be combined with a code") }
            return FetchCodes(input, words.relays, explicitLimit, timeoutMs, refresh, preAuth).run(dataDir, words.codes)
        }
        if (refresh) throw BadArgs("--refresh is about the author of a code: without one, fetch asks the relays you name or your own")
        if (unverified && (show.idsOnly || show.missingFrom != null)) throw BadArgs("--no-verify has no use here: --ids-only checks no event, and --only-missing keeps only what checks out")

        // The events own stdout, one per line, and the summary goes to stderr: what --jsonl does.
        if ((out != null && EventSink.isStdout(out)) || (show.streamsEvents && out == null && Output.mode == Output.Mode.TEXT && Output.field == null)) Output.mode = Output.Mode.JSONL

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val targets = QueryTargets.of(ctx, words.relays)
            val relays = targets.relays
            if (targets.all.isEmpty()) return Output.error("no_relays", "no relays available; pass --relay or run `amy relay add`")
            if (relays.isEmpty()) return RelayError.noneServed(targets.refused)
            val sink =
                when {
                    Output.mode == Output.Mode.JSONL -> EventSink.stdout()
                    out != null -> EventSink.file(out)
                    else -> null
                }

            val login = PreAuth.run(ctx, preAuth, relays, timeoutMs)
            val head = mapOf("queried_relays" to relays.map { it.url }) + login

            suspend fun each(filter: Filter): Int {
                // null: no cap. Asking for so many per relay is a cap of its own.
                val limit =
                    when {
                        explicitLimit != null -> explicitLimit.takeIf { it > 0 }
                        perRelay != null -> null
                        else -> filter.limit ?: DEFAULT_LIMIT
                    }
                // Carried on the filter so both paths agree: --paginate pages each relay up to it (or
                // drains the filter when unbounded) and a plain fetch asks the relay for that many.
                val asked = filter.copy(limit = listOfNotNull(limit, perRelay).minOrNull())
                val walk = Walk(ctx, asked, targets, head, timeoutMs, paginate, if (unverified) UnverifiedEvents() else null)
                return when {
                    show.idsOnly -> ids(FetchDifference(ctx, targets.all, show.missingFrom, timeoutMs), filter, targets.all, head, explicitLimit ?: filter.limit)

                    // Everything that is missing, unless told to stop: a cut-off difference is no difference.
                    show.missingFrom != null -> missing(FetchDifference(ctx, targets.all, show.missingFrom, timeoutMs), filter, targets.all, head, sink, (explicitLimit ?: filter.limit).takeIf { it != 0 }, perRelay)

                    sink != null -> stream(walk, sink, sink.round(limit, perRelay))

                    // Unbounded walk: there is no "newest N" to keep, so nothing needs sorting —
                    // write each event out as it arrives instead of holding the whole history.
                    paginate && asked.limit == null && !show.references && Output.field == null -> streamAllPages(walk)

                    else -> collect(walk, limit, perRelay, show)
                }
            }

            val code = filters.forEach(ctx::requireUserHex) { each(it) }
            return try {
                sink?.close()
                code
            } catch (e: IOException) {
                writeFailed(sink!!, e, count = null)
            }
        }
    }

    /** One filter's query of its relays, and what each of them answered. */
    private class Walk(
        val ctx: Context,
        private val filter: Filter,
        targets: QueryTargets,
        /** What every result starts with: the relays asked, and what came of logging in to them. */
        private val asked: Map<String, Any?>,
        val timeoutMs: Long,
        val paginate: Boolean,
        /** Set under `--no-verify`. */
        val unverified: UnverifiedEvents?,
    ) {
        /** Every relay the answer accounts for. */
        val relays = targets.all
        val byRelay = targets.relays.associateWith { listOf(filter) }

        /** The whole matching history, which is more than the local store should be given. */
        val unbounded = paginate && filter.limit == null

        val relayErrors = targets.refused.toMutableMap()
        val unpaged = mutableSetOf<NormalizedRelayUrl>()
        val incomplete = mutableMapOf<NormalizedRelayUrl, Int>()
        val resumes = Resumes()
        val onEnd = walkEnded(relayErrors, unpaged, incomplete)

        suspend fun into(round: EventSink.Round) {
            if (!paginate) {
                ended(ctx.drainResult(byRelay, timeoutMs, unverified = unverified, onEvent = round::offer))
                return
            }
            val _ =
                ctx.streamAllPages(
                    byRelay,
                    timeoutMs,
                    onRelayResult = onEnd,
                    // An unbounded walk isn't cached: it is the one export too large for the local store.
                    cache = !unbounded,
                    resumeBackoff = PageRetryBackoff.RESUME,
                    onRelayResume = resumes::heard,
                    unverified = unverified,
                    onEvent = round::offer,
                )
        }

        /** Notes the relays a single-`REQ` fetch did not get an answer from, or only part of one. */
        fun ended(result: FetchAllResult) {
            relayErrors += relayErrorsOf(result)
            incomplete += incompleteOf(result, filter)
        }

        fun head(count: Int) = asked + mapOf("count" to count)

        /** What the walk has to say beyond its events. Reading it warns about each relay read one page deep. */
        fun tail(): Map<String, Any?> = unpagedField(unpaged) + resumes.field() + unverified?.field().orEmpty()
    }

    /** Collects a bounded answer, newest first: `--limit` in all, `--limit-per-relay` from each relay. */
    private suspend fun collect(
        walk: Walk,
        limit: Int?,
        perRelay: Int?,
        show: Show,
    ): Int {
        val received =
            if (walk.paginate) {
                walk.ctx.drainAllPages(
                    walk.byRelay,
                    walk.timeoutMs,
                    onRelayResult = walk.onEnd,
                    resumeBackoff = PageRetryBackoff.RESUME,
                    onRelayResume = walk.resumes::heard,
                    unverified = walk.unverified,
                )
            } else {
                val result = walk.ctx.drainResult(walk.byRelay, walk.timeoutMs, unverified = walk.unverified)
                walk.ended(result)
                result.events
            }
        val kept =
            if (perRelay == null) {
                received
            } else {
                received.groupBy { it.first }.values.flatMap { of -> of.distinctBy { it.second.id }.sortedByDescending { it.second.createdAt }.take(perRelay) }
            }
        val ordered = kept.map { it.second }.distinctBy { it.id }.sortedByDescending { it.createdAt }
        val events = if (limit != null) ordered.take(limit) else ordered
        // Every copy counts, also the ones deduplicated above. A paged walk drops a repeat before it gets here.
        val sources = received.groupBy({ it.second.id }, { it.first }).mapValues { it.value.distinct() }
        val tail = walk.tail()
        if (show.references) {
            val codes = events.map { EventReferences.code(it, sources.getValue(it.id), show.neventAlways) }
            return emitList("references", codes, walk.head(codes.size), walk.relays, walk.relayErrors, walk.incomplete, tail)
        }
        return emitWithRelayErrors(
            walk.head(events.size),
            walk.relays,
            walk.relayErrors,
            walk.incomplete,
            events,
            // For scripts; in the text form it says each event's id a second time, so only when asked.
            tail = if (Output.mode == Output.Mode.TEXT && !show.seenOn) tail else tail + ("event_relays" to events.associate { event -> event.id to sources.getValue(event.id).map { it.url } }),
        )
    }

    /**
     * `--jsonl` and `--out`: each verified event goes to [sink] the moment it arrives, so the first
     * one is out before the slowest relay answered, and nothing is held for sorting. The price is
     * order: [round] stops at the first `--limit` events, which are not the newest ones.
     */
    private suspend fun stream(
        walk: Walk,
        sink: EventSink,
        round: EventSink.Round,
    ): Int {
        Output.whileOpen {
            val _ = round.untilFull { walk.into(round) }
        } ?: return Output.EXIT_CLOSED
        sink.failure?.let { return writeFailed(sink, it, round.count) }
        return emitWithRelayErrors(
            walk.head(round.count) + (sink.path?.let { mapOf("out" to it) } ?: emptyMap()) + walk.tail(),
            walk.relays,
            walk.relayErrors,
            walk.incomplete,
            // Written already: under --jsonl this only sends the summary to stderr.
            events = if (sink.path == null) emptyList() else null,
        )
    }

    /** `--only-missing FILE`: a [stream] of the events FILE lacks, or under `--json` one object with them. */
    private suspend fun missing(
        difference: FetchDifference,
        filter: Filter,
        relays: Set<NormalizedRelayUrl>,
        head: Map<String, Any?>,
        sink: EventSink?,
        limit: Int?,
        perRelay: Int?,
    ): Int {
        val collected = mutableListOf<Event>()
        val into = sink ?: EventSink.into(collected)
        val round = into.round(limit, perRelay)
        val errors = Output.whileOpen { difference.events(FetchDifference.comparable(filter), round) } ?: return Output.EXIT_CLOSED
        into.failure?.let { return writeFailed(into, it, round.count) }
        return emitWithRelayErrors(
            head + mapOf("count" to round.count) + (into.path?.let { mapOf("out" to it) } ?: emptyMap()),
            relays,
            errors.failed,
            errors.incomplete,
            events = if (into.path == null) collected else null,
        )
    }

    /** `--ids-only`: a line per id as the relays name them, or under `--json` one object with them. */
    private suspend fun ids(
        difference: FetchDifference,
        filter: Filter,
        relays: Set<NormalizedRelayUrl>,
        head: Map<String, Any?>,
        limit: Int?,
    ): Int {
        val cap = limit?.takeIf { it > 0 } ?: Int.MAX_VALUE
        val ids = mutableListOf<String>()
        val live = Output.mode == Output.Mode.TEXT && Output.field == null
        val errors =
            Output.whileOpen {
                difference.ids(FetchDifference.comparable(filter)) { id ->
                    synchronized(ids) {
                        if (ids.size < cap) {
                            ids.add(id)
                            if (live) Output.bare(id)
                        }
                    }
                }
            } ?: return Output.EXIT_CLOSED
        return emitList("ids", if (live) null else ids, head + mapOf("count" to ids.size), relays, errors.failed, errors.incomplete)
    }

    /**
     * A result that is a list of words instead of events: one per line, for the next command, or under
     * `--json` the list [key] of the usual object. [items] is null when they were printed already.
     */
    private fun emitList(
        key: String,
        items: List<String>?,
        head: Map<String, Any?>,
        relays: Set<NormalizedRelayUrl>,
        relayErrors: Map<NormalizedRelayUrl, RelayError>,
        incomplete: Map<NormalizedRelayUrl, Int>,
        tail: Map<String, Any?> = emptyMap(),
    ): Int =
        emitWithRelayErrors(head, relays, relayErrors, incomplete, tail = tail) { rest ->
            if (Output.mode == Output.Mode.TEXT && Output.field == null) items?.forEach(Output::bare) else Output.emit(head + mapOf(key to items) + rest)
        }

    /** What to print about the events instead of the events, and which of them. */
    private class Show(
        val references: Boolean,
        val neventAlways: Boolean,
        val idsOnly: Boolean,
        val missingFrom: File?,
        /** Name each event's relays in the text form as well. */
        val seenOn: Boolean,
    ) {
        /** `--only-missing` alone: events, one per line, as `>> FILE` needs them. */
        val streamsEvents get() = missingFrom != null && !idsOnly

        fun check(
            eventsGoTo: String?,
            paginate: Boolean,
            out: String?,
        ) {
            if (neventAlways && !references) throw BadArgs("--nevent-always goes with --references")
            if (references && (idsOnly || missingFrom != null)) throw BadArgs("--references needs the events themselves: leave --ids-only and --only-missing out")
            if (eventsGoTo != null && (references || idsOnly)) throw BadArgs("$eventsGoTo is for events, and --${if (references) "references" else "ids-only"} prints one line for each instead: redirect stdout")
            if (seenOn && (eventsGoTo != null || references || idsOnly || missingFrom != null)) throw BadArgs("--seen-on adds to the result of a plain fetch: it can't go with --references, --ids-only, --only-missing, --out or --jsonl")
            // A walk keeps the first copy of an event and forgets the rest.
            if (seenOn && paginate) throw BadArgs("--seen-on needs every relay's copy, which --paginate drops")
            if (paginate && (idsOnly || missingFrom != null)) throw BadArgs("--paginate has no use here: --ids-only and --only-missing always cover the whole filter")
            if (out != null && missingFrom != null && File(out).canonicalFile == missingFrom.canonicalFile) throw BadArgs("--out would empty the file --only-missing reads: append with `>> $out` instead")
        }
    }

    /** A full disk mid-export: say how far the file got, so a rerun can pick up with `--until` instead of starting over. */
    private fun writeFailed(
        sink: EventSink,
        cause: IOException,
        count: Int?,
    ) = Output.error("runtime", "writing ${sink.path} failed: ${cause.message}", mapOf("out" to sink.path, "count" to count))

    /**
     * `--paginate --limit 0`: page every relay to the end and write each verified, deduped
     * event the moment it arrives. Holding them to sort first is what ran a 24h walk of
     * relay.libernet.app (~28k events, ~230 MB of JSON) out of a 1 GB heap; here memory is
     * the dedup set's ids. The price is order: events come out in ARRIVAL order (relay by
     * relay, each newest-first page by page), not globally newest-first. The result shape
     * is unchanged — the same keys, one JSON object on one line under `--json`, with `count`
     * and `relay_errors` written after the `events` array.
     */
    private suspend fun streamAllPages(walk: Walk): Int {
        val relays = walk.relays
        val relayErrors = walk.relayErrors
        val incomplete = walk.incomplete
        val stream = Output.listStream(walk.head(0) - "count", "events")
        val count =
            try {
                Output.whileOpen {
                    walk.ctx.streamAllPages(walk.byRelay, walk.timeoutMs, onRelayResult = walk.onEnd, cache = false, resumeBackoff = PageRetryBackoff.RESUME, onRelayResume = walk.resumes::heard, unverified = walk.unverified) { _, event ->
                        stream.item({ event.toJson() }, { eventAsMap(event) })
                    }
                } ?: return Output.EXIT_CLOSED
            } catch (e: Throwable) {
                // Close the half-written object (with an `error`) before anything else reports:
                // a second JSON object after a cut-off one is unparseable either way. The relays
                // that refused so far are part of that answer, as on the normal path.
                val errors = reportRelayErrors(relayErrors, warn = true)
                stream.abort(e.message ?: e::class.simpleName, if (errors.isEmpty()) emptyMap() else mapOf("relay_errors" to errors))
                if (e is CancellationException || !stream.started) throw e
                return 1
            }

        // Nothing arrived, so nothing was written: answer exactly as the buffered path would
        // (an empty result, or `no_relay_served` when every relay refused).
        if (!stream.started) {
            return emitWithRelayErrors(walk.head(0), relays, relayErrors, events = emptyList(), tail = walk.tail())
        }

        // The incomplete error names every relay itself; a warning first would say each twice.
        val errors = reportRelayErrors(relayErrors, warn = incomplete.isEmpty())
        stream.finish(mapOf("count" to count) + walk.tail() + (if (errors.isEmpty()) emptyMap() else mapOf("relay_errors" to errors)))
        return if (incomplete.isEmpty()) 0 else incompleteError(mapOf("count" to count), relayErrors, incomplete)
    }

    /**
     * `unpaged_relays`, for the relays whose walk ended [PagedFetchResult.End.UNPAGEABLE]: a
     * `search` filter (NIP-50 hits are ranked, so they get one page) or a relay that ignores
     * `until`. Their answer may be partial, so each gets a stderr warning pointing at `amy
     * sync`, which reconciles the whole matching set over NIP-77 instead of paging it.
     * Empty when every walk paged to its end, so the key only appears when it means something.
     */
    private fun unpagedField(unpaged: Set<NormalizedRelayUrl>): Map<String, Any> {
        val sorted = synchronized(unpaged) { unpaged.sortedBy { it.url } }
        if (sorted.isEmpty()) return emptyMap()
        sorted.forEach { relay ->
            Output.warn(
                "${relay.url} could only be read one page deep (a search filter, or the relay ignores `until`), " +
                    "so this may be partial. To download every match, run `amy sync --relay ${relay.url}` with the same filter flags.",
            )
        }
        return mapOf("unpaged_relays" to sorted.map { it.url })
    }

    /** Returns the refusing relays as the `relay_errors` map, warning about each on stderr when [warn]. */
    private fun reportRelayErrors(
        relayErrors: Map<NormalizedRelayUrl, RelayError>,
        warn: Boolean,
    ): Map<String, Map<String, Any?>> {
        val sorted = synchronized(relayErrors) { relayErrors.entries.sortedBy { it.key.url }.map { it.key to it.value } }
        if (warn) sorted.forEach { (relay, error) -> Output.warn("${relay.url} ${error.describe()}") }
        return sorted.associate { (relay, error) -> relay.url to error.toMap() }
    }

    /** An event as the map its NIP-01 JSON would parse to, for text-mode rendering. */
    private fun eventAsMap(event: Event): Map<String, Any?> =
        linkedMapOf(
            "id" to event.id,
            "pubkey" to event.pubKey,
            "created_at" to event.createdAt,
            "kind" to event.kind,
            "tags" to event.tags.map { it.toList() },
            "content" to event.content,
            "sig" to event.sig,
        )

    /**
     * The re-asks of walks a connection ended, per relay: each one said on stderr as it happens,
     * and the counts reported as `resumes` when any. The quiet re-ask that confirms an empty
     * last page is routine, so it is neither said nor counted.
     */
    private class Resumes {
        private val counts = LinkedHashMap<NormalizedRelayUrl, Int>()

        fun heard(
            relay: NormalizedRelayUrl,
            attempt: Int,
            last: PagedFetchResult,
        ) {
            if (last.end == PagedFetchResult.End.DRAINED) return
            synchronized(counts) { counts[relay] = (counts[relay] ?: 0) + 1 }
            val why = "${last.end.name.lowercase()}${last.message?.let { ": $it" }.orEmpty()}"
            Output.warn("${relay.url} ended the walk ($why). Asking again from where it got to (attempt $attempt)")
        }

        fun field(): Map<String, Any> = synchronized(counts) { if (counts.isEmpty()) emptyMap() else mapOf("resumes" to counts.entries.associate { it.key.url to it.value }) }
    }

    /**
     * The `onRelayResult` hook every paged path shares: a refusal or silence goes to
     * [relayErrors], a walk read one page deep to [unpaged], and a walk that delivered events
     * before it gave up to [incomplete] with how many it delivered.
     */
    private fun walkEnded(
        relayErrors: MutableMap<NormalizedRelayUrl, RelayError>,
        unpaged: MutableSet<NormalizedRelayUrl>,
        incomplete: MutableMap<NormalizedRelayUrl, Int>,
    ): (NormalizedRelayUrl, PagedFetchResult) -> Unit =
        { relay, result ->
            val refusal = refusalOf(result)
            if (refusal != null) {
                synchronized(relayErrors) { relayErrors[relay] = refusal }
                if (result.downloaded > 0) synchronized(incomplete) { incomplete[relay] = result.downloaded }
            }
            if (result.end == PagedFetchResult.End.UNPAGEABLE) synchronized(unpaged) { unpaged.add(relay) }
        }

    private class Words(
        val codes: List<String>,
        val relays: Set<NormalizedRelayUrl>,
    )

    /**
     * Sorts the positionals. One that is neither a code nor a relay is `bad_args`: it used to be
     * dropped, and the fetch then asked for everything. A bare domain is a relay next to a filter
     * or a code. Alone it is the name that domain stands for: as a relay it would ask for anything
     * at all.
     */
    private fun sortWords(args: Args): Words {
        val filterFlags = (RawEventSupport.FILTER_FLAGS - "limit" + "filter").filter(args::given)
        val (codes, others) = args.positional.partition(FetchCodes::looksLikeCode)
        if (codes.isEmpty() && filterFlags.isEmpty() && others.isNotEmpty() && others.all(BARE_DOMAIN::matches)) return Words(others, RawEventSupport.relayFlag(args))
        val relays =
            others.map { word ->
                RawEventSupport.relayArgument(word) ?: throw BadArgs("unexpected argument: ${UserInput.shown(word)} (not a NIP-19 code, event id, name@domain or relay url)")
            }
        return Words(codes, RawEventSupport.relayFlag(args) + relays)
    }

    /** A code is asked for as one event or person, where it is: these are about a walk of many. */
    private val CODE_EXCLUDES = listOf("filter", "paginate", "all", "out", "limit-per-relay", "references", "ids-only", "only-missing", "no-verify", "seen-on")

    private val BARE_DOMAIN = Regex("^[\\w-]+(\\.[\\w-]+)+$")
}
