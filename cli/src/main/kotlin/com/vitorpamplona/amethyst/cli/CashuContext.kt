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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.amethyst.cli.commands.cashu.CashuSpendLock
import com.vitorpamplona.amethyst.cli.stores.CashuUnsavedClaims
import com.vitorpamplona.amethyst.cli.stores.FileCashuKeysetCounterStore
import com.vitorpamplona.amethyst.commons.cashu.CashuWalletReader
import com.vitorpamplona.amethyst.commons.cashu.ops.CashuWalletOps
import com.vitorpamplona.amethyst.commons.cashu.ops.CounterSettlement
import com.vitorpamplona.amethyst.commons.cashu.ops.RestoreOutcome
import com.vitorpamplona.amethyst.commons.relayClient.assemblers.cashuInboundNutzapBackfillFilters
import com.vitorpamplona.amethyst.commons.relayClient.assemblers.cashuOwnEventBackfillFilters
import com.vitorpamplona.amethyst.commons.relays.dialableFromOthers
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PagedFetchResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip60Cashu.history.CashuSpendingHistoryEvent
import com.vitorpamplona.quartz.nip60Cashu.mintApi.DeterministicSecretFactory
import com.vitorpamplona.quartz.nip60Cashu.mintApi.OkHttpMintTransport
import com.vitorpamplona.quartz.nip60Cashu.quote.CashuMintQuoteEvent
import com.vitorpamplona.quartz.nip60Cashu.seed.CashuDeterministic
import com.vitorpamplona.quartz.nip60Cashu.token.CashuTokenEvent
import com.vitorpamplona.quartz.nip60Cashu.wallet.CashuWalletEvent
import com.vitorpamplona.quartz.nip61Nutzaps.info.NutzapInfoEvent
import com.vitorpamplona.quartz.nip61Nutzaps.nutzap.NutzapEvent
import com.vitorpamplona.quartz.nip87Ecash.recommendation.MintRecommendationEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import okhttp3.RequestBody
import okio.BufferedSink
import java.util.concurrent.ConcurrentHashMap

/**
 * Cashu (NIP-60 / NIP-61) wiring for the CLI, split out of [Context] — shared
 * wallet code from commons, driven by the CLI's file-backed NUT-13 counter
 * store and the run's [Context.store] snapshot projection. Instantiated
 * lazily by [Context.cashu], so a run that never touches the wallet pays
 * nothing.
 */
