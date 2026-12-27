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
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.NegentropySyncException
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PagedFetchResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.negentropyReconcileIds
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.negentropySettleDeletions
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.negentropySync
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.store.IdAndTime
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

/**
 * `amy sync --relay URL[,URL…] [filter flags] [--down] [--up] [--dry-run] [--or-fetch] [--timeout SECS]`
 *
 * NIP-77 Negentropy set-reconciliation between the local event store and a
 * relay (nak's `sync`, adapted to amy's local-store model). The protocol
 * itself is quartz's [negentropySync]: it pins the relay with a keep-alive
 * subscription, splits the filter by `created_at` window whenever the relay
 * caps the set (strfry `max_sync_events`), downloads the relay's side by id,
 * and hands back ours once each have is settled. This command closes the loop:
 *
 *   --down  (default)  download events the relay has and we lack (REQ by id)
 *   --up               upload events we have and the relay lacks (EVENT)
 *
 * Pass both for a full bidirectional sync. The filter flags are the same as
 * `fetch`/`subscribe`; an empty filter reconciles the whole store.
 *
 * Deletion propagation (on by default; disable with `--no-sync-deletions`) is a
 * **second pass over the residual**, not per-event work in the content pass — so it
 * costs the same whether the database is tiny or huge. After the content settle, a
 * re-reconcile's leftover diff is (barring races) exactly the events a deletion kept
 * from converging:
 *
 *   - a residual **need** (relay has it, we still lack it after `--down` tried to
 *     download) = we deleted it → publish OUR covering deletion up so the relay drops it;
 *   - a residual **have** (we have it, relay still lacks it after `--up` tried to upload)
 *     = the relay deleted it → pull the relay's covering kind-5 down and apply it locally.
 *
 * Coverage is any way a deletion reaches an event ([deletionsCovering]): a NIP-09 kind-5
 * by id (`e`) or address (`a`, cutoff-checked), or a NIP-62 vanish targeting this relay
 * (up direction only — a pulled vanish is not auto-applied, its blast radius being the
 * whole account). The residual is small (only real deletion mismatches), so only it is
 * fetched — never the whole need set. The loop repeats until a round resolves nothing.
 * So `amy sync` (default `--down`) makes the relay honor your deletions; `--up` makes
 * your store honor the relay's; `--up --down` converges both ways.
 *
 * Content is quartz's `negentropySync` in every direction: its [DOWNLOAD_WORKERS]
 * concurrent by-id downloads feed `Context.verifyAndStore`, and the haves it settles feed
 * a single uploader. Thin assembly only: the windowing, streaming, back-pressure and the
 * walk-back past a relay that reconciles part of its set live in quartz; this file only
 * routes events to the store and haves to `Context.publish`.
 */
object SyncCommand {
    private const val ID_CHUNK = 500

    /**
     * Concurrent by-id download REQs. With [RECONCILE_CONCURRENCY] NEG
     * sessions and the keep-alive, peak concurrent subscriptions on the
     * relay are DOWNLOAD_WORKERS + RECONCILE_CONCURRENCY + 1 = 7 — well
     * under the common NIP-11 `max_subscriptions` floor of 20.
     */
    private const val DOWNLOAD_WORKERS = 4

    /** Overlapped `created_at`-window reconciles after an over-cap split. */
    private const val RECONCILE_CONCURRENCY = 2

    /** The `wantId` gate of an upload-only sync: the reconcile still names the relay's ids. */
    private val NO_DOWNLOADS: (HexKey) -> Boolean = { false }

    /**
     * Cap on deletion-settle rounds. Each round resolves the residual it can and
     * re-reconciles; a healthy sync converges in 1–2 (round N sends/applies, round
     * N+1 confirms empty). The cap only bounds pathological non-convergence (e.g. a
     * relay that refuses a deletion), which the "resolved nothing → stop" check
     * normally catches first.
     */
    private const val MAX_DELETION_ROUNDS = 4

    val USAGE: String =
        """
        |amy sync — NIP-77 Negentropy reconcile between the local store and relays
        |
        |  sync --relay URL[,URL…] [<filter flags>]    several relays are reconciled one after
        |       [--down] [--up] [--timeout SECS]        the other. --down (default) pulls
        |       [--no-sync-deletions]                   events we lack; --up pushes ours; both
        |       [--dry-run] [--or-fetch]                for bidirectional. Filter flags are the
        |                                               same as fetch/subscribe; empty filter
        |                                               reconciles the whole store. Deletions
        |                                               propagate by default (--no-sync-deletions
        |                                               disables). --dry-run names what would move
        |                                               (need_ids, have_ids) and moves nothing.
        |                                               --or-fetch pages the filter with plain
        |                                               REQs on a relay that can't reconcile.
        """.trimMargin()

