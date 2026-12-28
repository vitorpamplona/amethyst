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

import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.PreAuth
import com.vitorpamplona.amethyst.cli.UnaskedEvents
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.DEFAULT_STREAM_IN_FLIGHT
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.DeletionSettleResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.EventWithJson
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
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
 * a streamed upload ([PublishFanOut]). Thin assembly only: the windowing, streaming, back-pressure and the
 * walk-back past a relay that reconciles part of its set live in quartz; this file only
 * routes events to the store and haves to the upload.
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
        |                                               for bidirectional. Filter flags are the
        |                                               same as fetch/subscribe; empty filter
        |                                               reconciles the whole store. --up reports what
        |                                               the relay refused or never answered
        |                                               (upload_refused, upload_unanswered). Deletions
        |                                               propagate by default (--no-sync-deletions
        |                                               disables). --pre-auth logs in to the
        |                                               relay (NIP-42) first: one that requires
        |                                               a login refuses the reconcile without it.
        |       [--dry-run]                             names what would move (need_ids, have_ids) and
        |                                               moves nothing.
        |       [--or-fetch]                            pages the filter with plain REQs on a relay
        |                                               that can't reconcile.
        |       [--filter JSON|-]                       NIP-01 filters as JSON, as in fetch, synced
        |                                               one after the other. Without a filter flag
        |                                               they are read from stdin.
        """.trimMargin()

    private class Options(
        val up: Boolean,
        val down: Boolean,
        val syncDeletions: Boolean,
        val dryRun: Boolean,
        val orFetch: Boolean,
        val timeoutMs: Long,
    )

    /** What one relay's sync of one filter did. */
    private class Tally(
        filter: Filter,
        val localById: Map<HexKey, Event>,
    ) {
        var windows = 0
        var need = 0
        var have = 0
        val downloaded = AtomicInteger(0)
        val unasked = UnaskedEvents(listOf(filter))
        val answers = PublishTally()

        /** Our events the relay turned out to lack, as they were handed to the upload. */
        val lacking: MutableSet<HexKey> = ConcurrentHashMap.newKeySet()
        var deletions = DeletionSettleResult(0, 0, 0)
        var planned: Map<String, Any?> = emptyMap()
        var fetchedBecause: String? = null

        /** Those the relay has now, whether it lacked them until this run or not. */
        val uploaded get() = answers.accepted.get() + answers.duplicates.get()
    }

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help") {
            return Output.help(USAGE)
        }
        val args = RawEventSupport.filterArgs(rest)
        val named = RawEventSupport.targetRelays(args)
        if (named.isEmpty()) return Output.error("bad_args", "sync requires --relay URL")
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
        val preAuth = PreAuth.requested(args)
        val filters = FilterInputs.of(args, RawEventSupport.filterInput(args))
        args.rejectUnknown()

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val targets = QueryTargets.of(ctx, named)
            if (targets.relays.isEmpty()) return RelayError.noneServed(targets.refused)
            RelayError.warn(targets.refused)
            val login = PreAuth.run(ctx, preAuth, targets.relays, options.timeoutMs)
            return filters.forEach(ctx::requireUserHex) { sync(ctx, targets, it, options, login.takeIf { preAuth }) }
        }
    }

    /** Syncs [filter] with each relay in turn. One relay is the result itself; of several, each is in `relays`. */
    private suspend fun sync(
        ctx: Context,
        targets: QueryTargets,
        filter: Filter,
        options: Options,
        /** The `pre_auth` field, or null without `--pre-auth`. */
        login: Map<String, Any?>?,
    ): Int {
        val alone = targets.all.size == 1
        val done = LinkedHashMap<NormalizedRelayUrl, Tally>()
        val failed = LinkedHashMap<NormalizedRelayUrl, RelayError>()
        for (relay in targets.relays) {
            try {
                done[relay] = syncOne(ctx, relay, filter, options)
            } catch (e: NegentropySyncException) {
                val said = e.message ?: "negentropy sync failed"
                // A reconcile a relay refuses is not asked again after a login, so say how to log in first.
                val hint = if (login == null && "auth-required" in said) " (--pre-auth logs in to the relay first)" else ""
                failed[relay] = RelayError("sync_error", said + hint)
            }
        }
        if (alone) {
            failed.values.firstOrNull()?.let { return Output.error("sync_error", it.message, login.orEmpty()) }
            Output.emit(done.entries.single().let { (relay, tally) -> report(relay, tally, options) } + login.orEmpty())
            return 0
        }
        val refusals = mapOf("relay_errors" to RelayError.toMap(targets.refused + failed))
        if (done.isEmpty()) {
            return Output.error("sync_error", failed.entries.joinToString("; ") { (relay, error) -> "${relay.url}: ${error.message}" }, refusals + login.orEmpty())
        }
        failed.forEach { (relay, error) -> Output.warn("${relay.url} was not synced: ${error.message}") }
        Output.emit(
            mapOf(
                "relays" to done.map { (relay, tally) -> report(relay, tally, options) },
                "downloaded" to done.values.sumOf { it.downloaded.get() },
                "uploaded" to done.values.sumOf { it.uploaded },
            ) + (if (targets.refused.isEmpty() && failed.isEmpty()) emptyMap() else refusals) + login.orEmpty(),
        )
        return if (failed.isEmpty()) 0 else 1
    }

    private fun report(
        relay: NormalizedRelayUrl,
        tally: Tally,
        options: Options,
    ): Map<String, Any?> =
        buildMap {
            put("relay", relay.url)
            put("local_events", tally.localById.size)
            put("windows", tally.windows)
            put("need", tally.need)
            put("have", tally.have)
            put("downloaded", tally.downloaded.get())
            put("uploaded", tally.uploaded)
            put("deletions_sent_up", tally.deletions.sentUp)
            put("deletions_applied_down", tally.deletions.appliedDown)
            put("deletion_rounds", tally.deletions.rounds)
            putAll(tally.planned)
            tally.fetchedBecause?.let {
                put("fetched_instead", true)
                put("fallback_cause", it)
            }
            if (options.up && !options.dryRun) putAll(uploadAnswers(tally.answers, tally.lacking.size))
        }

    private suspend fun syncOne(
        ctx: Context,
        relay: NormalizedRelayUrl,
        filter: Filter,
        options: Options,
    ): Tally {
        val localEvents = ctx.store.query<Event>(filter)
        val localEntries = localEvents.map { IdAndTime(it.createdAt, it.id) }
        val tally = Tally(filter, localEvents.associateBy { it.id })

        if (options.dryRun) {
            val diff = ctx.client.negentropyReconcileIds(relay, filter, localEntries, idleTimeoutMs = options.timeoutMs, reconcileConcurrency = RECONCILE_CONCURRENCY)
            tally.windows = diff.windows
            tally.need = diff.needIds.size
            tally.have = diff.haveIds.size
            tally.planned = mapOf("dry_run" to true, "need_ids" to diff.needIds, "have_ids" to diff.haveIds)
            return tally
        }

        // ── Pass 1: content settle — download needs, upload haves, through quartz's
        // sync (which also walks back past a relay that reconciles only part of its
        // set). No deletion logic, so a plain sync costs exactly what it always did.
        // Anything we deleted is rejected by our own tombstone and stays a "need".
        try {
            val result =
                coroutineScope {
                    // Ids alone, all of them held in localById: no bound, so a relay slow to store
                    // our events doesn't leave the reconcile waiting until it times out.
                    val haveBatches = Channel<List<HexKey>>(Channel.UNLIMITED)
                    val uploader =
                        launch {
                            upload(ctx, relay, haveBatches.receiveAsFlow().transform { batch -> batch.forEach { emit(it) } }, tally, options)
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
                            onHaveIds = { batch ->
                                if (options.up) {
                                    tally.lacking += batch
                                    haveBatches.send(batch)
                                }
                            },
                        ) { if (tally.unasked.asked(relay, it) && ctx.verifyAndStore(it)) tally.downloaded.incrementAndGet() }
                    } finally {
                        haveBatches.close()
                        uploader.join()
                    }
                }
            tally.windows = result.windows
            tally.need = result.needCount
            tally.have = result.haveCount
        } catch (e: NegentropySyncException) {
            if (!options.orFetch) throw e
            fetchInstead(ctx, relay, filter, options, tally, e)
            tally.unasked.warn()
            // The deletion pass reconciles too, which this relay just refused.
            return tally
        }

        tally.unasked.warn()

        // ── Pass 2+: deletion settle. The reusable quartz accessory re-reconciles
        // and resolves only the residual — send our deletions up for what we deleted
        // (bounded by --down), apply the relay's kind-5 down for what it deleted
        // (bounded by --up) — looping until stable. Cheap regardless of database size
        // (see negentropySettleDeletions), and best-effort so it can't fail the sync.
        if (options.syncDeletions) {
            tally.deletions =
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
        }
        return tally
    }

    /** Streams our events named by [ids] to [relay]. */
    private suspend fun upload(
        ctx: Context,
        relay: NormalizedRelayUrl,
        ids: Flow<HexKey>,
        tally: Tally,
        options: Options,
    ) = PublishFanOut(ctx, DEFAULT_STREAM_IN_FLIGHT, options.timeoutMs, live = false, tally.answers)
        .run(ids.mapNotNull { id -> tally.localById[id]?.let { EventWithJson(it, it.toJson()) } }, only = setOf(relay)) { setOf(relay) }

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
        cause: NegentropySyncException,
    ) {
        val why = cause.message ?: "negentropy sync failed"
        tally.fetchedBecause = why
        Output.warn("${relay.url} can't reconcile ($why); paging it instead")
        val theirs = HashSet<HexKey>()
        var walk: PagedFetchResult? = null
        coroutineScope {
            val fresh = Channel<Event>(Channel.UNLIMITED)
            val storing = launch { for (event in fresh) if (ctx.verifyAndStore(event)) tally.downloaded.incrementAndGet() }
            try {
                // Uncached here: the walk only hands on what it accepts, and an event we already
                // hold must still be counted as theirs.
                ctx.streamAllPages(mapOf(relay to listOf(filter)), options.timeoutMs, onRelayResult = { _, result -> walk = result }, cache = false) { _, event ->
                    if (tally.unasked.asked(relay, event)) {
                        theirs.add(event.id)
                        if (options.down && event.id !in tally.localById) fresh.trySend(event)
                    }
                }
            } finally {
                fresh.close()
                storing.join()
            }
        }
        val refusal = walk?.let { refusalOf(it) }
        if (refusal != null && theirs.isEmpty()) {
            Output.warn("${relay.url} could not be paged either: ${refusal.describe()}")
            throw cause
        }
        tally.need = theirs.count { it !in tally.localById }
        val have = tally.localById.keys - theirs
        tally.have = have.size
        if (!options.up) return
        // The reconcile may have handed some to the upload before it failed.
        val left = have - tally.lacking
        tally.lacking += left
        if (refusal == null && walk?.end != PagedFetchResult.End.UNPAGEABLE) {
            upload(ctx, relay, left.asFlow(), tally, options)
        } else {
            Output.warn("${relay.url} was only partly read, so nothing more was uploaded: an event it holds could look missing")
        }
    }

    /** What the relay said to the events it lacked. `uploaded` counts those it has now. */
    private fun uploadAnswers(
        answers: PublishTally,
        haves: Int,
    ): Map<String, Any> =
        linkedMapOf(
            "upload_duplicate" to answers.duplicates.get(),
            "upload_refused" to answers.refused.get(),
            "upload_refused_reasons" to answers.reasons(),
            "upload_unanswered" to answers.unanswered.get(),
            "upload_unsent" to haves - answers.answered(),
        )
}
