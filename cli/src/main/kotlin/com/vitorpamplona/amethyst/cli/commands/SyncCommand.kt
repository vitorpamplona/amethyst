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
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.negentropySettleDeletions
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.negentropySync
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.store.IdAndTime
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/**
 * `amy sync --relay URL [filter flags] [--down] [--up] [--timeout SECS]`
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
        |amy sync — NIP-77 Negentropy reconcile between the local store and a relay
        |
        |  sync --relay URL [<filter flags>]           a reconcile is inherently per-relay: one
        |       [--down] [--up] [--timeout SECS]        relay per run (run it once per relay to
        |       [--no-sync-deletions]                   sync several). --down (default) pulls
        |                                               events we lack; --up pushes ours; both
        |                                               for bidirectional. Filter flags are the
        |                                               same as fetch/subscribe; empty filter
        |                                               reconciles the whole store. --up reports what
        |                                               the relay refused or never answered
        |                                               (upload_refused, upload_unanswered). Deletions
        |                                               propagate by default (--no-sync-deletions
        |                                               disables). --pre-auth logs in to the
        |                                               relay (NIP-42) first: one that requires
        |                                               a login refuses the reconcile without it.
        |       [--filter JSON|-]                       NIP-01 filters as JSON, as in fetch, synced
        |                                               one after the other. Without a filter flag
        |                                               they are read from stdin.
        """.trimMargin()

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help") {
            return Output.help(USAGE)
        }
        val args = RawEventSupport.filterArgs(rest)
        val relay =
            RawEventSupport.targetRelays(args).singleOrNull()
                ?: return Output.error("bad_args", "sync requires --relay URL (exactly one relay per run)")
        val timeoutMs = args.timeoutMs(30)
        // Default direction is download; --up adds upload.
        val up = args.bool("up")
        val down = args.bool("down") || !up
        val syncDeletions = !args.bool("no-sync-deletions")
        val preAuth = PreAuth.requested(args)
        val filters = FilterInputs.of(args, RawEventSupport.filterInput(args))
        args.rejectUnknown()

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val login = PreAuth.run(ctx, preAuth, setOf(relay), timeoutMs)
            return filters.forEach(ctx::requireUserHex) { sync(ctx, relay, it, up, down, syncDeletions, timeoutMs, login.takeIf { preAuth }) }
        }
    }

    private suspend fun sync(
        ctx: Context,
        relay: NormalizedRelayUrl,
        filter: Filter,
        up: Boolean,
        down: Boolean,
        syncDeletions: Boolean,
        timeoutMs: Long,
        /** The `pre_auth` field, or null without `--pre-auth`. */
        login: Map<String, Any?>?,
    ): Int {
        val localEvents = ctx.store.query<Event>(filter)
        val localById = localEvents.associateBy { it.id }
        val localEntries = localEvents.map { IdAndTime(it.createdAt, it.id) }

        val downloaded = AtomicInteger(0)
        val unasked = UnaskedEvents(listOf(filter))
        val haves = AtomicInteger(0)
        val answers = PublishTally()
        val uploads = up && relay in ctx.dialable(setOf(relay))
        if (up && !uploads) Output.warn("${relay.url} gets nothing: it is in your blocked relay list, or outside AMY_LOCAL_ONLY")
        val upload = PublishFanOut(ctx, DEFAULT_STREAM_IN_FLIGHT, timeoutMs, live = false, answers)

        // ── Pass 1: content settle — download needs, upload haves, through quartz's
        // sync (which also walks back past a relay that reconciles only part of its
        // set). No deletion logic, so a plain sync costs exactly what it always did.
        // Anything we deleted is rejected by our own tombstone and stays a "need".
        val result =
            try {
                coroutineScope {
                    // Ids alone, all of them held in localById: no bound, so a relay slow to store
                    // our events doesn't leave the reconcile waiting until it times out.
                    val haveBatches = Channel<List<HexKey>>(Channel.UNLIMITED)
                    val uploader =
                        launch {
                            val events =
                                haveBatches.receiveAsFlow().transform { batch ->
                                    batch.forEach { id -> localById[id]?.let { emit(EventWithJson(it, it.toJson())) } }
                                }
                            upload.run(events, only = setOf(relay)) { setOf(relay) }
                        }
                    try {
                        ctx.client.negentropySync(
                            relay = relay,
                            filter = filter,
                            maxConcurrentReqs = DOWNLOAD_WORKERS,
                            fetchBatch = ID_CHUNK,
                            idleTimeoutMs = timeoutMs,
                            reconcileConcurrency = RECONCILE_CONCURRENCY,
                            localEntries = localEntries,
                            // --up alone uploads and downloads nothing.
                            wantId = if (down) null else NO_DOWNLOADS,
                            onHaveIds = { batch ->
                                if (up) {
                                    haves.addAndGet(batch.size)
                                    if (uploads) haveBatches.send(batch)
                                }
                            },
                        ) { if (unasked.asked(relay, it) && ctx.verifyAndStore(it)) downloaded.incrementAndGet() }
                    } finally {
                        haveBatches.close()
                        uploader.join()
                    }
                }
            } catch (e: NegentropySyncException) {
                val said = e.message ?: "negentropy sync failed"
                // A reconcile a relay refuses is not asked again after a login, so say how to log in first.
                val hint = if (login == null && "auth-required" in said) " (--pre-auth logs in to the relay first)" else ""
                return Output.error("sync_error", said + hint, login.orEmpty())
            }

        unasked.warn()

        // ── Pass 2+: deletion settle. The reusable quartz accessory re-reconciles
        // and resolves only the residual — send our deletions up for what we deleted
        // (bounded by --down), apply the relay's kind-5 down for what it deleted
        // (bounded by --up) — looping until stable. Cheap regardless of database size
        // (see negentropySettleDeletions), and best-effort so it can't fail the sync.
        val deletions =
            if (syncDeletions) {
                ctx.client.negentropySettleDeletions(
                    relay = relay,
                    filter = filter,
                    store = ctx.store,
                    sendUp = down,
                    applyDown = up,
                    batchSize = ID_CHUNK,
                    idleTimeoutMs = timeoutMs,
                    maxRounds = MAX_DELETION_ROUNDS,
                    reconcileConcurrency = RECONCILE_CONCURRENCY,
                )
            } else {
                DeletionSettleResult(0, 0, 0)
            }

        Output.emit(
            mapOf(
                "relay" to relay.url,
                "local_events" to localEvents.size,
                "windows" to result.windows,
                "need" to result.needCount,
                "have" to result.haveCount,
                "downloaded" to downloaded.get(),
                "uploaded" to answers.accepted.get() + answers.duplicates.get(),
                "deletions_sent_up" to deletions.sentUp,
                "deletions_applied_down" to deletions.appliedDown,
                "deletion_rounds" to deletions.rounds,
            ) + (if (up) uploadAnswers(answers, haves.get()) else emptyMap()) + login.orEmpty(),
        )
        return 0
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