    /** What one relay's sync did. Several filters (an naddr beside ids) add up. */
    private class Tally {
        var local = 0
        var windows = 0
        var need = 0
        var have = 0
        val downloaded = AtomicInteger(0)
        val uploaded = AtomicInteger(0)
        val refusedUploads = ConcurrentLinkedQueue<Map<String, Any?>>()
        val needIds = mutableListOf<HexKey>()
        val haveIds = mutableListOf<HexKey>()
        var sentUp = 0
        var appliedDown = 0
        var rounds = 0
        var fetchedBecause: String? = null
    }

    private class Options(
        val up: Boolean,
        val down: Boolean,
        val syncDeletions: Boolean,
        val dryRun: Boolean,
        val orFetch: Boolean,
        val timeoutMs: Long,
    )

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            System.err.println(USAGE)
            return 0
        }
        val args = Args(rest)
        if (args.valueFlag("relay") == null) return Output.error("bad_args", "sync requires --relay URL")
        val named = RawEventSupport.relayFlag(args)
        // Default direction is download; --up adds upload.
        val up = args.bool("up")
        val options =
            Options(
                up = up,
                down = args.bool("down") || !up,
                syncDeletions = !args.bool("no-sync-deletions"),
                dryRun = args.bool("dry-run"),
                orFetch = args.bool("or-fetch"),
                timeoutMs = args.timeoutMs(30),
            )
        val query = QueryFlags.parse(args)
        args.rejectUnknown()
        args.rejectRepeated()
        args.rejectExtraPositionals(0)

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val filters = query.filters(ctx)
            val targets = QueryTargets.of(ctx, args)
            if (targets.relays.isEmpty()) return RelayError.noneServed(targets.refused)
            RelayError.warn(targets.refused)

            val done = mutableListOf<Map<String, Any?>>()
            val failed = LinkedHashMap<NormalizedRelayUrl, String>()
            for (relay in targets.relays) {
                try {
                    val tally = Tally()
                    filters.forEach { syncOne(ctx, relay, it, options, tally) }
                    done.add(report(relay, tally, options))
                } catch (e: NegentropySyncException) {
                    failed[relay] = e.message ?: "negentropy sync failed"
                }
            }
            val refusals = targets.refused.entries.associate { it.key.url to it.value.toMap() } + failed.entries.associate { it.key.url to mapOf("reason" to "sync_error", "message" to it.value) }
            if (done.isEmpty()) {
                return Output.error("sync_error", failed.entries.joinToString("; ") { if (named.size == 1) it.value else "${it.key.url}: ${it.value}" }, if (named.size == 1) emptyMap() else mapOf("relay_errors" to refusals))
            }
            failed.forEach { (relay, why) -> System.err.println("warning: ${relay.url} was not synced: $why") }
            if (named.size == 1) {
                Output.emit(done.single())
                return 0
            }
            Output.emit(
                mapOf(
                    "relays" to done,
                    "downloaded" to done.sumOf { it["downloaded"] as Int },
                    "uploaded" to done.sumOf { it["uploaded"] as Int },
                ) + (if (refusals.isEmpty()) emptyMap() else mapOf("relay_errors" to refusals)),
            )
            return if (failed.isEmpty()) 0 else 1
        }
    }

    private fun report(
        relay: NormalizedRelayUrl,
        tally: Tally,
        options: Options,
    ): Map<String, Any?> =
        buildMap {
            put("relay", relay.url)
            put("local_events", tally.local)
            put("windows", tally.windows)
            put("need", tally.need)
            put("have", tally.have)
            put("downloaded", tally.downloaded.get())
            put("uploaded", tally.uploaded.get())
            put("deletions_sent_up", tally.sentUp)
            put("deletions_applied_down", tally.appliedDown)
            put("deletion_rounds", tally.rounds)
            if (options.dryRun) {
                put("dry_run", true)
                put("need_ids", tally.needIds)
                put("have_ids", tally.haveIds)
            }
            tally.fetchedBecause?.let {
                put("fetched_instead", true)
                put("fallback_cause", it)
            }
            if (tally.refusedUploads.isNotEmpty()) put("upload_refused", tally.refusedUploads.toList())
        }

    private suspend fun syncOne(
        ctx: Context,
        relay: NormalizedRelayUrl,
        filter: Filter,
        options: Options,
        tally: Tally,
    ) {
        val localEvents = ctx.store.query<Event>(filter)
        val localById = localEvents.associateBy { it.id }
        val localEntries = localEvents.map { IdAndTime(it.createdAt, it.id) }
        tally.local += localEvents.size

        if (options.dryRun) {
            val diff = ctx.client.negentropyReconcileIds(relay, filter, localEntries, idleTimeoutMs = options.timeoutMs, reconcileConcurrency = RECONCILE_CONCURRENCY)
            tally.windows += diff.windows
            tally.need += diff.needIds.size
            tally.have += diff.haveIds.size
            tally.needIds.addAll(diff.needIds)
            tally.haveIds.addAll(diff.haveIds)
            return
        }

        suspend fun upload(event: Event) {
            val ack = ctx.publish(event, setOf(relay)).values.first()
            if (ack.accepted) tally.uploaded.incrementAndGet() else tally.refusedUploads.add(mapOf("event_id" to event.id, "reason" to ack.message))
        }

        // ── Pass 1: content settle — download needs, upload haves, through quartz's
        // sync (which also walks back past a relay that reconciles only part of its
        // set). No deletion logic, so a plain sync costs exactly what it always did.
        // Anything we deleted is rejected by our own tombstone and stays a "need".
        try {
            val result =
                coroutineScope {
                    val haveBatches = Channel<List<HexKey>>(Channel.UNLIMITED)
                    val uploader =
                        launch {
                            for (batch in haveBatches) batch.forEach { id -> localById[id]?.let { upload(it) } }
                        }
                    try {
                        ctx.client.negentropySync(
                            relay = relay,
                            filter = filter,
                            maxConcurrentReqs = DOWNLOAD_WORKERS,
                            fetchBatch = ID_CHUNK,
                            idleTimeoutMs = options.timeoutMs,
                            reconcileConcurrency = RECONCILE_CONCURRENCY,
                            localEntries = localEntries,
                            // --up alone uploads and downloads nothing.
                            wantId = if (options.down) null else NO_DOWNLOADS,
                            onHaveIds = { batch -> if (options.up) haveBatches.send(batch) },
                        ) { if (ctx.verifyAndStore(it)) tally.downloaded.incrementAndGet() }
                    } finally {
                        haveBatches.close()
                        uploader.join()
                    }
                }
            tally.windows += result.windows
            tally.need += result.needCount
            tally.have += result.haveCount
        } catch (e: NegentropySyncException) {
            if (!options.orFetch) throw e
            fetchInstead(ctx, relay, filter, options, tally, localById, e, ::upload)
            // The deletion pass reconciles too, which this relay just refused.
            return
        }

        // ── Pass 2+: deletion settle. The reusable quartz accessory re-reconciles
        // and resolves only the residual — send our deletions up for what we deleted
        // (bounded by --down), apply the relay's kind-5 down for what it deleted
        // (bounded by --up) — looping until stable. Cheap regardless of database size
        // (see negentropySettleDeletions), and best-effort so it can't fail the sync.
        if (options.syncDeletions) {
            val deletions =
                ctx.client.negentropySettleDeletions(
                    relay = relay,
                    filter = filter,
                    store = ctx.store,
                    sendUp = options.down,
                    applyDown = options.up,
                    batchSize = ID_CHUNK,
                    idleTimeoutMs = options.timeoutMs,
                    maxRounds = MAX_DELETION_ROUNDS,
                    reconcileConcurrency = RECONCILE_CONCURRENCY,
                )
            tally.sentUp += deletions.sentUp
            tally.appliedDown += deletions.appliedDown
            tally.rounds += deletions.rounds
        }
    }

    /**
     * `--or-fetch`: the relay would not reconcile ([cause]), so its whole side is paged with
     * plain REQs. That names every id it holds, which is all an upload needs: but only a walk
     * that reached the end proves an id absent, so a partial one uploads nothing.
     */
    private suspend fun fetchInstead(
        ctx: Context,
        relay: NormalizedRelayUrl,
        filter: Filter,
        options: Options,
        tally: Tally,
        localById: Map<HexKey, Event>,
        cause: NegentropySyncException,
        upload: suspend (Event) -> Unit,
    ) {
        tally.fetchedBecause = cause.message ?: "negentropy sync failed"
        System.err.println("warning: ${relay.url} can't reconcile (${tally.fetchedBecause}); paging it instead")
        val theirs = HashSet<HexKey>()
        var walk: PagedFetchResult? = null
        coroutineScope {
            val fresh = Channel<Event>(Channel.UNLIMITED)
            val storing = launch { for (event in fresh) if (ctx.verifyAndStore(event)) tally.downloaded.incrementAndGet() }
            try {
                // Uncached here: the walk only hands on what it accepts, and an event we already
                // hold must still be counted as theirs.
                ctx.streamAllPages(mapOf(relay to listOf(filter)), options.timeoutMs, onRelayResult = { _, result -> walk = result }, cache = false) { _, event ->
                    theirs.add(event.id)
                    if (options.down && event.id !in localById) fresh.trySend(event)
                }
            } finally {
                fresh.close()
                storing.join()
            }
        }
        val refusal = walk?.let { RelayError.ofWalk(it) }
        if (refusal != null && theirs.isEmpty()) {
            System.err.println("warning: ${relay.url} could not be paged either: ${refusal.describe()}")
            throw cause
        }
        tally.need += theirs.count { it !in localById }
        val have = localById.keys - theirs
        tally.have += have.size
        when {
            !options.up -> Unit
            refusal == null && walk?.end != PagedFetchResult.End.UNPAGEABLE -> have.forEach { upload(localById.getValue(it)) }
            else -> System.err.println("warning: ${relay.url} was only partly read, so nothing was uploaded: an event it holds could look missing")
        }
    }
}
