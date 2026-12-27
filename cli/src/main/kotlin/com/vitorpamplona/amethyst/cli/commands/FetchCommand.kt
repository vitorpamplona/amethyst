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
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PageRetryBackoff
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PagedFetchResult
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import java.io.File
import java.io.IOException
import java.util.zip.GZIPOutputStream
import kotlin.coroutines.cancellation.CancellationException

/**
 * `amy fetch [--kind …] [--author …] [--id …] [--tag …] [--since/--until TS]
 *            [--limit N] [--search TEXT] [--relay URL[,URL…]] [--timeout SECS]
 *            [--paginate]`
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
        |        [--limit-per-relay N] [--no-verify]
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
        |                                                arrival order (not newest-first);
        |                                                --out FILE writes them there, one JSON
        |                                                per line (gzipped for .gz), and prints
        |                                                only the summary.
        |                                                A --search with words gets one page per
        |                                                relay (hits are ranked; listed in
        |                                                unpaged_relays, `amy sync` gets them all);
        |                                                key:value tokens alone (include:spam) page,
        |                                                except trust-ranked observer:<pubkey>.
        |                                                --limit-per-relay takes up to N events
        |                                                from each relay instead of N in all.
        |                                                --no-verify prints events with a wrong id
        |                                                or signature too, lists them in
        |                                                invalid_ids, and stores nothing.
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
        // `--limit`: omitted → DEFAULT_LIMIT on BOTH the plain and --paginate paths;
        // `0` → unbounded (drain everything — only useful with --paginate).
        // `effectiveLimit == null` means "no cap".
        val explicitLimit = args.intFlagOrNull("limit", min = 0)
        val perRelay = args.intFlagOrNull("limit-per-relay", min = 1)
        if (perRelay != null && explicitLimit != null) throw BadArgs("--limit is for all relays together and --limit-per-relay for each: use one")
        // Under --limit-per-relay each relay's own answer is cut, and what they send together is not.
        val effectiveLimit: Int? = if (explicitLimit == 0 || perRelay != null) null else (explicitLimit ?: DEFAULT_LIMIT)
        val unverified = if (args.bool("no-verify")) UnverifiedEvents() else null
        val timeoutMs = args.timeoutMs(8)
        val paginate = args.bool("paginate") || args.bool("all")
        val out = args.flag("out")
        val refresh = args.bool("refresh")
        val input = RawEventSupport.filterInput(args)
        val words = sortWords(args)
        val preAuth = PreAuth.requested(args)
        args.rejectUnknown()
        if (out != null && Output.mode == Output.Mode.JSONL) return Output.error("bad_args", "--jsonl and --out both say where the events go: use one")

        if (words.codes.isNotEmpty()) {
            listOf("paginate", "all", "out", "limit-per-relay", "no-verify").firstOrNull(args::given)?.let { throw BadArgs("--$it can't be combined with a code") }
            return FetchCodes(input, words.relays, explicitLimit, timeoutMs, refresh, preAuth).run(dataDir, words.codes)
        }
        if (refresh) throw BadArgs("--refresh is about the author of a code: without one, fetch asks the relays you name or your own")

        Context.openOrAnonymous(dataDir).use { ctx ->
            // Carry the effective limit on the filter so both paths agree: --paginate
            // pages each relay up to it (or fully drains the filter when unbounded) and a
            // plain fetch asks the relay for that many.
            val filter = RawEventSupport.buildFilter(ctx, input).copy(limit = perRelay ?: effectiveLimit)
            ctx.prepare()
            val relays = RawEventSupport.queryTargets(ctx, words.relays)
            if (relays.isEmpty()) return Output.error("no_relays", "no relays available; pass --relay or run `amy relay add`")

            if (out != null && !(paginate && effectiveLimit == null)) return Output.error("bad_args", "--out streams a whole walk: it needs --paginate --limit 0")
            val login = PreAuth.run(ctx, preAuth, relays, timeoutMs)
            val asked = mapOf("queried_relays" to relays.map { it.url }) + login

            val relayErrors = mutableMapOf<NormalizedRelayUrl, RelayError>()
            val unpaged = mutableSetOf<NormalizedRelayUrl>()
            val incomplete = mutableMapOf<NormalizedRelayUrl, Int>()
            val resumes = Resumes()
            val onWalkEnd = walkEnded(relayErrors, unpaged, incomplete)

            // Unbounded walk: there is no "newest N" to keep, so nothing needs sorting —
            // write each event out as it arrives instead of holding the whole history.
            if (paginate && filter.limit == null && out != null) return streamAllPagesToFile(ctx, filter, relays, asked, timeoutMs, relayErrors, unpaged, incomplete, onWalkEnd, resumes, unverified, File(out))
            if (out != null) return Output.error("bad_args", "--out streams a whole walk: it needs --paginate --limit 0")
            if (paginate && filter.limit == null) return streamAllPages(ctx, filter, relays, asked, timeoutMs, relayErrors, unpaged, incomplete, onWalkEnd, resumes, unverified)

            val received =
                if (paginate) {
                    ctx.drainAllPages(
                        relays.associateWith { listOf(filter) },
                        timeoutMs,
                        onRelayResult = onWalkEnd,
                        resumeBackoff = PageRetryBackoff.RESUME,
                        onRelayResume = resumes::heard,
                        unverified = unverified,
                    )
                } else {
                    val result = ctx.drainResult(relays.associateWith { listOf(filter) }, timeoutMs, unverified = unverified)
                    relayErrors.putAll(relayErrorsOf(result))
                    result.events
                }
            val ordered =
                received
                    .asSequence()
                    .map { it.second }
                    .distinctBy { it.id }
                    .sortedByDescending { it.createdAt }
            // effectiveLimit caps the output on both paths; null (--limit 0) is uncapped.
            val capped = if (effectiveLimit != null) ordered.take(effectiveLimit) else ordered
            val events = capped.toList()

            return emitWithRelayErrors(
                asked + mapOf("count" to events.size),
                relays,
                relayErrors,
                incomplete,
                events,
                tail = unpagedField(unpaged) + resumes.field() + unverified?.field().orEmpty(),
            )
        }
    }

    /**
     * `--paginate --limit 0`: page every relay to the end and write each verified, deduped
     * event the moment it arrives. Holding them to sort first is what ran a 24h walk of
     * relay.libernet.app (~28k events, ~230 MB of JSON) out of a 1 GB heap; here memory is
     * the dedup set's ids. The price is order: events come out in ARRIVAL order (relay by
     * relay, each newest-first page by page), not globally newest-first. The result shape
     * is unchanged — the same keys, one JSON object on one line under `--json`, with `count`
     * and `relay_errors` written after the `events` array.
     */
    private suspend fun streamAllPages(
        ctx: Context,
        filter: Filter,
        relays: Set<NormalizedRelayUrl>,
        asked: Map<String, Any?>,
        timeoutMs: Long,
        relayErrors: Map<NormalizedRelayUrl, RelayError>,
        unpaged: Set<NormalizedRelayUrl>,
        incomplete: Map<NormalizedRelayUrl, Int>,
        onWalkEnd: (NormalizedRelayUrl, PagedFetchResult) -> Unit,
        resumes: Resumes,
        unverified: UnverifiedEvents?,
    ): Int {
        val stream = Output.listStream(asked, "events")
        val count =
            try {
                Output.whileOpen {
                    ctx.streamAllPages(relays.associateWith { listOf(filter) }, timeoutMs, onRelayResult = onWalkEnd, resumeBackoff = PageRetryBackoff.RESUME, onRelayResume = resumes::heard, unverified = unverified) { _, event ->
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
            return emitWithRelayErrors(asked + mapOf("count" to 0), relays, relayErrors, events = emptyList(), tail = unpagedField(unpaged))
        }

        // The incomplete error names every relay itself; a warning first would say each twice.
        val errors = reportRelayErrors(relayErrors, warn = incomplete.isEmpty())
        stream.finish(mapOf("count" to count) + unpagedField(unpaged) + resumes.field() + unverified?.field().orEmpty() + (if (errors.isEmpty()) emptyMap() else mapOf("relay_errors" to errors)))
        return if (incomplete.isEmpty()) 0 else incompleteError(mapOf("count" to count), relayErrors, incomplete)
    }

    /**
     * `--paginate --limit 0 --out FILE`: [streamAllPages] into a file, one event per line, the
     * shape `amy publish --file` reads back, verified but not cached. Stdout carries only the
     * summary.
     */
    private suspend fun streamAllPagesToFile(
        ctx: Context,
        filter: Filter,
        relays: Set<NormalizedRelayUrl>,
        asked: Map<String, Any?>,
        timeoutMs: Long,
        relayErrors: Map<NormalizedRelayUrl, RelayError>,
        unpaged: Set<NormalizedRelayUrl>,
        incomplete: Map<NormalizedRelayUrl, Int>,
        onWalkEnd: (NormalizedRelayUrl, PagedFetchResult) -> Unit,
        resumes: Resumes,
        unverified: UnverifiedEvents?,
        file: File,
    ): Int {
        val raw =
            try {
                file.outputStream().buffered(1 shl 16)
            } catch (e: IOException) {
                return Output.error("bad_args", "cannot write --out ${file.path}: ${e.message}")
            }
        val writer = (if (file.name.endsWith(".gz")) GZIPOutputStream(raw, 1 shl 16) else raw).bufferedWriter()
        var written = 0
        val count =
            try {
                writer.use { w ->
                    // Not cached: an export is the one walk too large for the local store.
                    ctx.streamAllPages(relays.associateWith { listOf(filter) }, timeoutMs, onRelayResult = onWalkEnd, cache = false, resumeBackoff = PageRetryBackoff.RESUME, onRelayResume = resumes::heard, unverified = unverified) { _, event ->
                        synchronized(w) {
                            w.write(event.toJson())
                            w.write('\n'.code)
                            written++
                        }
                    }
                }
            } catch (e: IOException) {
                // A full disk mid-export: say how far the file got, so a rerun can pick up with
                // `--until` instead of starting over.
                return Output.error("runtime", "writing ${file.path} failed: ${e.message}", mapOf("out" to file.path, "count" to written))
            }
        return emitWithRelayErrors(
            asked + mapOf("count" to count, "out" to file.path) + unpagedField(unpaged) + resumes.field() + unverified?.field().orEmpty(),
            relays,
            relayErrors,
            incomplete,
        )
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
            System.err.println(
                "warning: ${relay.url} could only be read one page deep (a search filter, or the relay ignores `until`), " +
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
        if (warn) sorted.forEach { (relay, error) -> System.err.println("warning: ${relay.url} ${error.describe()}") }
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
            System.err.println("warning: ${relay.url} ended the walk ($why). Asking again from where it got to (attempt $attempt)")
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

    /** What the plain arguments of a fetch are: codes (or the `-` that reads them from stdin), and relays to ask. */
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
        val filterFlags = (RawEventSupport.FILTER_FLAGS - "limit").filter(args::given)
        val (codes, others) = args.positional.partition(FetchCodes::looksLikeCode)
        if (codes.isEmpty() && filterFlags.isEmpty() && others.isNotEmpty() && others.all(BARE_DOMAIN::matches)) return Words(others, RawEventSupport.relayFlag(args))
        val relays =
            others.map { word ->
                RawEventSupport.relayArgument(word) ?: throw BadArgs("unexpected argument: ${UserInput.shown(word)} (not a NIP-19 code, event id, name@domain or relay url)")
            }
        return Words(codes, RawEventSupport.relayFlag(args) + relays)
    }

    private val BARE_DOMAIN = Regex("^[\\w-]+(\\.[\\w-]+)+$")
}