class CashuContext(
    private val ctx: Context,
) {
    /** Durable NUT-13 counter store at `<data-dir>/cashu.json`. */
    private val counters by lazy { FileCashuKeysetCounterStore.forFile(ctx.dataDir.cashuFile) }

    /** Claims whose proofs only the wallet's seed may have; read and written under [CashuSpendLock]. */
    val unsaved by lazy { CashuUnsavedClaims(ctx.dataDir.cashuUnsavedFile) }

    /**
     * OkHttp sends a request again when its connection drops, and a mint that had carried out the first
     * then answers "already spent": a lost answer would read as a refusal, and [unsaved] would let go
     * of the claim. A one-shot body is sent once; the failure is reported as what it is.
     */
    private val mintHttp by lazy {
        ctx.okhttp
            .newBuilder()
            .addInterceptor { chain ->
                val request = chain.request()
                val body = request.body
                if (body == null || SIGNING_PATHS.none { request.url.encodedPath.endsWith(it) }) {
                    chain.proceed(request)
                } else {
                    chain.proceed(request.newBuilder().method(request.method, SentOnce(body)).build())
                }
            }.build()
    }

    private class SentOnce(
        private val body: RequestBody,
    ) : RequestBody() {
        override fun contentType() = body.contentType()

        override fun contentLength() = body.contentLength()

        override fun isOneShot() = true

        override fun writeTo(sink: BufferedSink) = body.writeTo(sink)
    }

    @Volatile private var cachedSeed: ByteArray? = null

    /**
     * Decrypt the wallet's NUT-13 seed once per run and cache it. The
     * [DeterministicSecretFactory] thunk reads this synchronously, so any
     * mint/swap op must warm it first (CashuWalletOps' seedWarmer does).
     */
    private suspend fun warmSeed() {
        if (cachedSeed != null) return
        val priv = snapshot().walletEvent?.let { runCatchingCancellable { it.privkey(ctx.signer) }.getOrNull() } ?: return
        cachedSeed = CashuDeterministic.deriveWalletSeed(priv.hexToByteArray())
    }

    /**
     * Wallet operations driven by the exact same `commons` [CashuWalletOps]
     * the Android app uses. Wired to publish on the account's outbox relays,
     * the shared OkHttp instance for mint HTTP, and the file-backed NUT-13
     * counter store.
     */
    fun ops(): CashuWalletOps =
        CashuWalletOps(
            signer = ctx.signer,
            // Amethyst publishes cashu events via sendLiterallyEverywhere
            // (all the user's relays). anyRelays() — outbox + inbox +
            // keypackage — is the CLI's closest analog, so the wallet lands
            // on the same broad relay set the app would use, not just outbox.
            publish = { event -> ctx.publish(event, ctx.anyRelays()) },
            // This process ends with the command, so nothing resends what no relay took. Stored only
            // once one did: a wallet no relay has must not become the one the next command reads.
            publishConfirmed = { event ->
                val ack = ctx.publish(event, ctx.anyRelays(), store = false)
                walletAck = ack
                val taken = ack.isEmpty() || ack.values.any { it.accepted }
                if (taken) ctx.verifyAndStore(event)
                taken
            },
            mintTransport = OkHttpMintTransport { mintHttp },
            secretFactory =
                DeterministicSecretFactory(
                    seedProvider = { cachedSeed },
                    reserveCounters = { keysetId, count -> counters.reserve(keysetId, count) },
                ),
            seedWarmer = { warmSeed() },
            seedForRestore = {
                warmSeed()
                cachedSeed
            },
            peekCashuCounter = { keysetId -> counters.peek(keysetId) },
            reserveCashuCounters = { keysetId, count -> counters.reserve(keysetId, count) },
            isCashuCounterSettled = { keysetId -> counters.isSettled(keysetId) },
            markCashuCounterSettled = { keysetId -> counters.markSettled(keysetId) },
            rememberMint = { mintUrl -> counters.rememberMint(mintUrl) },
            // NIP-61: a nutzap also goes where the recipient's kind:10019 asks for it.
            publishAlsoTo = { event, relays ->
                val mine = ctx.anyRelays()
                val ack = ctx.publish(event, mine + relays.dialableFromOthers(mine))
                nutzap = SentNutzap(event, ack)
            },
        )

    /** A nutzap and which relays took it. [undelivered] when none did, so its recipient can't see it. */
    class SentNutzap(
        val event: Event,
        val ack: Map<NormalizedRelayUrl, PublishResult>,
    ) {
        val undelivered get() = ack.isNotEmpty() && ack.values.none { it.accepted }
    }

    /** The last nutzap this run sent, or null when it sent none. */
    var nutzap: SentNutzap? = null
        private set

    /** What the relays said of the last wallet event ([CashuWalletOps.publishWallet] and the like). */
    var walletAck: Map<NormalizedRelayUrl, PublishResult> = emptyMap()
        private set

    /** Every mint this data dir ever used, whether or not the wallet still lists it or holds anything there. */
    suspend fun knownMints(): Set<String> = counters.knownMints()

    /**
     * Page this account's whole NIP-60/61/87 event set off the relays into the
     * local store, so the next [snapshot] projects a complete wallet rather than
     * whatever happened to be synced.
     *
     * ### Why paging, and why this is opt-in
     *
     * [snapshot] reads the store and nothing else — that is amy's contract, and
     * it is why `cashu balance` is instant and offline-capable. The cost is that
     * the balance is only ever as complete as whatever last filled the store,
     * and nothing in amy fetched the NIP-60 kinds at all: a wallet created on
     * the phone read zero here. So this is a verb (`amy cashu sync`) and a flag
     * (`--sync`), never an implicit round-trip inside a read.
     *
     * It pages rather than issuing one REQ because a relay answers an unbounded
     * REQ with its own cap applied to the newest matching events, and kind:7376
     * history outnumbers the kind:7375 proofs by an order of magnitude on a
     * wallet with any history — so the events that fall off the bottom are the
     * proofs at mints the user hasn't touched lately, and the balance reads low
     * with nothing to indicate it. `drainAllPages` walks each relay on its own
     * `until` cursor to exhaustion, which is the only way to be sure.
     *
     * Split across relay sets exactly like the Android subscription (`CashuWalletEoseManager`): own
     * events from the outbox (where they were published); inbound nutzaps from the NIP-65 read
     * relays, which our kind:10019 advertises unless told otherwise, the DM inbox, and the relays
     * that event names, which another client may have picked.
     */
    suspend fun sync(): Synced {
        val pk = ctx.identity.pubKeyHex
        val outbox = ctx.outboxRelays()
        val advertised = (ctx.latestReplaceable(pk, NutzapInfoEvent.KIND) as? NutzapInfoEvent)?.relays().orEmpty()
        val inbox = ctx.nip65ReadRelays() + ctx.inboxRelays() + advertised
        val answered = ConcurrentHashMap.newKeySet<NormalizedRelayUrl>()

        return coroutineScope {
            val own = async { if (outbox.isEmpty()) emptyList() else ctx.drainAllPages(outbox.associateWith { cashuOwnEventBackfillFilters(pk) }) }
            val nutzaps =
                async {
                    if (inbox.isEmpty()) {
                        emptyList()
                    } else {
                        ctx.drainAllPages(
                            inbox.associateWith { cashuInboundNutzapBackfillFilters(pk) },
                            onRelayResult = { relay, result -> if (result.end == PagedFetchResult.End.DRAINED) answered.add(relay) },
                        )
                    }
                }
            Synced(own.await().size + nutzaps.await().size, inbox, inbox - answered)
        }
    }

    /** What [sync] got: the events delivered, and which [nutzapRelays] did not give all they hold. */
    class Synced(
        val events: Int,
        val nutzapRelays: Set<NormalizedRelayUrl>,
        val unanswered: Set<NormalizedRelayUrl>,
    ) {
        /**
         * The relays without which nobody can say that no nutzap is waiting: any of [advertised],
         * where senders were told to put them, or all of them when nothing is advertised and none answered.
         */
        fun missing(advertised: List<NormalizedRelayUrl>): Set<NormalizedRelayUrl> =
            when {
                advertised.isNotEmpty() -> advertised.filterTo(LinkedHashSet()) { it in unanswered }
                unanswered.size == nutzapRelays.size -> unanswered
                else -> emptySet()
            }
    }

    /**
     * The app's startup settlement (Android's `CashuWalletState.settleCounters`), for a data
     * dir that is used on more than one machine or was set up again: once per keyset, a NUT-09
     * scan moves this install's NUT-13 counter past every slot the mint signed for the wallet's
     * seed, so its first spend isn't refused for re-deriving them. The settled keysets are in
     * `cashu.json`, so a later run pays one `/v1/keys` per mint and no scan. Best-effort per
     * mint; returns what became of each, by mint.
     */
    suspend fun settleCounters(): Map<String, CounterSettlement> {
        val snap = snapshot()
        val mints = (snap.mints + snap.balancesByMint.keys).distinct()
        if (mints.isEmpty()) return emptyMap()
        val existingSecrets =
            snap.tokenEntries
                .flatMap { it.content.proofs }
                .mapTo(HashSet()) { it.secret }
        val ops = ops()
        val outcome = LinkedHashMap<String, CounterSettlement>()
        for (mint in mints) {
            counters.rememberMint(mint)
            runCatchingCancellable { ops.settleCounter(mint, existingSecrets) }
                .onSuccess { settlement -> settlement?.let { outcome[mint] = it } }
                .onFailure { Log.w("CashuContext", "Could not settle the NUT-13 counter at $mint", it) }
        }
        return outcome
    }

    /**
     * Project this account's locally-stored NIP-60/61/87 events into a wallet
     * snapshot via the shared [CashuWalletReader] — the same decrypt +
     * del-rollover + pending-quote logic the Android holder runs. Reads the
     * cache only; commands that need fresh state should [sync] (or
     * [Context.drain]) first.
     */
    suspend fun snapshot(): CashuWalletReader.WalletSnapshot {
        val pk = ctx.identity.pubKeyHex
        // Mirror commons' cashuWalletFilters exactly: authored wallet
        // kinds by authors=[pk], inbound nutzaps by #p — so amy projects the
        // same event set the Android app subscribes to.
        val authored =
            ctx.store.query<Event>(
                Filter(
                    authors = listOf(pk),
                    kinds =
                        listOf(
                            CashuWalletEvent.KIND,
                            CashuTokenEvent.KIND,
                            CashuSpendingHistoryEvent.KIND,
                            CashuMintQuoteEvent.KIND,
                            NutzapInfoEvent.KIND,
                            MintRecommendationEvent.KIND,
                        ),
                ),
            )
        val inboundNutzaps =
            ctx.store.query<Event>(
                Filter(kinds = listOf(NutzapEvent.KIND), tags = mapOf("p" to listOf(pk))),
            )
        return CashuWalletReader(ctx.signer).project(authored + inboundNutzaps)
    }

    /** Warm and return the wallet's NUT-13 seed, or null if no wallet. */
    suspend fun seed(): ByteArray? {
        warmSeed()
        return cachedSeed
    }

    /**
     * NUT-09 restore for one mint, mirroring Android's
     * `CashuWalletState.restoreFromMint`: re-derive proofs from the seed
     * (skipping secrets we already hold), then bump the persisted NUT-13
     * counter past every slot the scan confirmed in use so later mints can't
     * reuse one — the advance rule is the shared
     * [CashuWalletOps.restoreFromMintAdvancingCounter]. Returns null when the
     * wallet has no seed yet.
     *
     * A scan that missed no keyset settles the [unsaved] claims at that mint. Under the spend lock,
     * so a claim another run is making isn't settled by a scan that came before it.
     */
    suspend fun restore(mintUrl: String): RestoreOutcome? = CashuSpendLock.withLock(ctx.dataDir) { restoreLocked(mintUrl) }

    private suspend fun restoreLocked(mintUrl: String): RestoreOutcome? {
        counters.rememberMint(mintUrl)
        val seed = seed() ?: return null
        val existingSecrets =
            snapshot()
                .tokenEntries
                .flatMap { it.content.proofs }
                .mapTo(HashSet()) { it.secret }
        val outcome =
            ops().restoreFromMintAdvancingCounter(mintUrl = mintUrl, seed = seed, startCounter = 0L, existingSecrets = existingSecrets)
        // The scan walked the active keyset from 0, which is what settling it does,
        // unless that walk failed: then the next sync has to try.
        if (outcome.activeKeysetError == null) counters.markSettled(outcome.keysetId)
        if (outcome.unscannedKeysets.isEmpty()) unsaved.restored(mintUrl)
        return outcome
    }

    private companion object {
        /** The requests a mint answers with new signatures, once. */
        val SIGNING_PATHS = listOf("/v1/swap", "/v1/mint/bolt11")
    }
}
