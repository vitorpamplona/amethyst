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
package com.vitorpamplona.amethyst.commons.cashu.ops

import com.vitorpamplona.amethyst.commons.cashu.CashuUnsavedClaim
import com.vitorpamplona.amethyst.commons.cashu.CashuUnsavedClaims
import com.vitorpamplona.amethyst.commons.cashu.NoCashuUnsavedClaimStore
import com.vitorpamplona.amethyst.commons.notices.CashuMeltNotice
import com.vitorpamplona.amethyst.commons.notices.CashuMeltOutcome
import com.vitorpamplona.amethyst.commons.notices.NutzapNotice
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip60Cashu.bdhke.Bdhke
import com.vitorpamplona.quartz.nip60Cashu.history.CashuSpendingHistoryEvent
import com.vitorpamplona.quartz.nip60Cashu.history.SpendingDirection
import com.vitorpamplona.quartz.nip60Cashu.history.TokenReference
import com.vitorpamplona.quartz.nip60Cashu.mintApi.CashuMintOperations
import com.vitorpamplona.quartz.nip60Cashu.mintApi.DleqProofDto
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MeltQuoteBolt11ResponseDto
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpClient
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpException
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpTransport
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintProtocolException
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintQuoteBolt11ResponseDto
import com.vitorpamplona.quartz.nip60Cashu.mintApi.ProofState
import com.vitorpamplona.quartz.nip60Cashu.mintApi.RandomSecretFactory
import com.vitorpamplona.quartz.nip60Cashu.mintApi.SecretFactory
import com.vitorpamplona.quartz.nip60Cashu.mintApi.SwapFeeExceedsInputsException
import com.vitorpamplona.quartz.nip60Cashu.mintApi.SwapResult
import com.vitorpamplona.quartz.nip60Cashu.mintApi.splitAmountIntoDenominations
import com.vitorpamplona.quartz.nip60Cashu.p2pk.P2PK
import com.vitorpamplona.quartz.nip60Cashu.p2pk.P2PKUnredeemableException
import com.vitorpamplona.quartz.nip60Cashu.p2pk.firstUnsignableP2pkLock
import com.vitorpamplona.quartz.nip60Cashu.quote.CashuMintQuoteEvent
import com.vitorpamplona.quartz.nip60Cashu.token.CashuProof
import com.vitorpamplona.quartz.nip60Cashu.token.CashuTokenEvent
import com.vitorpamplona.quartz.nip60Cashu.token.TokenContent
import com.vitorpamplona.quartz.nip60Cashu.token.V4Encoder
import com.vitorpamplona.quartz.nip60Cashu.wallet.CashuWalletEvent
import com.vitorpamplona.quartz.nip61Nutzaps.info.NutzapInfoEvent
import com.vitorpamplona.quartz.nip61Nutzaps.info.tags.NutzapMintTag
import com.vitorpamplona.quartz.nip61Nutzaps.nutzap.NutzapEvent
import com.vitorpamplona.quartz.nip61Nutzaps.redemption.notifySender
import com.vitorpamplona.quartz.nip87Ecash.cashu.CashuMintEvent
import com.vitorpamplona.quartz.nip87Ecash.recommendation.MintRecommendationEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.Secp256k1InstanceKotlin
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.concurrent.ConcurrentMap
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.coroutines.cancellation.CancellationException

/**
 * Wallet-level operations that combine the [CashuMintOperations] HTTP layer
 * with Nostr event publishing (kind 7375 / 7376 / 7374 / 17375 / 10019 /
 * deletion-5).
 *
 * Stateless w.r.t. wallet contents — each call receives the current state
 * from `CashuWalletState`. Signing and broadcast are abstracted behind the
 * [signer] + [publish] callbacks so the ops layer can be unit-tested without
 * a full [com.vitorpamplona.amethyst.commons.model.Account] graph.
 *
 * Per-mint [CashuMintOperations] instances are cached so repeated calls
 * against the same mint reuse the same `MintHttpClient` and avoid re-
 * instantiating the JSON serializer per request.
 */
class CashuWalletOps(
    private val signer: NostrSigner,
    private val publish: suspend (Event) -> Unit,
    /** How mint requests go out (OkHttp on Android and the JVM, picking Tor or a proxy per URL). */
    private val mintTransport: MintHttpTransport,
    /**
     * NUT-13 secret strategy. Defaults to random for backwards
     * compatibility with tests that don't carry a seed. The wallet state
     * supplies a [DeterministicSecretFactory] in production so kind:7375
     * loss is recoverable via NUT-09 /v1/restore.
     */
    private val secretFactory: SecretFactory = RandomSecretFactory,
    /**
     * Suspend callback that ensures the NUT-13 seed is materialised in
     * the caller's cache before any blinding op runs. The factory above
     * reads that cache synchronously — without warming first, a fresh
     * wallet falls back to random secrets for its very first mint.
     * Default is a no-op for tests / random-only callers.
     */
    private val seedWarmer: suspend () -> Unit = {},
    /**
     * Returns the wallet's NUT-13 seed bytes, or null if the wallet
     * isn't ready (kind:17375 not decrypted yet). Used by the
     * "quote already issued" recovery path in [completeMintFromLightning]
     * to re-derive the blinded outputs the mint has already signed, and
     * by every NUT-09 scan that moves a counter past signed slots.
     * Default returns null — recovery is then skipped and the original
     * mint error propagates.
     */
    private val seedForRestore: suspend () -> ByteArray? = { null },
    /**
     * Inspect the next NUT-13 counter for a keyset without advancing
     * it. Used to rewind the restore window in [completeMintFromLightning]
     * recovery. Default is 0 (no persistent counter store).
     */
    private val peekCashuCounter: suspend (keysetId: String) -> Long = { 0L },
    /**
     * Atomically reserve [count] consecutive NUT-13 counters and
     * return the first reserved index. Used by the recovery path to
     * advance past slots the mint confirmed in use. Default is a
     * no-op for tests / random-only callers.
     */
    private val reserveCashuCounters: suspend (keysetId: String, count: Int) -> Long = { _, _ -> 0L },
    /**
     * Receives the plaintext of every kind:7375 this wallet signs, keyed by the event's id,
     * before it is published. Relays echo the event straight back and the wallet would
     * otherwise ask the signer to decrypt its own content: one more prompt per event on Amber
     * or a bunker, arriving while the spend's own prompts are still open.
     */
    private val onTokenBuilt: (HexKey, TokenContent) -> Unit = { _, _ -> },
    /**
     * Whether this install already aligned its NUT-13 counter for a keyset
     * with the mint, and the call that records it did: see [settleCounter].
     * The defaults answer "never", so a host that wires them only pays for
     * a settlement it asks for.
     */
    private val isCashuCounterSettled: suspend (keysetId: String) -> Boolean = { false },
    private val markCashuCounterSettled: suspend (keysetId: String) -> Unit = {},
    /**
     * Records that this wallet asked [mintUrl] to sign outputs: called before every swap, melt,
     * mint and redeem. "Recover from seed" asks every mint recorded here, and a spend whose
     * change could not be published leaves proofs only at the mint, where the wallet then
     * holds nothing. The host makes repeats cheap; the default records nothing.
     */
    private val rememberMint: suspend (mintUrl: String) -> Unit = {},
    /**
     * Publishes an event where [publish] does and also to the relays the recipient of a nutzap
     * reads them from, which may be none of ours (NIP-61). The host leaves out the ones that name
     * a machine on the recipient's own network.
     */
    private val publishAlsoTo: suspend (Event, List<NormalizedRelayUrl>) -> Unit = { event, _ -> publish(event) },
    /**
     * Publishes a wallet definition (kind:17375, kind:10019 or their deletion) and says whether it
     * is safe to build on: false stops the edit with a [WalletNotPublishedException]. A host that
     * can end before a relay took the event waits for that. The default is for one that keeps the
     * event itself and goes on sending it, as the app does (its cache, its on-disk backup, the pool).
     */
    private val publishConfirmed: suspend (Event) -> Boolean = {
        publish(it)
        true
    },
    /** What a mint may have signed that is not saved: noted by every operation here that has a mint sign. */
    val unsaved: CashuUnsavedClaims = CashuUnsavedClaims(NoCashuUnsavedClaimStore),
) {
    private val notingTransport = unsaved.noting(mintTransport)

    private val opsCache = ConcurrentMap<String, CashuMintOperations>()

    private fun ops(mintUrl: String): CashuMintOperations =
        opsCache.getOrPut(mintUrl.trimEnd('/')) {
            // userConfigured: these are the mints of the user's own NIP-60 wallet,
            // added deliberately, so a self-hosted mint on the LAN stays usable.
            CashuMintOperations(MintHttpClient(mintUrl, userConfigured = true, transport = notingTransport), secretFactory)
        }

    /**
     * Publish kind:17375 + kind:10019 in one go.
     *
     * The same `mints` list and P2PK key feed both events so that any other
     * client receiving a nutzap to this user will know which mints they
     * accept and which P2PK pubkey to lock against. If [p2pkPrivkeyHex] is
     * null, a fresh key is generated.
     *
     * The kind:17375 goes first: it holds the only copy of the key, so a key it did not
     * publish is never advertised. [currentWallet] and [currentInfo] are the versions these
     * replace, null when there is none; see [dateOver].
     *
     * Returns the generated/used P2PK private key so the caller can persist it
     * across the wallet save flow.
     */
    suspend fun publishWalletEvents(
        mints: List<String>,
        p2pkPrivkeyHex: String?,
        nutzapRelays: List<NormalizedRelayUrl>,
        currentWallet: CashuWalletEvent?,
        currentInfo: NutzapInfoEvent?,
    ): CreatedWallet {
        val priv = (p2pkPrivkeyHex?.takeIf { it.isNotBlank() } ?: Bdhke.randomScalar().toHexKey())
        val walletEvent = publishWallet(mints, priv, currentWallet)
        val nutzapInfoEvent = publishNutzapInfo(mints, priv, nutzapRelays, currentInfo)

        return CreatedWallet(
            walletEvent = walletEvent,
            nutzapInfo = nutzapInfoEvent,
            p2pkPrivkeyHex = priv,
            p2pkPubkeyHex = Secp256k1InstanceKotlin.compressedPubKeyFor(priv.hexToByteArray()).toHexKey(),
        )
    }

    /**
     * The date of what replaces [current]: after it, even when another device's clock put it ahead
     * of ours. Relays and caches keep the newest version, so one dated "now" would be dropped, and
     * with it the only copy of a new key.
     */
    private fun dateOver(current: Event?): Long = maxOf(TimeUtils.now(), (current?.createdAt ?: 0L) + 1)

    private suspend fun publishOrThrow(event: Event) {
        if (!publishConfirmed(event)) throw WalletNotPublishedException(event)
    }

    /**
     * Publishes only the kind:17375, over [current]: the wallet's [mints] and its key. For a wallet that does
     * not take nutzaps, which a new kind:10019 would start advertising again.
     */
    suspend fun publishWallet(
        mints: List<String>,
        p2pkPrivkeyHex: String,
        current: CashuWalletEvent?,
    ): CashuWalletEvent {
        require(mints.isNotEmpty()) { "Wallet must have at least one mint" }
        // Checked before anything is published: a wallet whose key is unusable can't be spent from.
        val _ = Secp256k1InstanceKotlin.compressedPubKeyFor(p2pkPrivkeyHex.hexToByteArray())
        val walletEvent = signer.sign(CashuWalletEvent.build(mints, p2pkPrivkeyHex, signer, createdAt = dateOver(current)))
        publishOrThrow(walletEvent)
        return walletEvent
    }

    /** Publishes only the kind:10019, over [current]: nutzaps are accepted at [mints], locked to the wallet's key, sent to [nutzapRelays]. */
    suspend fun publishNutzapInfo(
        mints: List<String>,
        p2pkPrivkeyHex: String,
        nutzapRelays: List<NormalizedRelayUrl>,
        current: NutzapInfoEvent?,
    ): NutzapInfoEvent {
        // Populate `relay` tags so senders know where to publish nutzaps.
        // Per NIP-61 these are the relays where the recipient reads incoming
        // token events, so callers pass our inbox-side relays here (NIP-65
        // outbox model). Without them, senders fall back to NIP-65 and may
        // publish where we don't subscribe for inbound nutzaps.
        val nutzapInfoTemplate =
            NutzapInfoEvent.build(
                mints = mints.map { NutzapMintTag(it, listOf("sat")) },
                relays = nutzapRelays,
                p2pkPubkey = Secp256k1InstanceKotlin.compressedPubKeyFor(p2pkPrivkeyHex.hexToByteArray()).toHexKey(),
                createdAt = dateOver(current),
            )
        val nutzapInfoEvent = signer.sign(nutzapInfoTemplate)
        publishOrThrow(nutzapInfoEvent)
        return nutzapInfoEvent
    }

    /**
     * Stop advertising that this user accepts NIP-61 nutzaps.
     *
     * Two steps, in order:
     *   1. Replace kind:10019 with an EMPTY version (no mints / relays / P2PK
     *      pubkey). Replaceable-event replacement is honored by every relay,
     *      so even relays that ignore NIP-09 will stop senders — a reader's
     *      nutzap funding resolves against the recipient's kind:10019 and
     *      bails when it has no shared mint or no P2PK pubkey. This is the
     *      durable signal.
     *   2. NIP-09 delete the now-empty kind:10019 by its address coordinate
     *      (DeletionRequestEvent.build adds the `a` tag automatically because the
     *      event is replaceable) so relays that DO honor deletions drop it
     *      entirely. Deletions are optional on Nostr, which is why step 1
     *      runs first as the fallback.
     *
     * Leaves the kind:17375 wallet and the user's proofs untouched — only the
     * inbound-nutzap advertisement goes away; the wallet still sends and holds
     * ecash. Use [deleteWallet] for a full teardown.
     *
     * [current] is the version to withdraw. The deletion is dated no earlier than the empty one:
     * an `a` tag deletes only what is at least as old as itself.
     */
    suspend fun stopNutzaps(current: NutzapInfoEvent?) {
        val emptyTemplate = NutzapInfoEvent.buildEmpty(dateOver(current))
        val emptyEvent = signer.sign(emptyTemplate)
        publishOrThrow(emptyEvent)

        val delTemplate = DeletionRequestEvent.build(listOf(emptyEvent), maxOf(TimeUtils.now(), emptyEvent.createdAt))
        val delEvent = signer.sign(delTemplate)
        publish(delEvent)
    }

    /**
     * Delete the NIP-60 Cashu wallet entirely.
     *
     * First withdraws the nutzap advertisement via [stopNutzaps] (empty
     * kind:10019 + its NIP-09 delete) — a wallet-less user must not keep
     * advertising a receiving address it can no longer redeem against — then
     * NIP-09 deletes the kind:17375 wallet definition itself.
     *
     * Does NOT delete the kind:7375 token events: that ecash still exists at
     * the mint. The caller's UI must warn that any balance left in the wallet,
     * and any inbound nutzaps locked to the discarded P2PK key that haven't
     * been redeemed yet, may become unrecoverable once the key is gone.
     */
    suspend fun deleteWallet(
        walletEvent: CashuWalletEvent,
        currentInfo: NutzapInfoEvent?,
    ) {
        stopNutzaps(currentInfo)

        val delTemplate = DeletionRequestEvent.build(listOf(walletEvent), maxOf(TimeUtils.now(), walletEvent.createdAt))
        val delEvent = signer.sign(delTemplate)
        publishOrThrow(delEvent)
    }

    /**
     * Mint phase 1: ask the mint for a bolt11 invoice and persist the quote
     * id as a kind:7374 event so we can resume on next launch.
     */
    suspend fun startMintFromLightning(
        mintUrl: String,
        amountSats: Long,
    ): MintQuoteStarted {
        // NUT-20: generate a fresh per-quote keypair, bind the mint quote
        // to it, and persist the privkey inside the encrypted kind:7374
        // so the resume-on-next-launch path can sign the matching mint
        // request later. Mints that don't support NUT-20 ignore the
        // pubkey field (per spec), so always-on is safe.
        val signingPriv = Bdhke.randomScalar()
        val signingPub = Secp256k1InstanceKotlin.compressedPubKeyFor(signingPriv).toHexKey()
        val response = ops(mintUrl).requestMintQuote(amountSats, signingPubkey = signingPub)
        val quoteTemplate =
            CashuMintQuoteEvent.build(
                quoteId = response.quote,
                mintUrl = mintUrl,
                signer = signer,
                signingPrivkey = signingPriv.toHexKey(),
            )
        val quoteEvent = signer.sign(quoteTemplate)
        publish(quoteEvent)
        return MintQuoteStarted(
            quoteEvent = quoteEvent,
            mintQuote = response,
            invoice = response.request,
        )
    }

    /** An invoice of [amountSats] from [mintUrl] that nobody will pay: what quoting a move between mints needs. Publishes nothing. */
    suspend fun quoteOnlyInvoice(
        mintUrl: String,
        amountSats: Long,
    ): String = ops(mintUrl).requestMintQuote(amountSats).request

    /** Poll the mint to check whether a quote has been paid. */
    suspend fun checkMintQuote(
        mintUrl: String,
        quoteId: String,
    ): MintQuoteBolt11ResponseDto = ops(mintUrl).mintQuoteStatus(quoteId)

    /**
     * User-initiated abandonment of a pending mint quote.
     *
     * NIP-09 deletes the kind:7374 so the quote no longer shows in the
     * pending banner. We do NOT call the mint to cancel — bolt11 invoices
     * just expire on their own, and a fresh quote is cheap if the user
     * changes their mind.
     *
     * No-op if the invoice was already paid: by the time the mint issues
     * proofs and completeMintFromLightning runs, the same NIP-09 delete is
     * fired anyway; running it twice on a missing event is harmless.
     */
    suspend fun cancelMintQuote(quoteEvent: CashuMintQuoteEvent) {
        val delTemplate = DeletionRequestEvent.build(listOf(quoteEvent))
        val delEvent = signer.sign(delTemplate)
        publish(delEvent)
    }

    /**
     * Mint phase 2: after the user paid the invoice, exchange the quote for
     * proofs, publish them as kind:7375, log kind:7376, and delete kind:7374.
     *
     * When the mint reports "quote already issued", it means a prior
     * attempt's `/v1/mint/bolt11` succeeded at the mint but we failed to
     * publish the resulting kind:7375 locally (signer dialog dismissed,
     * transient network error, app killed). The mint considers the quote
     * consumed and won't re-issue; new blinded outputs are rejected too
     * because the quote-budget is spent. NUT-09 restore is the documented
     * recovery path: re-derive the deterministic blinded outputs from the
     * seed, ask the mint which it has signed, unblind those into proofs.
     * The end state matches what we'd have published if the first attempt
     * hadn't crashed.
     *
     * A mint that refuses the outputs of the request instead ([withFreshOutputs])
     * signed them for another install: the request is repeated once on slots
     * nobody used, and this quote is issued normally. A refusal that survives
     * that is the caller's to report; it is never read as "issued" here, since
     * an output signed before says nothing about a quote whose outputs were
     * derived after the counter moved. An issued quote can come back as one of
     * those: when the answer to a mint request is lost, the HTTP client may send
     * the same request again, and Nutshell then refuses its outputs, signed a
     * moment ago for this very quote, before it looks at the quote. The retry on
     * fresh slots then gets "quote already issued", and the recovery below runs
     * (seen by cli/tests/cashu/cashu-mints-headless.sh, `faults-crashed-mint`).
     */
    suspend fun completeMintFromLightning(
        mintUrl: String,
        quoteEvent: CashuMintQuoteEvent,
        amountSats: Long,
    ): MintCompleted = unsaved.track { mintFromLightning(mintUrl, quoteEvent, amountSats) }

    private suspend fun mintFromLightning(
        mintUrl: String,
        quoteEvent: CashuMintQuoteEvent,
        amountSats: Long,
    ): MintCompleted {
        seedWarmer()
        unsaved.stake(quoteEvent.id, CashuUnsavedClaim(normalizeMintUrl(mintUrl), amountSats, "mint_quote"))
        // NUT-20: pull both the quote id and the persisted signing privkey
        // out of the kind:7374 in one decrypt. Legacy quote events stored
        // only the quote id (string), so signingPrivkey is null in that
        // case and we skip the signature — mints that need it will
        // reject, but old quotes opened pre-NUT-20 wouldn't have had a
        // pubkey on them anyway, so the mint should accept.
        val decryptedQuote = quoteEvent.decrypt(signer)
        val tokenContent =
            try {
                withFreshOutputs(mintUrl, alsoRefusesOutputs = { it.isCdkMintOutputRefusal() }) {
                    it.mintProofs(
                        quote = decryptedQuote.quoteId,
                        amountSats = amountSats,
                        signingPrivkey = decryptedQuote.p2pkPriv,
                    )
                }.toTokenContent(mintUrl)
            } catch (e: MintHttpException) {
                if (isQuoteAlreadyIssuedError(e)) {
                    // Mint already issued for this quote on a prior crashed
                    // attempt. Recover via NUT-09 instead of bailing.
                    recoverPreviouslyIssuedProofs(mintUrl, amountSats)
                        ?: throw MintProtocolException(
                            "Mint already issued for this quote, but seed-based restore found no recoverable proofs",
                        )
                } else {
                    throw e
                }
            }

        val tokenEvent = signToken(tokenContent)
        publish(tokenEvent)

        val historyTemplate =
            CashuSpendingHistoryEvent.build(
                direction = SpendingDirection.IN,
                amount = amountSats,
                tokenReferences =
                    listOf(
                        TokenReference(
                            eventId = tokenEvent.id,
                            relay = null,
                            marker = TokenReference.MARKER_CREATED,
                        ),
                    ),
                signer = signer,
            )
        val historyEvent = signer.sign(historyTemplate)
        publish(historyEvent)

        // NIP-09 delete the now-fulfilled quote event.
        val delTemplate = DeletionRequestEvent.build(listOf(quoteEvent))
        val delEvent = signer.sign(delTemplate)
        publish(delEvent)

        return MintCompleted(
            tokenEvent = tokenEvent,
            historyEvent = historyEvent,
            mintedAmount = amountSats,
        )
    }

    /**
     * NUT-09 fallback for the "quote already issued" mint response —
     * re-derives the deterministic blinded
     * outputs from the seed and asks the mint which it has signed.
     *
     * Scope is intentionally narrow: the prior `/v1/mint/bolt11` call
     * reserved exactly `splitAmounts(amountSats).size` counters and
     * signed one output per slot, so we restrict the restore to
     *   - those amount denominations (skips the ~63-denom fan-out that
     *     would push request size past the mint's 1000-item cap), and
     *   - one batch starting at `peekCashuCounter - DEFAULT_RESTORE_SCAN_BACK`
     *     (the wallet reserved the counters before the failed call, so
     *     the relevant slots sit just below the current high-water mark).
     *
     * Returns null when there's no seed yet (kind:17375 not decrypted)
     * or when the restore turns up no unspent proofs — caller surfaces
     * the failure to the user.
     */
    private suspend fun recoverPreviouslyIssuedProofs(
        mintUrl: String,
        amountSats: Long,
    ): TokenContent? {
        val seed = seedForRestore() ?: return null
        val mintOps = ops(mintUrl)
        val keysetId = mintOps.activeKeyset().id
        val counterBefore = peekCashuCounter(keysetId)
        val startCounter = (counterBefore - DEFAULT_RESTORE_SCAN_BACK).coerceAtLeast(0L)
        // splitAmountIntoDenominations is what the mint flow itself used
        // to decide which amounts to ask /v1/mint/bolt11 for, so the
        // signatures the mint has correspond to exactly these denoms.
        val expectedDenoms = splitAmountIntoDenominations(amountSats).distinct()
        // One batch of DEFAULT_RESTORE_SCAN_BACK counters across just the
        // expected denoms is enough — the proofs we're looking for sit in
        // a contiguous window of `expectedDenoms.size` counters at the top
        // of [startCounter, counterBefore).
        val restoreResult =
            mintOps.restore(
                seed = seed,
                keysetId = keysetId,
                startCounter = startCounter,
                batchSize = DEFAULT_RESTORE_SCAN_BACK.toInt(),
                emptyBatchesToStop = 1,
                amounts = expectedDenoms,
            )
        if (restoreResult.proofs.isEmpty()) return null
        val states = mintOps.checkStates(restoreResult.proofs.map { it.proof })
        val unspent =
            restoreResult.proofs
                .filter { states[it.proof.secret] == ProofState.UNSPENT }
                .map { it.proof }
        if (unspent.isEmpty()) return null
        // Bump the persisted counter past the highest slot we just confirmed
        // in use so the next mint/swap doesn't reuse one of these secrets.
        advanceCounterTo(keysetId, restoreResult.nextCounterAfterScan)
        Log.i("CashuWallet") {
            "Recovered ${unspent.size} proof(s) (${unspent.sumOf { it.amount }} sat) via NUT-09 after mint reported quote already issued for $mintUrl"
        }
        return TokenContent(mint = mintUrl, proofs = unspent)
    }

    /**
     * Whether the mint answered that this quote was issued already: NUT-00
     * 20002, nutshell's and cdk's code for it, and 10002, "the lightning invoice
     * is paid", which some mints answer instead. Without a code, the text.
     *
     * Deliberately not "outputs already signed": that is the mint refusing
     * the outputs of the request ([withFreshOutputs] handles it), which after
     * the retry means another install signed those slots. Recovering the
     * quote's proofs then would hand back that install's proofs and delete a
     * quote the user paid for. Nutshell before the NUT-00 renumbering answered
     * that refusal with 10002 too, so a 10002 that says "signed" is one.
     */
    private fun isQuoteAlreadyIssuedError(e: MintHttpException): Boolean {
        if (e.refusesSignedOutputs()) return false
        if (e.code == 20002 || e.code == 10002) return true
        val detail = e.detail?.lowercase().orEmpty()
        return "already issued" in detail || "already minted" in detail
    }

    /**
     * Moves the persisted counter of [keysetId] up to [nextCounter], never down.
     * Reserves the difference, so the move is one durable write.
     */
    private suspend fun advanceCounterTo(
        keysetId: String,
        nextCounter: Long,
    ) {
        val delta = (nextCounter - peekCashuCounter(keysetId)).coerceAtLeast(0L)
        if (delta > 0) {
            val _ = reserveCashuCounters(keysetId, delta.toInt())
        }
    }

    /**
     * [request] against the mint, made once more with other outputs when the
     * mint refuses the first ones for being outputs it signed before.
     *
     * NUT-13 derives every secret from the wallet's seed and a counter that is
     * stored per install. A reinstall, or a second device, starts that counter
     * at 0 and blinds the very outputs the mint signed for the first: swaps,
     * melts with change, mints and nutzap redeems all create outputs, so every
     * one of them is refused (`Duplicate outputs`, `Blinded Message is already
     * signed`). The mint refuses the request whole, signing nothing and
     * spending no input, so the inputs are still ours to spend: the counter is
     * moved past every slot the mint has signed (NUT-09, [skipSignedSlots])
     * and the request is repeated on slots nobody used.
     *
     * Once. A refusal that survives it is the caller's to report.
     */
    private suspend fun <T> withFreshOutputs(
        mintUrl: String,
        /** Another answer that, at this endpoint, can only be the mint refusing the outputs. */
        alsoRefusesOutputs: (MintHttpException) -> Boolean = { false },
        request: suspend (CashuMintOperations) -> T,
    ): T {
        // Before the request: once the mint signs, the outputs exist only there until they
        // are published, and recovering them needs the mint on the list. Best-effort: a
        // store that can't write must not stop the payment.
        runCatchingCancellable { rememberMint(mintUrl) }
            .onFailure { Log.w("CashuWalletOps", "Could not record $mintUrl among the mints this wallet used", it) }
        val mintOps = ops(mintUrl)
        val refusal =
            try {
                return request(mintOps)
            } catch (e: MintHttpException) {
                if (!e.refusesSignedOutputs() && !alsoRefusesOutputs(e)) throw e
                e
            }
        Log.w("CashuWalletOps", "Mint $mintUrl refused outputs it signed before; moving the NUT-13 counter past them and retrying once", refusal)
        if (!skipSignedSlots(mintUrl, mintOps)) throw refusal
        return request(mintOps)
    }

    /**
     * NUT-09 scan of the mint's active keyset from [REUSED_OUTPUT_SCAN_BACK] slots
     * below the persisted counter, which moves that counter past the highest
     * slot the scan found signed. The refused request has already advanced the
     * counter past its own slots, so they are inside the window, and the scan
     * runs on until the mint answers three empty batches, however far ahead
     * the other install got.
     *
     * False when there is nothing to scan with (no seed, the mint has no
     * `/v1/restore`, or it failed): the counter stays where it is, and the
     * caller reports the refusal it already has. The signatures the mint
     * returns belong to the install that minted them and are dropped.
     */
    private suspend fun skipSignedSlots(
        mintUrl: String,
        mintOps: CashuMintOperations,
    ): Boolean {
        val seed = seedForRestore() ?: return false
        val keysetId = mintOps.activeKeyset().id
        val startCounter = (peekCashuCounter(keysetId) - REUSED_OUTPUT_SCAN_BACK).coerceAtLeast(0L)
        val scanned =
            runCatchingCancellable { mintOps.restore(seed = seed, keysetId = keysetId, startCounter = startCounter) }
                .onFailure { Log.w("CashuWalletOps", "NUT-09 scan of keyset $keysetId at $mintUrl failed", it) }
                .getOrNull() ?: return false
        val counterBefore = peekCashuCounter(keysetId)
        advanceCounterTo(keysetId, scanned.nextCounterAfterScan)
        Log.i("CashuWalletOps") { "NUT-13 counter for $keysetId at $mintUrl moved from $counterBefore past slot ${scanned.nextCounterAfterScan - 1}" }
        return true
    }

    /**
     * Phase 1 of melt — ask the mint how much an invoice will cost and what
     * its fee_reserve is. Pure read; no state mutation. UI shows the quote to
     * the user; they confirm; the wallet calls [meltToLightning] with the
     * same quote to actually pay.
     */
    suspend fun requestMeltQuote(
        mintUrl: String,
        invoice: String,
    ): MeltQuoteBolt11ResponseDto = ops(mintUrl).requestMeltQuote(invoice)

    /**
     * Phase 2 of melt — pay the invoice using the agreed-upon [quote].
     * Spends [available] token events: picks the smallest subset whose total
     * covers `amount + fee_reserve` (greedy by total amount descending). Any
     * leftover change comes back as proofs in a fresh kind:7375.
     */
    suspend fun meltToLightning(
        mintUrl: String,
        quote: MeltQuoteBolt11ResponseDto,
        available: List<TokenEntry>,
    ): MeltCompleted =
        unsaved.track {
            try {
                melt(mintUrl, quote, available)
            } catch (e: MeltUnconfirmedException) {
                // Should it be paid after all, the refund of the fee reserve is only at the mint.
                unsaved.leaves(e.failure.unrecordedSats.takeIf { it > 0L } ?: quote.feeReserve)
                throw e
            }
        }

    private suspend fun melt(
        mintUrl: String,
        quote: MeltQuoteBolt11ResponseDto,
        available: List<TokenEntry>,
    ): MeltCompleted {
        seedWarmer()
        if (available.isEmpty()) throw MeltNotPaidException(CashuMeltNotice.CannotFund(heldSats = 0L, neededSats = quote.amount + quote.feeReserve))

        val ops = ops(mintUrl)
        val required = quote.amount + quote.feeReserve
        // The melt mints its inputs on the active keyset (via the swap-down
        // below) and the mint then charges a NUT-02 input fee on them on top
        // of amount + fee_reserve. Reserve it up front so neither proof
        // selection nor the swap-down leaves the melt short — otherwise
        // meltProofs throws "Inputs total X < required Y" the moment the
        // active keyset charges a per-input fee (e.g. mint.coinos.io).
        val target = required + ops.activeKeysetInputFeeFor(required)

        val (selected, _) = selectProofsCovering(available, target)
        val spendingProofs = selected.flatMap { it.content.proofs }
        val total = spendingProofs.sumOf { it.amount }
        if (total < target) {
            // Nothing has reached the mint yet — no swap, no melt — so the wallet
            // is untouched and the caller may retry the payment elsewhere.
            throw MeltNotPaidException(CashuMeltNotice.CannotFund(heldSats = total, neededSats = target))
        }

        unsaved.stake(claimId(spendingProofs), CashuUnsavedClaim(normalizeMintUrl(mintUrl), total, "melt"))

        // If the selected proofs overshoot, swap them down to (target) first.
        var inputs = spendingProofs
        var prePaidChangeEvent: CashuTokenEvent? = null
        var prePaidChangeAmount = 0L
        var spentViaPreSwap = false
        if (total > target) {
            val swap = withFreshOutputs(mintUrl) { it.swap(spendingProofs, targetSplit = target) }
            inputs = swap.send
            spentViaPreSwap = true
            // The keep-side from the pre-swap is the "extra change" we
            // didn't burn into the melt — publish it now so a crashed
            // melt doesn't lose those proofs.
            //
            // The swap already consumed the source proofs: a denied sign or a failed
            // publish here would strand both swap sides in this stack frame. Nothing has
            // melted yet, so the salvage re-publishes keep and send alike as fresh change.
            try {
                prePaidChangeEvent =
                    if (swap.keep.isNotEmpty()) {
                        val content = TokenContent(mint = mintUrl, proofs = swap.keep, del = selected.map { it.event.id })
                        signToken(content).also { publish(it) }
                    } else {
                        null
                    }
                prePaidChangeAmount = swap.keep.sumOf { it.amount }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val salvage =
                    salvageAbortedSpend(
                        mintUrl = mintUrl,
                        selected = selected,
                        pendingChange = swap.keep + swap.send,
                        alreadyPublishedChangeEvents = emptyList(),
                        alreadyPublishedChangeSats = 0L,
                        deleteAlreadyPublished = false,
                        historyAmount = null,
                    )
                throw MeltAbortedException(abortedNotice(salvage), e)
            }
        }

        // A refusal strands the send-side proofs when the pre-swap ran (its `del` already
        // hid the sources), so the failure goes through [meltRefusalOutcome].
        val meltResult =
            try {
                withFreshOutputs(mintUrl) { it.meltProofs(quote, inputs) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw meltRefusalOutcome(
                    mintUrl = mintUrl,
                    ops = ops,
                    selected = selected,
                    inputs = inputs,
                    spentViaPreSwap = spentViaPreSwap,
                    prePaidChangeEvent = prePaidChangeEvent,
                    prePaidChangeAmount = prePaidChangeAmount,
                    cause = e,
                )
            }

        // The invoice is paid from here on: every remaining step runs inside this try, and
        // the catch salvages whatever a denied sign or a failed publish would strand.
        var finalChangeEvent: CashuTokenEvent? = null
        var deleteEvent: DeletionRequestEvent? = null
        try {
            // The change event carries only the mint's NUT-08 refund of the unused fee
            // reserve, less whatever fee it consumed — not the pre-swap keep side, which is
            // already published and unspent. Its `del` must name the spent sources only:
            // hiding the keep event drops unspent proofs from the wallet view.
            finalChangeEvent =
                if (meltResult.changeProofs.isNotEmpty()) {
                    val delIds = selected.map { it.event.id }
                    val content = TokenContent(mint = mintUrl, proofs = meltResult.changeProofs, del = delIds)
                    signToken(content).also { publish(it) }
                } else {
                    null
                }

            // NIP-09 delete the spent source token events only: the keep and change
            // events hold unspent proofs. Per spec, also need k=7375 tag, which
            // DeletionRequestEvent.build adds automatically from the source event kind.
            deleteEvent =
                DeletionRequestEvent
                    .build(selected.map { it.event })
                    .let { delTemplate -> signer.sign(delTemplate).also { publish(it) } }

            val historyTemplate =
                CashuSpendingHistoryEvent.build(
                    direction = SpendingDirection.OUT,
                    amount = quote.amount,
                    tokenReferences =
                        buildList {
                            selected.forEach {
                                add(TokenReference(it.event.id, null, TokenReference.MARKER_DESTROYED))
                            }
                            prePaidChangeEvent?.let { add(TokenReference(it.id, null, TokenReference.MARKER_CREATED)) }
                            finalChangeEvent?.let { add(TokenReference(it.id, null, TokenReference.MARKER_CREATED)) }
                        },
                    signer = signer,
                )
            val historyEvent = signer.sign(historyTemplate)
            publish(historyEvent)

            return MeltCompleted(
                preimage = meltResult.preimage,
                paidAmount = quote.amount,
                // Fee = proofs we spent − change we got back (both the pre-paid
                // swap keep and the melt's own change) − the invoice amount. The
                // pre-paid keep was split off before the melt and never burned,
                // so it must not be counted as a fee.
                fees = total - prePaidChangeAmount - meltResult.changeProofs.sumOf { it.amount } - quote.amount,
                historyEvent = historyEvent,
                deleteEvent = checkNotNull(deleteEvent),
                newTokenEvent = finalChangeEvent,
                prePaidChangeEvent = prePaidChangeEvent,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val refund = meltResult.changeProofs
            val salvage =
                salvageAbortedSpend(
                    mintUrl = mintUrl,
                    selected = selected,
                    pendingChange = if (finalChangeEvent == null) refund else emptyList(),
                    alreadyPublishedChangeEvents = listOfNotNull(prePaidChangeEvent, finalChangeEvent),
                    alreadyPublishedChangeSats = prePaidChangeAmount + if (finalChangeEvent != null) refund.sumOf { it.amount } else 0L,
                    deleteAlreadyPublished = deleteEvent != null,
                    historyAmount = quote.amount,
                )
            val refundSats = refund.sumOf { it.amount }
            throw MeltRecordAbortedException(
                CashuMeltNotice.PaidUnrecorded(
                    paidSats = quote.amount,
                    recoverableFromSeedSats = if (refundSats > 0L && !salvage.changeRecovered) refundSats else 0L,
                ),
                cause = e,
            )
        }
    }

    /**
     * What a [CashuMintOperations.meltProofs] failure means for the wallet, as the exception
     * to rethrow. Only the mint saying no ([isMeltDeclined]) proves the invoice was not paid:
     * a melt it reports PENDING, a 5xx, a timeout or a dropped connection say nothing about a
     * payment that may still be going out.
     *  - The mint declined and no pre-swap ran: nothing was spent, so a [MeltNotPaidException]
     *    — the caller may retry the payment through another rail.
     *  - The mint declined after the pre-swap and NUT-07 confirms every input unspent: the
     *    send-side proofs are re-published through [salvageAbortedSpend] (the keep event's
     *    `del` already hid the sources), then a [MeltNotPaidException] — intact and retryable
     *    as well.
     *  - Anything else is a [MeltUnconfirmedException], and the caller must NOT pay elsewhere.
     *    Without a pre-swap the sources are still the wallet's visible proofs. After one, the
     *    send side is re-published when NUT-07 calls it unspent, so it is not stranded: should
     *    the melt land after all, the mint marks it spent and the NUT-07 scrub drops it.
     */
    private suspend fun meltRefusalOutcome(
        mintUrl: String,
        ops: CashuMintOperations,
        selected: List<TokenEntry>,
        inputs: List<CashuProof>,
        spentViaPreSwap: Boolean,
        prePaidChangeEvent: CashuTokenEvent?,
        prePaidChangeAmount: Long,
        cause: Exception,
    ): Exception {
        val declined = cause.isMeltDeclined()

        // [unrecordedSats]: the send side, when it is in no event the wallet can see. Should the
        // melt end unpaid, only "Recover from seed" brings it back, so the notice says so.
        fun unconfirmed(unrecordedSats: Long) = MeltUnconfirmedException(CashuMeltNotice.Unconfirmed(describeMintError(cause), unrecordedSats), cause)
        if (!spentViaPreSwap) {
            // Declined, the sources are untouched, and still in the wallet.
            if (declined) unsaved.leaves(0L)
            return if (declined) MeltNotPaidException(CashuMeltNotice.Refused(describeMintError(cause)), cause) else unconfirmed(0L)
        }
        val sendSideSats = inputs.sumOf { it.amount }

        val states =
            runCatchingCancellable { ops.checkStates(inputs) }
                .onFailure {
                    Log.w("CashuWalletOps", "NUT-07 check after a failed melt failed; treating the melt as unconfirmed", it)
                }.getOrNull()
                ?: return unconfirmed(sendSideSats)
        val unspent = inputs.filter { states[it.secret] == ProofState.UNSPENT }
        if (unspent.size != inputs.size) {
            Log.w("CashuWalletOps") {
                "Failed melt left ${inputs.size - unspent.size} of ${inputs.size} input(s) spent or pending at the mint; " +
                    "not re-publishing them — run Recover from seed if the invoice never settled"
            }
            return unconfirmed(sendSideSats)
        }

        salvageAbortedSpend(
            mintUrl = mintUrl,
            selected = selected,
            pendingChange = unspent,
            alreadyPublishedChangeEvents = listOfNotNull(prePaidChangeEvent),
            alreadyPublishedChangeSats = prePaidChangeAmount,
            deleteAlreadyPublished = false,
            historyAmount = null,
        )
        Log.i("CashuWalletOps") {
            "Melt failed after the pre-swap; re-published ${unspent.sumOf { it.amount }} sats of send-side proofs into the wallet"
        }
        if (!declined) return unconfirmed(0L)
        return MeltNotPaidException(CashuMeltNotice.Refunded(unspent.sumOf { it.amount }, describeMintError(cause)), cause)
    }

    /**
     * [CashuMeltNotice.Aborted] for a spend aborted by a denied sign: what the salvage put back
     * is back, and what it could not publish is [CashuMeltNotice.Aborted.recoverableFromSeedSats].
     */
    private fun abortedNotice(salvaged: SalvageOutcome): CashuMeltNotice.Aborted =
        CashuMeltNotice.Aborted(
            returnedSats = salvaged.recoveredSats,
            recoverableFromSeedSats = if (salvaged.changeRecovered) 0L else salvaged.pendingChangeSats,
        )

    /**
     * Best-effort rollback after the mint consumed the source proofs and a later sign or
     * publish failed (typically a denied Amber prompt). Each step is tried on its own: a
     * signer that denied the flow may deny these too, and then the change survives only via
     * NUT-09 "Recover from seed", which the thrown exception points at.
     *  1. [pendingChange] — change not yet published — as a fresh kind:7375 `del`-tagging
     *     [selected], so every reader drops the spent sources;
     *  2. the NIP-09 delete of [selected], unless [deleteAlreadyPublished];
     *  3. an OUT history row of [historyAmount], or by default the sats that left the wallet.
     */
    private suspend fun salvageAbortedSpend(
        mintUrl: String,
        selected: List<TokenEntry>,
        pendingChange: List<CashuProof>,
        alreadyPublishedChangeEvents: List<CashuTokenEvent>,
        alreadyPublishedChangeSats: Long,
        deleteAlreadyPublished: Boolean,
        historyAmount: Long?,
    ): SalvageOutcome {
        var publishedChanges = alreadyPublishedChangeEvents
        var recoveredSats = alreadyPublishedChangeSats
        var changeRecovered = pendingChange.isEmpty()
        if (pendingChange.isNotEmpty()) {
            runCatchingCancellable {
                val content = TokenContent(mint = mintUrl, proofs = pendingChange, del = selected.map { it.event.id })
                val signed = signToken(content)
                publish(signed)
                publishedChanges = publishedChanges + signed
                recoveredSats += pendingChange.sumOf { it.amount }
                changeRecovered = true
            }.onFailure {
                Log.w("CashuWalletOps", "salvageAbortedSpend: could not roll back ${pendingChange.sumOf { it.amount }} sats of change", it)
            }
        }
        if (!deleteAlreadyPublished) {
            runCatchingCancellable {
                val signed = signer.sign(DeletionRequestEvent.build(selected.map { it.event }))
                publish(signed)
            }.onFailure {
                Log.w("CashuWalletOps", "salvageAbortedSpend: could not NIP-09-delete ${selected.size} spent source events", it)
            }
        }
        runCatchingCancellable {
            val amount = historyAmount ?: (selected.sumOf { it.content.totalAmount() } - recoveredSats)
            val template =
                CashuSpendingHistoryEvent.build(
                    direction = SpendingDirection.OUT,
                    amount = amount,
                    tokenReferences =
                        buildList {
                            selected.forEach { add(TokenReference(it.event.id, null, TokenReference.MARKER_DESTROYED)) }
                            publishedChanges.forEach { add(TokenReference(it.id, null, TokenReference.MARKER_CREATED)) }
                        },
                    signer = signer,
                )
            publish(signer.sign(template))
        }.onFailure {
            Log.w("CashuWalletOps", "salvageAbortedSpend: could not record the aborted spend in history", it)
        }
        unsaved.leaves(if (changeRecovered) 0L else pendingChange.sumOf { it.amount })
        return SalvageOutcome(
            changeRecovered = changeRecovered,
            recoveredSats = recoveredSats,
            pendingChangeSats = pendingChange.sumOf { it.amount },
        )
    }

    /**
     * Mint a token of [amountSats] using a swap of [available] proofs, encode
     * the resulting "send" proofs as a `cashuB` string, and roll over any
     * change into a new kind:7375.
     *
     * [onToken] gets the token before any event lets go of the proofs it replaced: a caller that must
     * not lose it writes it down there. Between the mint's answer and that call only the wallet's seed
     * gets it back, which [unsaved] notes. When [onToken] throws, the wallet keeps all of it, the token's
     * ecash too, and this throws the same.
     */
    suspend fun sendAsToken(
        mintUrl: String,
        amountSats: Long,
        available: List<TokenEntry>,
        memo: String? = null,
        onToken: suspend (String) -> Unit = {},
    ): SendTokenCompleted = unsaved.track { mintToken(mintUrl, amountSats, available, memo, onToken) }

    private suspend fun mintToken(
        mintUrl: String,
        amountSats: Long,
        available: List<TokenEntry>,
        memo: String?,
        onToken: suspend (String) -> Unit,
    ): SendTokenCompleted {
        if (amountSats <= 0) throw IllegalArgumentException("Amount must be positive")
        // First op of a session can be this one: the seed has to be warm
        // before the swap blinds, or the token is minted with random secrets.
        seedWarmer()
        val (selected, totalSelected) = selectProofsForSwap(mintUrl, available, amountSats)
        if (totalSelected < amountSats) throw IllegalStateException("Insufficient balance for $mintUrl")

        val inputs = selected.flatMap { it.content.proofs }
        // All of it: the token too is lost with this call, unless it returns.
        unsaved.stake(claimId(inputs), CashuUnsavedClaim(normalizeMintUrl(mintUrl), totalSelected, CashuUnsavedClaims.SEND_TOKEN))
        val swap = withFreshOutputs(mintUrl) { it.swap(inputs, targetSplit = amountSats) }

        val tokenString = V4Encoder.encode(mintUrl, swap.send, memo = memo)
        try {
            onToken(tokenString)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            keepWhole(mintUrl, selected, swap.send + swap.keep)
            throw e
        }

        val newKeepEvent =
            if (swap.keep.isNotEmpty()) {
                val content = TokenContent(mint = mintUrl, proofs = swap.keep, del = selected.map { it.event.id })
                val signed = signToken(content)
                publish(signed)
                signed
            } else {
                null
            }

        val deleteEvent =
            run {
                val template = DeletionRequestEvent.build(selected.map { it.event })
                signer.sign(template).also { publish(it) }
            }

        val historyTemplate =
            CashuSpendingHistoryEvent.build(
                direction = SpendingDirection.OUT,
                amount = amountSats,
                tokenReferences =
                    buildList {
                        selected.forEach { add(TokenReference(it.event.id, null, TokenReference.MARKER_DESTROYED)) }
                        newKeepEvent?.let { add(TokenReference(it.id, null, TokenReference.MARKER_CREATED)) }
                    },
                signer = signer,
            )
        val historyEvent = signer.sign(historyTemplate)
        publish(historyEvent)

        return SendTokenCompleted(
            cashuToken = tokenString,
            amount = amountSats,
            deleteEvent = deleteEvent,
            keepEvent = newKeepEvent,
            historyEvent = historyEvent,
        )
    }

    /** Puts [proofs], swapped for a token nobody got, in the place of [spent]. When that fails the claim stays noted for the seed. */
    private suspend fun keepWhole(
        mintUrl: String,
        spent: List<TokenEntry>,
        proofs: List<CashuProof>,
    ) = try {
        publish(signToken(TokenContent(mint = mintUrl, proofs = proofs, del = spent.map { it.event.id })))
        unsaved.leaves(0L)
        publish(signer.sign(DeletionRequestEvent.build(spent.map { it.event })))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("CashuWalletOps", "Could not put back the ecash of a token nobody got", e)
    }

    /**
     * Swap proofs from an incoming `cashuB` token into our wallet by minting
     * fresh proofs at the same mint. The original token is consumed: re-using
     * its proofs would double-spend.
     *
     * Throws if the token's mint is not configured in our kind:17375 wallet.
     */
    suspend fun redeemToken(
        cashuToken: String,
        proofs: List<CashuProof>,
        mintUrl: String,
        nutzapEventId: String? = null,
        /**
         * The wallet's NIP-60 P2PK private key (kind:17375 `privkey`, hex).
         * Used to sign the NUT-11 witness when the token is locked to our
         * wallet key. Null when the wallet hasn't decrypted its kind:17375.
         */
        walletP2pkPrivkeyHex: String? = null,
        /**
         * The account's Nostr identity private key (hex), available ONLY for a
         * local nsec signer. Some senders (e.g. Bey Wallet's P2PK send) lock
         * ecash directly to the recipient's npub, so we sign the witness with
         * the identity key when the lock targets it. Null for remote (NIP-46)
         * or external (NIP-55) signers — they can't produce a raw witness
         * signature, so such a token surfaces as [P2PKUnredeemableException].
         */
        identityPrivkeyHex: String? = null,
    ): RedeemCompleted = unsaved.track { swapToken(cashuToken, proofs, mintUrl, nutzapEventId, walletP2pkPrivkeyHex, identityPrivkeyHex) }

    private suspend fun swapToken(
        cashuToken: String,
        proofs: List<CashuProof>,
        mintUrl: String,
        nutzapEventId: String?,
        walletP2pkPrivkeyHex: String?,
        identityPrivkeyHex: String?,
    ): RedeemCompleted {
        if (proofs.isEmpty()) throw IllegalArgumentException("Token has no proofs")
        // The swap blinds our own outputs: they come from the seed, so warm it first.
        seedWarmer()
        // Index our candidate signing keys by their x-only pubkey so a locked
        // proof can be matched to the key that unlocks it. Empty when we hold
        // no keys (e.g. CLI callers) — a locked token then throws a clear
        // P2PKUnredeemableException instead of an unsigned swap.
        val signingKeys = p2pkKeyIndex(walletP2pkPrivkeyHex, identityPrivkeyHex)
        unsaved.stake(nutzapEventId ?: claimId(proofs), CashuUnsavedClaim(normalizeMintUrl(mintUrl), proofs.sumOf { it.amount }, "token"))
        val swap = withFreshOutputs(mintUrl) { it.redeemToken(proofs) { lockXOnly -> signingKeys[lockXOnly] } }
        val total = swap.keep.sumOf { it.amount }

        // All output goes to "keep" since targetSplit was null.
        val content = TokenContent(mint = mintUrl, proofs = swap.keep)
        val tokenEvent = signToken(content)
        publish(tokenEvent)

        val historyTemplate =
            CashuSpendingHistoryEvent.build(
                direction = SpendingDirection.IN,
                amount = total,
                tokenReferences =
                    buildList {
                        add(TokenReference(tokenEvent.id, null, TokenReference.MARKER_CREATED))
                        nutzapEventId?.let { add(TokenReference(it, null, TokenReference.MARKER_REDEEMED)) }
                    },
                signer = signer,
            )
        val historyEvent = signer.sign(historyTemplate)
        publish(historyEvent)

        return RedeemCompleted(
            amount = total,
            tokenEvent = tokenEvent,
            historyEvent = historyEvent,
            rawToken = cashuToken,
        )
    }

    /**
     * Send a NIP-61 nutzap.
     *
     * Spends [available] proofs at [mintUrl] to produce P2PK-locked outputs
     * worth [amountSats] for [recipientPubKey]'s [recipientP2pkPubkeyHex].
     * Publishes a kind:9321 with the locked proofs + message (referencing
     * [zappedEvent], or p-tag-only when null for a profile nutzap), rolls
     * leftover change into a new kind:7375, NIP-09-deletes the source token
     * events, and records the spend in kind:7376.
     *
     * Throws if `available` doesn't sum to at least [amountSats].
     */
    suspend fun sendNutzap(
        mintUrl: String,
        amountSats: Long,
        recipientPubKey: HexKey,
        recipientP2pkPubkeyHex: String,
        zappedEvent: EventHintBundle<out Event>?,
        message: String,
        available: List<TokenEntry>,
        onProgress: ((Float) -> Unit)? = null,
        /** The relays of the recipient's kind:10019, where NIP-61 has senders publish. */
        recipientRelays: List<NormalizedRelayUrl> = emptyList(),
    ): NutzapSent =
        unsaved.track {
            swapAndSendNutzap(mintUrl, amountSats, recipientPubKey, recipientP2pkPubkeyHex, zappedEvent, message, available, onProgress, recipientRelays)
        }

    private suspend fun swapAndSendNutzap(
        mintUrl: String,
        amountSats: Long,
        recipientPubKey: HexKey,
        recipientP2pkPubkeyHex: String,
        zappedEvent: EventHintBundle<out Event>?,
        message: String,
        available: List<TokenEntry>,
        onProgress: ((Float) -> Unit)?,
        recipientRelays: List<NormalizedRelayUrl>,
    ): NutzapSent {
        if (amountSats <= 0) throw IllegalArgumentException("Amount must be positive")
        seedWarmer()
        val (selected, totalSelected) = selectProofsForSwap(mintUrl, available, amountSats)
        if (totalSelected < amountSats) throw IllegalStateException("Insufficient balance for $mintUrl")

        val inputs = selected.flatMap { it.content.proofs }
        // Only the change: what goes to the recipient is locked to their key, no restore of ours opens it.
        if (totalSelected > amountSats) {
            unsaved.stake(claimId(inputs), CashuUnsavedClaim(normalizeMintUrl(mintUrl), totalSelected - amountSats, "send_nutzap"))
        }
        val swap =
            withFreshOutputs(mintUrl) {
                it.swapToLocked(
                    proofs = inputs,
                    recipientP2pkPubkeyHex = recipientP2pkPubkeyHex,
                    targetSplit = amountSats,
                )
            }
        // Mint round-trip done — biggest chunk of the wall clock. Surface
        // visible motion here so the user knows the click registered even
        // before the recipient sees the kind:9321.
        onProgress?.invoke(0.55f)

        // Build the kind:9321 first so we have its id to reference from history.
        val proofJsons = swap.send.map { nutzapProofJson.encodeToString(NutzapProofJson.serializer(), it.toNutzapJson()) }
        val nutzapTemplate =
            if (zappedEvent != null) {
                NutzapEvent.build(
                    message = message,
                    proofs = proofJsons,
                    mintUrl = mintUrl,
                    unit = "sat",
                    zappedEvent = zappedEvent,
                    recipientPubKey = recipientPubKey,
                )
            } else {
                NutzapEvent.buildToUser(
                    message = message,
                    proofs = proofJsons,
                    mintUrl = mintUrl,
                    unit = "sat",
                    recipientPubKey = recipientPubKey,
                )
            }
        // The mint already consumed the source proofs: a denied sign or a failed publish
        // from here on must not strand the change, so the catch rolls it back first.
        var nutzapOut = false
        var keepEvent: CashuTokenEvent? = null
        var deleteEvent: DeletionRequestEvent? = null
        try {
            val nutzapEvent = signer.sign(nutzapTemplate)
            publishAlsoTo(nutzapEvent, recipientRelays)
            nutzapOut = true
            // kind:9321 is out — recipient's auto-redeem can fire from here.
            onProgress?.invoke(0.80f)

            // Roll over change locally if any.
            keepEvent =
                if (swap.keep.isNotEmpty()) {
                    val content = TokenContent(mint = mintUrl, proofs = swap.keep, del = selected.map { it.event.id })
                    signToken(content).also { publish(it) }
                } else {
                    null
                }

            // NIP-09 delete the source token events.
            deleteEvent =
                DeletionRequestEvent
                    .build(selected.map { it.event })
                    .let { template -> signer.sign(template).also { publish(it) } }
            onProgress?.invoke(0.95f)

            val historyTemplate =
                CashuSpendingHistoryEvent.build(
                    direction = SpendingDirection.OUT,
                    amount = amountSats,
                    tokenReferences =
                        buildList {
                            selected.forEach { add(TokenReference(it.event.id, null, TokenReference.MARKER_DESTROYED)) }
                            keepEvent?.let { add(TokenReference(it.id, null, TokenReference.MARKER_CREATED)) }
                        },
                    signer = signer,
                )
            val historyEvent = signer.sign(historyTemplate)
            publish(historyEvent)
            onProgress?.invoke(1.0f)

            return NutzapSent(
                nutzapEvent = nutzapEvent,
                keepEvent = keepEvent,
                deleteEvent = checkNotNull(deleteEvent),
                historyEvent = historyEvent,
                amount = amountSats,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val salvaged =
                salvageAbortedSpend(
                    mintUrl = mintUrl,
                    selected = selected,
                    pendingChange = if (keepEvent == null) swap.keep else emptyList(),
                    alreadyPublishedChangeEvents = listOfNotNull(keepEvent),
                    alreadyPublishedChangeSats = if (keepEvent != null) swap.keep.sumOf { it.amount } else 0L,
                    deleteAlreadyPublished = deleteEvent != null,
                    historyAmount = if (nutzapOut) amountSats else null,
                )
            throw NutzapSendAbortedException(
                // Once the swap went through, the proofs minted to the recipient's lock are
                // spent at the mint whether or not the nutzap reached them.
                notice =
                    NutzapNotice.SendAborted(
                        sent = nutzapOut,
                        amountSats = amountSats,
                        returnedSats = salvaged.recoveredSats,
                        unrecoverableSats = if (nutzapOut) 0L else totalSelected - salvaged.pendingChangeSats,
                        recoverableFromSeedSats = if (salvaged.changeRecovered) 0L else salvaged.pendingChangeSats,
                    ),
                cause = e,
            )
        }
    }

    private fun CashuProof.toNutzapJson() =
        NutzapProofJson(
            id = id,
            amount = amount,
            secret = secret,
            c = c,
            witness = witness,
            // Forward the NUT-12 DLEQ tuple if we have it. Lets the
            // recipient Carol-verify the proofs against the mint's
            // keyset key offline — without it they're stuck with
            // spend-time validation.
            dleq =
                dleq?.let { src ->
                    NutzapDleqJson(e = src.e, s = src.s, r = src.r)
                },
        )

    /**
     * Redeem inbound NIP-61 nutzaps, swapping all of one mint's nutzaps together.
     *
     * Steps:
     *   1. Check each nutzap locally ([prepareNutzap]): a mint tag, proofs, and every proof
     *      P2PK-locked to a key we hold. A nutzap that fails lands in
     *      [NutzapRedemption.unredeemable] without any mint round trip.
     *   2. Group the rest by mint and swap each group's proofs in one `/v1/swap`, signing each
     *      proof's unlock witness with the key its lock names. The NUT-02 input fee is rounded up
     *      once per swap, so batching is what makes small nutzaps redeemable at all: one 1-sat
     *      proof at 100 ppk costs its whole sat, ten together cost 1 sat and keep 9.
     *   3. Per swap, publish one kind:7375 holding the new proofs and one kind:7376 that marks
     *      every covered nutzap `redeemed` (left unencrypted, per the spec) and tags each sender.
     *
     * A swap the mint refuses is narrowed down (spent proofs dropped, then one nutzap at a time),
     * so one spent or bad nutzap can't hold back the rest of its mint. A group whose fee still
     * takes everything goes to [NutzapRedemption.belowFee]: it can only succeed once more nutzaps
     * arrive at that mint.
     *
     * Only nutzaps at one of [walletMints] are redeemed (NIP-61: the mints the recipient lists).
     * A nutzap names its own mint, and anyone can send one, so without this check a stranger
     * could make the wallet contact any URL, a LAN or localhost address included: the client
     * for a wallet mint skips the private-host checks a pasted token gets.
     */
    suspend fun redeemNutzaps(
        nutzaps: List<NutzapEvent>,
        /** The wallet's NIP-60 P2PK private key (kind:17375 `privkey`): the key NIP-61 nutzaps lock to. */
        walletPrivkeyHex: String,
        walletMints: Collection<String>,
        /**
         * The account's Nostr identity private key, available only for a local nsec login. Some
         * senders lock a nutzap to the recipient's npub instead of the kind:10019 `pubkey`; with
         * this key those can be claimed too. Null for a remote (NIP-46) or external (NIP-55)
         * signer, which can't produce the raw witness signature.
         */
        identityPrivkeyHex: String? = null,
    ): NutzapRedemption {
        val accepted = walletMints.mapTo(HashSet()) { normalizeMintUrl(it) }
        val signingKeys = p2pkKeyIndex(walletPrivkeyHex, identityPrivkeyHex)
        val result = NutzapRedemptionBuilder()
        val prepared = ArrayList<PreparedNutzap>(nutzaps.size)
        val proofOwner = HashMap<String, NutzapEvent>()
        for (nutzap in nutzaps) {
            try {
                val p = prepareNutzap(nutzap, signingKeys.keys, accepted)
                // Two nutzaps carrying the same proof would fail any swap they share, and only
                // one of them can ever be redeemed: keep the first.
                val firstOwner = p.proofs.firstNotNullOfOrNull { proofOwner[it.secret] }
                if (firstOwner != null) {
                    result.unredeemable[nutzap] = "Carries the same proofs as nutzap ${firstOwner.id.take(8)}"
                    continue
                }
                p.proofs.forEach { proofOwner[it.secret] = nutzap }
                prepared += p
            } catch (e: IllegalArgumentException) {
                result.unredeemable[nutzap] = e.message ?: "Unredeemable nutzap"
            }
        }
        if (prepared.isEmpty()) return result.build()

        seedWarmer()
        prepared.groupBy { it.mintUrl }.forEach { (mintUrl, group) ->
            chunkByProofCount(group).forEach { batch -> redeemBatch(mintUrl, batch, signingKeys, result) }
        }
        return result.build()
    }

    /**
     * Local checks on one nutzap, before any mint round trip. Throws [IllegalArgumentException]
     * for a nutzap this wallet can't redeem: no mint tag, a mint outside [acceptedMints]
     * (normalized with [normalizeMintUrl]), no proofs, malformed proofs, or a proof not
     * P2PK-locked to one of [signableLocks] (lowercase x-only pubkeys of the keys we hold).
     */
    fun prepareNutzap(
        nutzap: NutzapEvent,
        signableLocks: Set<String>,
        acceptedMints: Set<String>,
    ): PreparedNutzap {
        val rawMintUrl =
            nutzap.mintUrl()
                ?: throw IllegalArgumentException("Nutzap has no mint tag")
        val mintUrl = normalizeMintUrl(rawMintUrl)
        if (mintUrl !in acceptedMints) {
            throw IllegalArgumentException("Nutzap is at ${rawMintUrl.take(80)}, which is not one of this wallet's mints")
        }
        val proofJsons = nutzap.proofs()
        if (proofJsons.isEmpty()) throw IllegalArgumentException("Nutzap has no proofs")

        // SerializationException is an IllegalArgumentException: a malformed proof is as final
        // as a missing one.
        val parsedProofs =
            proofJsons.map { js ->
                val dto = nutzapProofJson.decodeFromString<NutzapProofJson>(js)
                CashuProof(
                    id = dto.id,
                    amount = dto.amount,
                    secret = dto.secret,
                    c = dto.c,
                    dleq =
                        dto.dleq?.let { d ->
                            DleqProofDto(e = d.e, s = d.s, r = d.r)
                        },
                )
            }

        // Verify every lock points at a key we hold BEFORE any mint round-trip:
        // the wallet key, and with a local nsec login the identity key too. The
        // pubkey in the P2PK secret can be 64-char x-only or 66-char compressed;
        // compare x-only, since BIP-340 verification (which the mint uses) is
        // parity-agnostic. Doing this first means a nutzap locked to a stale
        // wallet key (sender saw an old kind:10019 and locked to that pubkey,
        // we've since rotated) is rejected without burning a /v1/keys fetch —
        // and without the auto-redeem loop hammering the mint on every
        // triggerAutoRedeem.
        parsedProofs.forEach { proof ->
            val parsed =
                P2PK.parseSecret(proof.secret)
                    ?: throw IllegalArgumentException("Nutzap proof is not P2PK-locked")
            val lock = parsed.pubKeyHex.lastHex64().lowercase()
            if (lock !in signableLocks) {
                if (lock == signer.pubKey.lowercase()) {
                    throw IllegalArgumentException(
                        "Nutzap is locked to your Nostr identity key, which only a local key (nsec) login can sign for",
                    )
                }
                throw IllegalArgumentException(
                    "Nutzap proof is locked to a different pubkey (${parsed.pubKeyHex.take(16)}…)",
                )
            }
        }
        return PreparedNutzap(nutzap, mintUrl, parsedProofs)
    }

    /**
     * Splits one mint's nutzaps into swaps of at most [MAX_PROOFS_PER_SWAP] inputs, never splitting
     * a nutzap, and evens the chunks out: 101 one-sat proofs go 51 + 50, not 100 + 1, since a lone
     * small proof would be left below the fee.
     */
    private fun chunkByProofCount(group: List<PreparedNutzap>): List<List<PreparedNutzap>> {
        val totalProofs = group.sumOf { it.proofs.size }
        if (totalProofs <= MAX_PROOFS_PER_SWAP) return listOf(group)
        val chunkCount = (totalProofs + MAX_PROOFS_PER_SWAP - 1) / MAX_PROOFS_PER_SWAP
        val target = (totalProofs + chunkCount - 1) / chunkCount

        val chunks = ArrayList<List<PreparedNutzap>>(chunkCount)
        var current = ArrayList<PreparedNutzap>()
        var count = 0
        for (p in group) {
            if (current.isNotEmpty() && count + p.proofs.size > target) {
                chunks += current
                current = ArrayList()
                count = 0
            }
            current += p
            count += p.proofs.size
        }
        if (current.isNotEmpty()) chunks += current
        return chunks
    }

    /**
     * Swaps [batch] at [mintUrl] and publishes the result, sorting every nutzap into [result].
     *
     * Only a mint error refusing the inputs ([refusesTheInputs]) says something about the nutzaps
     * themselves, so only that triggers [handleRefusedBatch]. Anything else (network, 5xx, auth,
     * rate limits, a fee disagreement) fails the batch as a whole, to be retried later, rather
     * than costing one more swap per nutzap. Once the swap has gone through the inputs are spent,
     * so nothing after it may retry them.
     */
    private suspend fun redeemBatch(
        mintUrl: String,
        batch: List<PreparedNutzap>,
        signingKeys: Map<String, String>,
        result: NutzapRedemptionBuilder,
        checkSpentOnRefusal: Boolean = true,
    ) {
        val claims = unsaved.Attempt(batch.associate { it.nutzap.id to CashuUnsavedClaim(mintUrl, it.proofs.sumOf { proof -> proof.amount }, "nutzap") })
        val swap =
            try {
                claims.asking { swapNutzaps(mintUrl, batch, signingKeys, result) } ?: return
            } catch (e: SwapFeeExceedsInputsException) {
                // The fee takes everything even with the whole batch together. Nothing was spent;
                // these only become redeemable alongside nutzaps that haven't arrived yet.
                batch.forEach { result.belowFee += it.nutzap }
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: MintHttpException) {
                if (e.refusesTheInputs()) {
                    handleRefusedBatch(mintUrl, batch, signingKeys, result, e, checkSpentOnRefusal)
                } else {
                    batch.forEach { result.failed[it.nutzap] = e }
                }
                return
            } catch (e: Exception) {
                batch.forEach { result.failed[it.nutzap] = e }
                return
            }

        // The mint has spent the inputs. If saving the new proofs fails, retrying the swap could
        // only get "already spent": report it, and leave the proofs to NUT-13 restore.
        try {
            result.redeemed += publishRedeemed(mintUrl, batch, swap)
            claims.close(null)
        } catch (e: CancellationException) {
            claims.close(e)
            throw e
        } catch (e: Exception) {
            claims.close(e)
            result.notSaved += SwappedNotSaved(batch.map { it.nutzap }, mintUrl, swap.keep.sumOf { it.amount }, e)
        }
    }

    /**
     * The mint refused the inputs of [batch] ([refusesTheInputs]). One spent or forged nutzap is enough to refuse the
     * whole swap, so find it without giving up on the rest: ask the mint which proofs are spent
     * (one NUT-07 request), drop those nutzaps as final, and retry the others together, since
     * splitting them up could leave small ones below the fee. If nothing is spent, the culprit is
     * something else (a forged proof without DLEQ, say), so try each nutzap alone.
     */
    private suspend fun handleRefusedBatch(
        mintUrl: String,
        batch: List<PreparedNutzap>,
        signingKeys: Map<String, String>,
        result: NutzapRedemptionBuilder,
        refusal: MintHttpException,
        checkSpent: Boolean,
    ) {
        if (checkSpent) {
            val states =
                try {
                    ops(mintUrl).checkStates(batch.flatMap { it.proofs })
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    batch.forEach { result.failed[it.nutzap] = refusal }
                    return
                }
            val (spent, rest) = batch.partition { p -> p.proofs.any { states[it.secret] == ProofState.SPENT } }
            spent.forEach { result.unredeemable[it.nutzap] = "Already spent at the mint" }
            if (spent.isNotEmpty()) {
                if (rest.isNotEmpty()) redeemBatch(mintUrl, rest, signingKeys, result)
                return
            }
        }

        if (batch.size == 1) {
            // Refused alone with its proofs unspent: the mint rejects these proofs themselves (a
            // bad signature, an unknown keyset). Anyone can send such a nutzap, so leaving it to
            // be retried would re-run this whole fallback on every sweep.
            result.unredeemable[batch[0].nutzap] = "Refused by the mint: ${refusal.detail ?: refusal.message}"
            return
        }
        Log.w("CashuWalletOps") { "Mint $mintUrl refused a batch of ${batch.size} nutzaps with none spent, retrying one by one: ${refusal.message}" }
        batch.forEach { redeemBatch(mintUrl, listOf(it), signingKeys, result, checkSpentOnRefusal = false) }
    }

    /**
     * The mint step: NUT-12 checks, then one swap of every proof in [batch]. Returns null when the
     * DLEQ check already sorted the batch into [result] (the forged nutzaps as unredeemable, the
     * rest swapped through a recursive [redeemBatch]).
     */
    private suspend fun swapNutzaps(
        mintUrl: String,
        batch: List<PreparedNutzap>,
        signingKeys: Map<String, String>,
        result: NutzapRedemptionBuilder,
    ): SwapResult? {
        val proofs = batch.flatMap { it.proofs }

        // NUT-12 §3 Carol verification on the incoming proofs. When the
        // sender includes the dleq tuple we can check the proofs against
        // the mint's keyset key BEFORE swapping — defends against a
        // malicious sender handing us proofs the mint won't honour at
        // spend time. Verification is best-effort: legacy nutzaps
        // without dleq skip the check (returns true) and we fall back
        // to spend-time validation.
        val dleqFailures = ops(mintUrl).dleqFailures(proofs)
        if (dleqFailures.isNotEmpty()) {
            // A DLEQ failure is the sender's, and final. Drop the nutzaps carrying the bad
            // proofs and swap the rest together.
            val badSecrets = dleqFailures.mapTo(HashSet()) { it.secret }
            val (bad, good) = batch.partition { p -> p.proofs.any { it.secret in badSecrets } }
            bad.forEach { result.unredeemable[it.nutzap] = "NUT-12 verification failed: proofs don't match the mint's published keys" }
            if (good.isNotEmpty()) redeemBatch(mintUrl, good, signingKeys, result)
            return null
        }

        // Each proof is signed with the key its lock names: the wallet key, or the identity key.
        return withFreshOutputs(mintUrl) { it.redeemToken(proofs) { lockXOnly -> signingKeys[lockXOnly] } }
    }

    private suspend fun publishRedeemed(
        mintUrl: String,
        batch: List<PreparedNutzap>,
        swap: SwapResult,
    ): RedeemedNutzaps {
        val total = swap.keep.sumOf { it.amount }

        val tokenContent = TokenContent(mint = mintUrl, proofs = swap.keep)
        val tokenEvent = signToken(tokenContent)
        publish(tokenEvent)

        val historyTemplate =
            CashuSpendingHistoryEvent.build(
                direction = SpendingDirection.IN,
                amount = total,
                tokenReferences =
                    listOf(TokenReference(tokenEvent.id, null, TokenReference.MARKER_CREATED)) +
                        batch.map { TokenReference(it.nutzap.id, null, TokenReference.MARKER_REDEEMED) },
                signer = signer,
            ) {
                // NIP-61: tag each nutzap sender so their client learns it was redeemed.
                batch.distinctBy { it.nutzap.pubKey }.forEach { notifySender(EventHintBundle(it.nutzap)) }
            }
        val historyEvent = signer.sign(historyTemplate)
        publish(historyEvent)

        return RedeemedNutzaps(
            nutzaps = batch.map { it.nutzap },
            completed =
                RedeemCompleted(
                    amount = total,
                    tokenEvent = tokenEvent,
                    historyEvent = historyEvent,
                    rawToken = "nutzap:" + batch.joinToString(",") { it.nutzap.id },
                ),
        )
    }

    /**
     * Greedy proof selection: sort by amount descending, take entries until
     * the running total covers [target]. Returns the picked entries + their
     * total.
     */
    private fun selectProofsCovering(
        available: List<TokenEntry>,
        target: Long,
    ): Pair<List<TokenEntry>, Long> {
        val sorted = available.sortedByDescending { it.content.totalAmount() }
        var running = 0L
        val picked = mutableListOf<TokenEntry>()
        for (entry in sorted) {
            if (running >= target) break
            picked += entry
            running += entry.content.totalAmount()
        }
        return picked to running
    }

    /**
     * [selectProofsCovering] for a swap that hands out all of [target]: the mint's input fee (NUT-02) comes out of
     * the same entries, so more are taken while it doesn't fit. When everything is taken and it still doesn't,
     * the swap refuses before it asks the mint.
     */
    private suspend fun selectProofsForSwap(
        mintUrl: String,
        available: List<TokenEntry>,
        target: Long,
    ): Pair<List<TokenEntry>, Long> {
        var selection = selectProofsCovering(available, target)
        while (selection.first.size < available.size) {
            val needed = target + ops(mintUrl).inputFeeFor(selection.first.flatMap { it.content.proofs })
            if (selection.second >= needed) break
            selection = selectProofsCovering(available, needed)
        }
        return selection
    }

    /**
     * Ping `/v1/info` on [mintUrl] and return the mint's display name on
     * success. Used by the Add-Mint UI to give immediate feedback when a URL
     * is typo'd, points at a non-Cashu host, or is otherwise unreachable.
     *
     * Throws on failure so the UI can surface the underlying reason.
     *
     * `userConfigured = true`: the URL was typed by the user into the Add-Mint UI,
     * so a self-hosted mint on the LAN is a legitimate target here.
     */
    suspend fun pingMint(mintUrl: String): String? = MintHttpClient(mintUrl, userConfigured = true, transport = mintTransport).info().name

    /**
     * Fetch the currently-active keyset id for [mintUrl]. Cheap wrapper
     * over [CashuMintOperations.activeKeyset] used by the migration
     * driver to detect proofs minted under rotated-out keysets — see
     * [CashuWalletState.migrateStaleKeysets].
     */
    suspend fun fetchActiveKeysetId(mintUrl: String): String = ops(mintUrl).activeKeyset().id

    /** NUT-02 input fee (rounded up, in sats) the mint charges on a swap of [amountSats]. */
    suspend fun activeKeysetInputFeeFor(
        mintUrl: String,
        amountSats: Long,
    ): Long = ops(mintUrl).activeKeysetInputFeeFor(amountSats)

    /**
     * NUT-07 batched proof-state query. Returns a map keyed by each
     * proof's secret to the mint-side state. Used by the wallet's
     * stale-proof sweep to detect kind:7375 events whose proofs are
     * already spent at the mint (so the parent event can be NIP-09
     * deleted before the next send picks them and hits HTTP 400
     * "proofs already spent").
     */
    suspend fun checkProofStates(
        mintUrl: String,
        proofs: List<CashuProof>,
    ): Map<String, ProofState> = ops(mintUrl).checkStates(proofs)

    /**
     * NUT-07 scrub for a single mint: check every proof in [entries] against
     * the mint's `/checkstate`, then NIP-09 delete every kind:7375 event that
     * holds at least one SPENT proof (a mixed-state entry is unusable — the
     * next swap would pick it and trip HTTP 400). Returns the deleted token
     * events so the caller can drop them from its own indexes.
     *
     * Shared by Android's `CashuWalletState.scrubLocallyStaleProofs` and amy's
     * `cashu maintenance scrub`, so both prune identically.
     */
    suspend fun scrubStaleProofs(
        mintUrl: String,
        entries: List<TokenEntry>,
    ): List<CashuTokenEvent> {
        val allProofs = entries.flatMap { it.content.proofs }
        if (allProofs.isEmpty()) return emptyList()
        val states = ops(mintUrl).checkStates(allProofs)
        val stale =
            entries.filter { entry ->
                entry.content.proofs.any { states[it.secret] == ProofState.SPENT }
            }
        if (stale.isEmpty()) return emptyList()
        val delTemplate = DeletionRequestEvent.build(stale.map { it.event })
        publish(signer.sign(delTemplate))
        return stale.map { it.event }
    }

    /**
     * Swap every proof inside [entries] (which the caller has already
     * filtered to "contains at least one stale-keyset proof") onto the
     * mint's current active keyset, publish the result as a single
     * fresh kind:7375 event, and NIP-09 the originals. Mirrors the
     * change-rollover pattern used by [sendNutzap].
     *
     * No-op when [entries] is empty. The [activeKeysetId] is passed in
     * by the caller so we don't double-fetch /v1/keys between
     * [fetchActiveKeysetId] and this method.
     */
    suspend fun migrateToActiveKeyset(
        mintUrl: String,
        entries: List<TokenEntry>,
        activeKeysetId: String,
    ): MigrationResult = unsaved.track { migrate(mintUrl, entries, activeKeysetId) }

    private suspend fun migrate(
        mintUrl: String,
        entries: List<TokenEntry>,
        activeKeysetId: String,
    ): MigrationResult {
        if (entries.isEmpty()) return MigrationResult(amountMigrated = 0L, proofsMigrated = 0)
        seedWarmer()
        val allProofs = entries.flatMap { it.content.proofs }
        // Defensive: skip if every input is already on the active
        // keyset. Caller is supposed to pre-filter but a race against
        // mint rotation could land us here with nothing to do.
        if (allProofs.all { it.id == activeKeysetId }) {
            return MigrationResult(amountMigrated = 0L, proofsMigrated = 0)
        }
        unsaved.stake(claimId(allProofs), CashuUnsavedClaim(normalizeMintUrl(mintUrl), allProofs.sumOf { it.amount }, "migrate"))
        val swap = withFreshOutputs(mintUrl) { it.swap(allProofs, targetSplit = null) }
        val migratedTotal = swap.keep.sumOf { it.amount }

        // Publish the consolidated proofs as one kind:7375 and delete
        // the originals.
        val tokenContent =
            TokenContent(
                mint = mintUrl,
                proofs = swap.keep,
                del = entries.map { it.event.id },
            )
        val signed = signToken(tokenContent)
        publish(signed)

        val delTemplate = DeletionRequestEvent.build(entries.map { it.event })
        val delEvent = signer.sign(delTemplate)
        publish(delEvent)

        return MigrationResult(
            amountMigrated = migratedTotal,
            proofsMigrated = swap.keep.size,
        )
    }

    /**
     * Publish a NIP-87 kind:38000 recommendation for [mintUrl].
     *
     * The recommendation is keyed by the announcement's d-tag (mint pubkey)
     * when one is known — that makes it discoverable via `#a` queries that
     * scope by mint identity. We always emit a `u` tag with the raw URL too
     * so older clients that index by URL still pick it up. [review] is an
     * optional free-text body (kind:38000 content).
     */
    suspend fun recommendMint(
        mintUrl: String,
        mintAnnouncementDTag: String? = null,
        review: String = "",
    ): MintRecommendationEvent {
        val template =
            MintRecommendationEvent.build(
                mintIdentifier = mintAnnouncementDTag ?: mintUrl,
                mintKind = CashuMintEvent.KIND,
                review = review,
                mintUrls = listOf(mintUrl),
            )
        val event = signer.sign(template)
        publish(event)
        return event
    }

    /**
     * NIP-09 retract a previously-published mint recommendation.
     *
     * kind:38000 is parameterized-replaceable — a delete with an `a` tag
     * pointing at the address coordinate (kind:pubkey:dTag) drops all
     * versions on compliant relays. We also include the original event id
     * via DeletionRequestEvent.build so relays that only track by event id still
     * remove it. MintRecommendationEvent is an AddressableEvent, so
     * DeletionRequestEvent.build writes that `a` tag itself.
     */
    suspend fun deleteRecommendation(event: MintRecommendationEvent): DeletionRequestEvent {
        val template = DeletionRequestEvent.build(listOf(event))
        val delEvent = signer.sign(template)
        publish(delEvent)
        return delEvent
    }

    /**
     * NUT-09 read-only probe — scan the mint for proofs derivable from
     * [seed] WITHOUT publishing anything. Returns the UNSPENT proofs that
     * aren't already held locally ([existingSecrets]) plus their total, so
     * a caller can show the recoverable amount before committing (the
     * find-my-wallet wizard's "structural + balance" check of each
     * discovered wallet). Pair with [publishRecoveredProofs] to adopt the
     * funds into the wallet.
     *
     * Process:
     *  1. List **every** keyset the mint has published for this unit — see
     *     below on why the active one is not enough.
     *  2. Drive [CashuMintOperations.restore] per keyset — scans counters in
     *     batches until enough empty batches in a row signal "no more proofs".
     *  3. Filter the pooled proofs through /v1/checkstate to keep only
     *     UNSPENT ones — NUT-09 alone returns even spent proofs.
     *  4. Drop secrets already present in [existingSecrets].
     *
     * ### Every keyset, not just the active one
     *
     * NUT-13 derives a separate counter chain per keyset
     * (`m/129372'/0'/<keyset-id-int>'/<counter>'`), so a proof minted under a
     * keyset the mint has since rotated out is not reachable from the active
     * keyset's derivation path at any counter. Scanning only the active keyset
     * therefore reports "nothing to recover" for exactly the balance a restore
     * exists to find: the older it is, the more likely its keyset is retired.
     * That looked like an empty wallet rather than an incomplete scan, because
     * a scan that never asks and a scan that finds nothing return the same
     * thing.
     *
     * A keyset that errors out (mint won't serve its keys, restore rejected)
     * is logged and skipped so one bad keyset can't sink the whole recovery.
     *
     * [RecoverableProofs.keysetId] and [RecoverableProofs.nextCounterAfterScan]
     * continue to describe the **active** keyset specifically, because that is
     * the only chain the wallet will derive new secrets on — an inactive
     * keyset can never receive another mint, so advancing a counter for it
     * would protect nothing.
     *
     * Since it neither signs, swaps, nor publishes, this is safe to run
     * speculatively across many candidate wallets/seeds.
     */
    suspend fun scanRecoverableProofs(
        mintUrl: String,
        seed: ByteArray,
        startCounter: Long = 0L,
        existingSecrets: Set<String> = emptySet(),
    ): RecoverableProofs {
        seedWarmer()
        val mintOps = ops(mintUrl)
        val activeKeysetId = mintOps.activeKeyset().id
        val keysetIds = mintOps.restorableKeysetIds()

        // Scan keysets concurrently, a few at a time. Each keyset's walk costs
        // at least `emptyBatchesToStop` /v1/restore round-trips with batch
        // bodies up to MAX_RESTORE_REQUEST_ITEMS outputs — so a mint that has
        // rotated ten times turns a scan that used to be three requests into
        // thirty, and run end to end that is a minute of staring at a spinner
        // on mobile. The walks are independent (separate derivation chains,
        // read-only at the mint), so the only reason to serialize them is
        // politeness to the mint; [RESTORE_KEYSET_CONCURRENCY] keeps that
        // while cutting the wall clock by roughly the same factor.
        val semaphore = Semaphore(RESTORE_KEYSET_CONCURRENCY)
        val results =
            coroutineScope {
                keysetIds
                    .map { keysetId ->
                        async {
                            semaphore.withPermit {
                                keysetId to
                                    runCatchingCancellable {
                                        mintOps.restore(seed = seed, keysetId = keysetId, startCounter = startCounter)
                                    }.onFailure {
                                        // One retired keyset the mint won't serve keys for must not
                                        // sink the recovery of every other keyset at this mint.
                                        Log.w("CashuWalletOps", "NUT-09 restore of keyset $keysetId at $mintUrl failed", it)
                                    }
                            }
                        }
                    }.awaitAll()
            }

        val recovered = mutableListOf<CashuProof>()
        var activeNextCounter = startCounter
        var activeKeysetError: Throwable? = null
        val unscanned = results.filter { it.second.isFailure }.mapTo(LinkedHashSet()) { it.first }
        for ((keysetId, result) in results) {
            if (keysetId == activeKeysetId) {
                result.onSuccess { activeNextCounter = it.nextCounterAfterScan }
                activeKeysetError = result.exceptionOrNull()
            }
            recovered +=
                result
                    .getOrNull()
                    ?.proofs
                    .orEmpty()
                    .map { it.proof }
        }

        if (recovered.isEmpty()) {
            return RecoverableProofs(mintUrl, activeKeysetId, emptyList(), activeNextCounter, activeKeysetError, unscanned)
        }

        // /v1/checkstate filters out proofs that were minted but already
        // melted or sent. Without this, recovered "balance" would include
        // already-spent proofs that the mint would reject at next swap.
        val stateMap = mintOps.checkStates(recovered)
        val unspent =
            recovered.filter { proof ->
                stateMap[proof.secret] == ProofState.UNSPENT && proof.secret !in existingSecrets
            }
        val anyPending = recovered.any { stateMap[it.secret] == ProofState.PENDING }
        return RecoverableProofs(mintUrl, activeKeysetId, unspent, activeNextCounter, activeKeysetError, unscanned, anyPending)
    }

    /**
     * Publish the proofs from a [scanRecoverableProofs] probe as one fresh
     * kind:7375 + a kind:7376 IN history row — the same tail a NUT-09
     * restore or a mint-from-LN uses. No-op (zero outcome) when the probe
     * found nothing.
     *
     * Deliberately does NOT advance any persistent NUT-13 counter: counter
     * bookkeeping belongs to the caller, because recovering from a
     * *foreign* wallet's seed (the wizard moving an old wallet's funds into
     * the main wallet) must not bump THIS wallet's counter for the shared
     * keyset — the recovered proofs are bearer tokens, and the main
     * wallet's own counter only governs the secrets IT derives.
     */
    suspend fun publishRecoveredProofs(recoverable: RecoverableProofs): RestoreOutcome {
        val proofs = recoverable.proofs
        if (proofs.isEmpty()) {
            return RestoreOutcome(
                keysetId = recoverable.keysetId,
                amountRecoveredSats = 0L,
                proofsRecovered = 0,
                nextCounterAfterScan = recoverable.nextCounterAfterScan,
                tokenEvent = null,
                activeKeysetError = recoverable.activeKeysetError,
                unscannedKeysets = recoverable.unscannedKeysets,
                anyPending = recoverable.anyPending,
            )
        }

        val totalSats = proofs.sumOf { it.amount }
        val tokenContent =
            TokenContent(
                mint = recoverable.mintUrl,
                proofs = proofs,
            )
        val tokenEvent = signToken(tokenContent)
        publish(tokenEvent)

        val historyTemplate =
            CashuSpendingHistoryEvent.build(
                direction = SpendingDirection.IN,
                amount = totalSats,
                tokenReferences =
                    listOf(
                        TokenReference(tokenEvent.id, null, TokenReference.MARKER_CREATED),
                    ),
                signer = signer,
            )
        val historyEvent = signer.sign(historyTemplate)
        publish(historyEvent)

        return RestoreOutcome(
            keysetId = recoverable.keysetId,
            amountRecoveredSats = totalSats,
            proofsRecovered = proofs.size,
            nextCounterAfterScan = recoverable.nextCounterAfterScan,
            tokenEvent = tokenEvent,
            activeKeysetError = recoverable.activeKeysetError,
            unscannedKeysets = recoverable.unscannedKeysets,
            anyPending = recoverable.anyPending,
        )
    }

    /**
     * NUT-09 wallet restore — recover proofs the wallet previously
     * minted at [mintUrl] but whose kind:7375 token events have been lost
     * (rogue relay, NIP-09 from a compromised key, fresh device with no
     * cache backup). Convenience composition of [scanRecoverableProofs] +
     * [publishRecoveredProofs]; see those for details.
     *
     * [existingSecrets] is the set of NUT-00 `secret` strings the wallet
     * already holds locally (across all kind:7375 events) — recovered
     * proofs whose secret is already in this set are skipped so re-running
     * doesn't republish duplicates and inflate the balance.
     *
     * Idempotent — re-running after a successful restore returns 0.
     *
     * [seed] is the wallet's own: a scan that missed nothing settles the [unsaved] claims at the mint.
     */
    suspend fun restoreFromMint(
        mintUrl: String,
        seed: ByteArray,
        startCounter: Long = 0L,
        existingSecrets: Set<String> = emptySet(),
    ): RestoreOutcome =
        unsaved.restoring(mintUrl, missedNothing = { it.missedNothing }) {
            publishRecoveredProofs(scanRecoverableProofs(mintUrl, seed, startCounter, existingSecrets))
        }

    /**
     * [restoreFromMint], then bump the persisted NUT-13 counter past every
     * slot the scan confirmed in use — via the [peekCashuCounter] /
     * [reserveCashuCounters] hooks — so a later mint/swap can't reuse one of
     * the recovered secrets. Same advance rule Android's
     * `CashuWalletState.restoreFromMint` applies after its restore, shared
     * here so every front end bumps identically. `reserveCashuCounters` is
     * atomic, so two restores running concurrently can't collide.
     */
    suspend fun restoreFromMintAdvancingCounter(
        mintUrl: String,
        seed: ByteArray,
        startCounter: Long = 0L,
        existingSecrets: Set<String> = emptySet(),
    ): RestoreOutcome {
        val outcome = restoreFromMint(mintUrl, seed, startCounter, existingSecrets)
        advanceCounterTo(outcome.keysetId, outcome.nextCounterAfterScan)
        return outcome
    }

    /**
     * Aligns this install's NUT-13 counter for the active keyset of [mintUrl] with the mint,
     * once per install.
     *
     * The seed is the wallet's and the counter is the install's: a reinstall, or a second
     * device, starts the counter at 0 and derives the outputs the mint signed for the first,
     * so its first swap, melt or mint is refused. Instead of waiting for that, a NUT-09 scan
     * of the keyset from counter 0 moves the counter past every slot the mint has signed for
     * this seed. [isCashuCounterSettled] then spares every later start the scan.
     *
     * The scan publishes nothing. An unspent proof on a signed slot that this wallet does not
     * hold is as likely to be one it gave away as one it lost: the send side of a token shared
     * in a chat and not redeemed yet comes from the same seed. Claiming those on every start
     * would take back what the user sent, and would count twice any proof the wallet holds
     * but has not decrypted or loaded yet, or is writing at this moment. They are counted in
     * [CounterSettlement.Settled.unheldProofs] instead, and "Recover from seed", which the user
     * runs knowing what it does, is what publishes them.
     *
     * Only the active keyset is scanned: it is the only one that ever receives new outputs.
     *
     * Not scanned at all when the counter is already past [SETTLE_SCAN_MAX_COUNTER]: the scan
     * walks every slot below it, and a counter that far is this install's own work. An install
     * that started from 0 is refused at its first spend, long before it gets there. The keyset
     * is marked settled all the same, and [withFreshOutputs] is what protects it.
     *
     * Returns null while the wallet has no seed; the keyset stays unsettled. A mint without
     * NUT-09 is marked settled all the same, since asking again would learn nothing and
     * [withFreshOutputs] is what reports the refusal there. Any other failure is thrown,
     * a rate limit included, and the keyset stays unsettled for the next start.
     */
    suspend fun settleCounter(
        mintUrl: String,
        existingSecrets: Set<String> = emptySet(),
    ): CounterSettlement? {
        val mintOps = ops(mintUrl)
        val keysetId = mintOps.activeKeyset().id
        if (isCashuCounterSettled(keysetId)) return CounterSettlement.AlreadySettled(keysetId)
        if (peekCashuCounter(keysetId) > SETTLE_SCAN_MAX_COUNTER) {
            markCashuCounterSettled(keysetId)
            Log.i("CashuWalletOps") { "NUT-13 counter for $keysetId at $mintUrl is past $SETTLE_SCAN_MAX_COUNTER already: this install's own, left as it is" }
            return CounterSettlement.Trusted(keysetId)
        }
        val seed = seedForRestore() ?: return null
        val scanned =
            try {
                mintOps.restore(seed = seed, keysetId = keysetId, startCounter = 0L)
            } catch (e: MintHttpException) {
                if (!e.isRestoreUnavailable()) throw e
                markCashuCounterSettled(keysetId)
                Log.i("CashuWalletOps", "NUT-09 scan of $mintUrl unavailable: the NUT-13 counter for $keysetId stays this install's own", e)
                return CounterSettlement.Unsupported(keysetId)
            }
        val counterBefore = peekCashuCounter(keysetId)
        advanceCounterTo(keysetId, scanned.nextCounterAfterScan)
        markCashuCounterSettled(keysetId)

        // Only a count for the report: what "Recover from seed" would find here. Best-effort,
        // since the counter is already where it has to be.
        val unheld = scanned.proofs.map { it.proof }.filter { it.secret !in existingSecrets }
        val unheldUnspent =
            if (unheld.isEmpty()) {
                emptyList()
            } else {
                runCatchingCancellable { mintOps.checkStates(unheld) }
                    .onFailure { Log.w("CashuWalletOps", "NUT-07 count after settling $keysetId at $mintUrl failed", it) }
                    .getOrNull()
                    ?.let { states -> unheld.filter { states[it.secret] == ProofState.UNSPENT } }
                    .orEmpty()
            }
        Log.i("CashuWalletOps") {
            "Settled the NUT-13 counter for $keysetId at $mintUrl: $counterBefore -> ${peekCashuCounter(keysetId)}, " +
                "${unheldUnspent.size} unspent proof(s) on signed slots this wallet does not hold"
        }
        return CounterSettlement.Settled(
            keysetId = keysetId,
            slotsSkipped = peekCashuCounter(keysetId) - counterBefore,
            unheldProofs = unheldUnspent.size,
            unheldSats = unheldUnspent.sumOf { it.amount },
        )
    }

    companion object {
        /**
         * How far to rewind the persisted counter when looking for proofs
         * the mint already signed but we never published. A previous mint
         * call reserves contiguous slots ending at the current counter,
         * and a typical receive splits into <= 16 power-of-two outputs;
         * 32 is a comfortable upper bound that still keeps the restore
         * cheap (one /v1/restore batch).
         */
        private const val DEFAULT_RESTORE_SCAN_BACK: Long = 32L

        /**
         * How far below the persisted counter [skipSignedSlots] starts its NUT-09 scan. A
         * refused request's own slots end right below the counter, and the scan runs on from
         * there until the mint answers three empty batches, so this only has to reach back
         * past the slots of one request: a swap or melt blinds a handful of outputs.
         */
        private const val REUSED_OUTPUT_SCAN_BACK: Long = 32L

        /**
         * Up to where [settleCounter] scans a keyset from 0. The walk is one `/v1/restore` per
         * batch of counters (as few as 15 on a keyset with every denomination), so a counter in
         * the thousands would mean a thousand-odd requests at the first start after an upgrade;
         * past this many slots the counter is the install's own, and the scan is skipped.
         */
        private const val SETTLE_SCAN_MAX_COUNTER: Long = 512L

        /**
         * How many of a mint's keysets [scanRecoverableProofs] walks at once.
         * Small on purpose: the walks are read-only but each one issues a
         * series of large `/v1/restore` bodies, and a recovery is not worth
         * tripping a mint's rate limiter over.
         */
        private const val RESTORE_KEYSET_CONCURRENCY: Int = 3

        /**
         * Most inputs one nutzap redeem swap carries. Mints cap inputs per request (nutshell's
         * default is 1000); staying well under keeps a large backlog from being refused whole,
         * and costs at most one extra rounded-up fee per chunk.
         */
        const val MAX_PROOFS_PER_SWAP: Int = 100
    }

    /**
     * Builds and signs a kind:7375 from [content], and hands the plaintext to [onTokenBuilt]
     * under the signed event's id before the caller publishes it, so the relays' echo is
     * already decrypted. After signing, so a denied sign leaves no secrets in the host's
     * cache, and a remote signer that sets its own `created_at` still gets a hit.
     */
    private suspend fun signToken(content: TokenContent): CashuTokenEvent = signer.sign(CashuTokenEvent.build(content, signer)).also { onTokenBuilt(it.id, content) }
}

/** Result of a keyset migration. See [CashuWalletOps.migrateToActiveKeyset]. */
data class MigrationResult(
    val amountMigrated: Long,
    val proofsMigrated: Int,
)

/**
 * Unpublished result of a NUT-09 scan. See [CashuWalletOps.scanRecoverableProofs].
 * [proofs] are the UNSPENT, not-already-held proofs ready to be adopted into
 * the wallet via [CashuWalletOps.publishRecoveredProofs]; [amountSats] sums them.
 */
data class RecoverableProofs(
    val mintUrl: String,
    val keysetId: String,
    val proofs: List<CashuProof>,
    val nextCounterAfterScan: Long,
    /**
     * Why the scan of the active keyset [keysetId] failed, or null when it ran. Then
     * [nextCounterAfterScan] learned nothing, and the counter is not aligned with the mint.
     */
    val activeKeysetError: Throwable? = null,
    /** The keysets, the active one included, whose scan failed: [proofs] says nothing about them. */
    val unscannedKeysets: Set<String> = emptySet(),
    /** Some of the wallet's proofs are in a melt the mint has not decided: it may give them back, or a refund. */
    val anyPending: Boolean = false,
) {
    val amountSats: Long get() = proofs.sumOf { it.amount }
    val isEmpty: Boolean get() = proofs.isEmpty()
}

/** Result of a NUT-09 wallet restore. See [CashuWalletOps.restoreFromMint]. */
data class RestoreOutcome(
    val keysetId: String,
    val amountRecoveredSats: Long,
    val proofsRecovered: Int,
    val nextCounterAfterScan: Long,
    val tokenEvent: CashuTokenEvent?,
    /** See [RecoverableProofs.activeKeysetError]: the active keyset was not scanned, so nothing here aligns its counter. */
    val activeKeysetError: Throwable? = null,
    /** See [RecoverableProofs.unscannedKeysets]. */
    val unscannedKeysets: Set<String> = emptySet(),
    /** See [RecoverableProofs.anyPending]. */
    val anyPending: Boolean = false,
) {
    /** Nothing the mint signed for the seed is left to find there, now or later. */
    val missedNothing: Boolean get() = unscannedKeysets.isEmpty() && !anyPending
}

/** What [CashuWalletOps.settleCounter] did with the counter of one keyset, [keysetId]. */
sealed class CounterSettlement {
    abstract val keysetId: String

    /** Aligned by an earlier start. The mint was not asked. */
    class AlreadySettled(
        override val keysetId: String,
    ) : CounterSettlement()

    /** The mint gives no NUT-09 restore, so nothing was aligned. Marked all the same. */
    class Unsupported(
        override val keysetId: String,
    ) : CounterSettlement()

    /** The counter was too far along to be a fresh install's, so it was not scanned. Marked. */
    class Trusted(
        override val keysetId: String,
    ) : CounterSettlement()

    /**
     * Aligned now: the counter skipped [slotsSkipped] slots the mint had signed. Of the proofs
     * on them, [unheldProofs] are unspent and not in this wallet, worth [unheldSats]: lost
     * change, or ecash the user sent and nobody redeemed yet. Nothing was published; "Recover
     * from seed" claims them.
     */
    class Settled(
        override val keysetId: String,
        val slotsSkipped: Long,
        val unheldProofs: Int,
        val unheldSats: Long,
    ) : CounterSettlement()
}

/** Names a spend or a claim of [proofs] in [CashuWalletOps.unsaved]: the same proofs tried again are the same claim. */
private fun claimId(proofs: List<CashuProof>): String =
    sha256(
        proofs
            .map { it.secret }
            .sorted()
            .joinToString("\n")
            .encodeToByteArray(),
    ).toHexKey()

/** Drop the leading parity byte if present so two pubkeys can be compared. */
private fun String.lastHex64(): String = if (length == 66) substring(2) else this

/**
 * Index the given private keys by their 32-byte x-only pubkey hex, skipping
 * blanks. Used by [CashuWalletOps.redeemToken] to resolve which of our keys (if
 * any) unlocks a P2PK proof, comparing against the lock's x-only `data`.
 */
private fun p2pkKeyIndex(vararg privKeysHex: String?): Map<String, String> =
    buildMap {
        privKeysHex.forEach { hex ->
            if (!hex.isNullOrBlank()) {
                // toHexKey() emits lowercase, matching the lowercased x-only the
                // resolver is queried with (see P2PKRedeem.xOnly).
                val xOnly =
                    Secp256k1InstanceKotlin
                        .compressedPubKeyFor(hex.hexToByteArray())
                        .toHexKey()
                        .lastHex64()
                put(xOnly, hex)
            }
        }
    }

/**
 * Pre-flight a token's proofs against the keys we hold: throws
 * [P2PKUnredeemableException] (naming the offending lock) if any P2PK-locked
 * proof can't be signed. Callers redeem a multi-group token one group at a time,
 * each swapping + publishing, so checking every group up front avoids redeeming
 * some and then failing on an unsignable one — mirroring the unknown-mint
 * pre-check. Plain (unlocked) proofs are ignored.
 */
fun requireP2pkRedeemable(
    proofs: List<CashuProof>,
    walletP2pkPrivkeyHex: String?,
    identityPrivkeyHex: String?,
) {
    val signingKeys = p2pkKeyIndex(walletP2pkPrivkeyHex, identityPrivkeyHex)
    firstUnsignableP2pkLock(proofs) { signingKeys[it] }?.let { throw P2PKUnredeemableException(it) }
}

/** Catches mint HTTP / protocol errors and surfaces their detail message. */
fun describeMintError(e: Throwable): String =
    when (e) {
        is P2PKUnredeemableException -> "This ecash is locked to a public key this wallet can't sign for."
        is MintHttpException -> "Mint error (HTTP ${e.httpStatus}): ${e.detail ?: e.message}"
        is MintProtocolException -> "Mint refused: ${e.message}"
        else -> e.message ?: e::class.simpleName ?: "Unknown error"
    }

/**
 * Error text for the redeem-token flow. Adds context [describeMintError] can't:
 * when a token is P2PK-locked to the user's own [identityPubKeyHex] but we
 * couldn't sign for it, it means the current signer is a bunker/external one
 * that can't produce a raw witness — so point the user at claiming it elsewhere.
 * Falls back to [describeMintError] for everything else.
 */
fun describeRedeemError(
    e: Throwable,
    identityPubKeyHex: String?,
): String =
    if (e is P2PKUnredeemableException) {
        val lock = e.lockPubKeyHex.lastHex64()
        if (identityPubKeyHex != null && lock.equals(identityPubKeyHex.lastHex64(), ignoreCase = true)) {
            "This ecash is locked to your Nostr identity key, which the current login can't sign for " +
                "(only a local key / nsec login can). Import your nsec into a Cashu wallet to claim it."
        } else {
            "This ecash is locked to a public key you don't control (${lock.take(12)}…) and can't be claimed here."
        }
    } else {
        describeMintError(e)
    }

/** A decrypted, unspent token event ready to be spent. */
data class TokenEntry(
    val event: CashuTokenEvent,
    val content: TokenContent,
)

@Serializable
private data class NutzapProofJson(
    val id: String,
    val amount: Long,
    val secret: String,
    @SerialName("C") val c: String,
    val witness: String? = null,
    /**
     * NUT-12 DLEQ tuple — `(e, s, r)` where `r` is the original
     * blinding factor the sender's wallet used at mint time. Carried
     * along the nutzap so the recipient can verify the proof against
     * the mint's keyset key WITHOUT a mint round-trip (Carol
     * verification). Optional — older sender wallets omit it; we then
     * fall back to spend-time validation.
     */
    val dleq: NutzapDleqJson? = null,
)

@Serializable
private data class NutzapDleqJson(
    val e: String,
    val s: String,
    val r: String? = null,
)

private val nutzapProofJson =
    Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

data class CreatedWallet(
    val walletEvent: CashuWalletEvent,
    val nutzapInfo: NutzapInfoEvent,
    val p2pkPrivkeyHex: String,
    val p2pkPubkeyHex: String,
)

data class MintQuoteStarted(
    val quoteEvent: CashuMintQuoteEvent,
    val mintQuote: MintQuoteBolt11ResponseDto,
    val invoice: String,
)

data class MintCompleted(
    val tokenEvent: CashuTokenEvent,
    val historyEvent: CashuSpendingHistoryEvent,
    val mintedAmount: Long,
)

data class MeltCompleted(
    val preimage: String?,
    val paidAmount: Long,
    val fees: Long,
    val historyEvent: CashuSpendingHistoryEvent,
    val deleteEvent: DeletionRequestEvent,
    val newTokenEvent: CashuTokenEvent?,
    /** The pre-swap keep event, when a swap-down ran before the melt. */
    val prePaidChangeEvent: CashuTokenEvent? = null,
)

data class SendTokenCompleted(
    val cashuToken: String,
    val amount: Long,
    val deleteEvent: DeletionRequestEvent,
    val keepEvent: CashuTokenEvent?,
    val historyEvent: CashuSpendingHistoryEvent,
)

/**
 * A mint URL in the one spelling nutzap grouping and the wallet's mint list compare by: trimmed,
 * no trailing slash, scheme and host lowercased. The path keeps its case, since some mints serve
 * several units under case-sensitive paths (`https://mint.minibits.cash/Bitcoin`).
 */
fun normalizeMintUrl(url: String): String {
    val trimmed = url.trim().trimEnd('/')
    val schemeEnd = trimmed.indexOf("://")
    if (schemeEnd <= 0) return trimmed
    val hostEnd = trimmed.indexOf('/', schemeEnd + 3).let { if (it < 0) trimmed.length else it }
    return trimmed.substring(0, hostEnd).lowercase() + trimmed.substring(hostEnd)
}

/**
 * Whether this mint error refuses the swap's inputs, so narrowing the batch down can help.
 *
 * NUT-00 has mints report every protocol error as HTTP 400 with a numeric `code` (nutshell also
 * answers request validation with 422). Any other status (401/403 auth, 404, 408, 429, 5xx) is
 * about the request or the mint, not one nutzap. So are two 400 codes: 3xxxx, NUT-21/22
 * authentication, and 11002, "transaction not balanced", our fee disagreeing with the mint's,
 * which no split of the batch fixes. Answering those with more requests only adds load.
 *
 * Nor is it a refusal of the outputs ([refusesSignedOutputs]): that is about this install's
 * counter, which [CashuWalletOps.swapNutzaps] has already retried, and says nothing about any
 * nutzap in the batch.
 */
private fun MintHttpException.refusesTheInputs(): Boolean {
    if (refusesSignedOutputs()) return false
    if (httpStatus != 400 && httpStatus != 422) return false
    val c = code ?: return true
    return c !in 30000..39999 && c != 11002
}

/**
 * Whether this mint error refuses the request's *outputs* for being ones it signed before.
 *
 * NUT-13 derives a blinded message from (seed, keyset, counter), and the counter is stored per
 * install, so a reinstall or a second device presents the first install's outputs again. Every
 * endpoint that signs answers the same way, and signs nothing: cdk-mintd up to 0.18
 * 11008 `Duplicate outputs`, since 11003 `Blinded Message is already signed`; Nutshell 11003
 * `outputs already signed`, and 10002 `outputs have already been signed before.` before the
 * NUT-00 renumbering. NUT-00 has 11003 "Outputs already signed" and 11008 "Duplicate outputs
 * provided". 11004 is the
 * same blinded message while another request for it is still being processed, which is another
 * install spending at the same moment: not retryable as is either. The codes come first; the
 * text is for a mint that answers without one.
 */
private fun MintHttpException.refusesSignedOutputs(): Boolean {
    if (code == 11003 || code == 11004 || code == 11008) return true
    val text = detail?.lowercase() ?: message.orEmpty().lowercase()
    // Nutshell before the NUT-00 renumbering: 10002, "outputs have already been signed before."
    return "already signed" in text || "already been signed" in text || "duplicate output" in text
}

/**
 * cdk-mintd 0.18 answers a mint request whose outputs it signed before with 20006 "Invoice
 * already paid or pending": the unique key on its signatures table fails, and it reports every
 * duplicate row of that request that way. Its swap and melt answer "Duplicate outputs". A mint
 * quote that really was issued is 20002, so on `/v1/mint` this answer is the outputs.
 */
private fun MintHttpException.isCdkMintOutputRefusal(): Boolean = code == 20006 && detail?.contains("already paid or pending") == true

/**
 * Whether the mint gives [CashuWalletOps.settleCounter] no NUT-09 restore to scan with: the
 * route is missing (404, 405, 501), or the mint declined it as not allowed (Nutshell's 10000
 * for a nut that is switched off). Not a rate limit (429): that passes, and the next start
 * scans again.
 */
private fun MintHttpException.isRestoreUnavailable(): Boolean = httpStatus == 404 || httpStatus == 405 || httpStatus == 501 || code == 10000

/**
 * True when the mint reports the mint quote no longer exists: its bolt11 expired unpaid, or an
 * earlier session issued the proofs and the kind:5 of the kind:7374 didn't land. Either way the
 * kind:7374 should go instead of staying in the pending list.
 */
fun Throwable.isMintQuoteGone(): Boolean {
    if (this !is MintHttpException) return false
    if (httpStatus == 404) return true
    // Most cashu mints return 400 with `detail: "quote not found"`: match by substring to cover
    // phrasing variants ("quote not found", "Quote does not exist", etc.).
    val text = detail?.lowercase() ?: return false
    return "quote" in text && ("not found" in text || "does not exist" in text || "unknown" in text)
}

/** A nutzap that passed [CashuWalletOps.prepareNutzap]: its mint and its parsed, P2PK-locked proofs. */
class PreparedNutzap(
    val nutzap: NutzapEvent,
    /** Normalized with [normalizeMintUrl]. */
    val mintUrl: String,
    val proofs: List<CashuProof>,
)

/** One swap of [CashuWalletOps.redeemNutzaps]: the nutzaps it covered and the events it published. */
class RedeemedNutzaps(
    val nutzaps: List<NutzapEvent>,
    val completed: RedeemCompleted,
)

/**
 * Nutzaps whose swap went through, so their proofs are spent at the mint, but whose new proofs
 * could not be published (a signer or relay failure). Retrying would only get "already spent";
 * the proofs come back with a NUT-13 restore from the wallet seed.
 */
class SwappedNotSaved(
    val nutzaps: List<NutzapEvent>,
    val mintUrl: String,
    val amount: Long,
    val error: Exception,
)

/** What [CashuWalletOps.redeemNutzaps] did with each nutzap it was given. */
class NutzapRedemption(
    /** One entry per successful swap. */
    val redeemed: List<RedeemedNutzaps>,
    /**
     * Final, never retryable as they are: wrong lock, no mint tag, malformed proofs, a failed
     * NUT-12 check, or already spent at the mint. Value is the reason.
     */
    val unredeemable: Map<NutzapEvent, String>,
    /** Worth no more than the mint's input fee, even swapped together with the rest of their mint. Nothing was spent. */
    val belowFee: List<NutzapEvent>,
    /** Spent at the mint but not saved; see [SwappedNotSaved]. Must not be retried. */
    val notSaved: List<SwappedNotSaved>,
    /** The mint or the network failed; may succeed later. */
    val failed: Map<NutzapEvent, Exception>,
)

private class NutzapRedemptionBuilder {
    val redeemed = ArrayList<RedeemedNutzaps>()
    val unredeemable = LinkedHashMap<NutzapEvent, String>()
    val belowFee = ArrayList<NutzapEvent>()
    val notSaved = ArrayList<SwappedNotSaved>()
    val failed = LinkedHashMap<NutzapEvent, Exception>()

    fun build() = NutzapRedemption(redeemed, unredeemable, belowFee, notSaved, failed)
}

/** No relay took [event], a wallet definition: the edit stopped there, so nothing after it went out. */
class WalletNotPublishedException(
    val event: Event,
) : Exception("no relay took the wallet's kind:${event.kind}")

data class RedeemCompleted(
    val amount: Long,
    val tokenEvent: CashuTokenEvent,
    val historyEvent: CashuSpendingHistoryEvent,
    val rawToken: String,
)

data class NutzapSent(
    val nutzapEvent: NutzapEvent,
    val keepEvent: CashuTokenEvent?,
    val deleteEvent: DeletionRequestEvent,
    val historyEvent: CashuSpendingHistoryEvent,
    val amount: Long,
)

/** What [CashuWalletOps.salvageAbortedSpend] managed to persist after an aborted spend. */
private class SalvageOutcome(
    /** True when every change proof is visible to the wallet again (published, or none were pending). */
    val changeRecovered: Boolean,
    /** Sats held by change events the wallet can see once the salvage finished. */
    val recoveredSats: Long,
    /**
     * Sats of change the salvage set out to publish, whether or not it managed: what the spend
     * still held when it was aborted. When [changeRecovered] is false, these come back only
     * via NUT-09 "Recover from seed".
     */
    val pendingChangeSats: Long,
)

/** A nutzap whose mint swap succeeded but whose Nostr events could not be signed or published. */
class NutzapSendAbortedException(
    /** What was saved and what was not: the UI words this, the message is for the log. */
    val notice: NutzapNotice.SendAborted,
    cause: Throwable,
) : Exception(notice.logMessage(), cause)

/**
 * The notice a failed nutzap send stands for. An aborted send carries its own, which says
 * whether the nutzap went out: shown as a plain mint failure, one that did would invite
 * zapping again.
 */
fun Throwable.toNutzapNotice(): NutzapNotice = (this as? NutzapSendAbortedException)?.notice ?: NutzapNotice.MintFailed(describeMintError(this))

/** The English log text of an aborted nutzap send; the screen words the notice instead. */
private fun NutzapNotice.SendAborted.logMessage(): String =
    if (sent) {
        "The nutzap of $amountSats sats was sent, but recording it in the wallet failed" +
            (if (returnedSats > 0L) "; the change ($returnedSats sats) was rolled back" else "") +
            salvageLog(recoverableFromSeedSats)
    } else {
        "The nutzap of $amountSats sats was not sent (signing or publishing was denied). " +
            "Of the ${returnedSats + unrecoverableSats + recoverableFromSeedSats} sats the mint took: " +
            listOfNotNull(
                returnedSats.takeIf { it > 0L }?.let { "$it sats were rolled back into the wallet" },
                unrecoverableSats.takeIf { it > 0L }?.let { "$it sats locked to the recipient were spent at the mint and could not be recovered" },
            ).joinToString("; ") +
            salvageLog(recoverableFromSeedSats)
    }

/** A melt whose invoice was paid but whose change and records could not be signed or published. */
class MeltRecordAbortedException(
    /** The payment DID happen; only the wallet's bookkeeping failed. */
    val failure: CashuMeltNotice.PaidUnrecorded,
    cause: Throwable?,
) : Exception(failure.describe(), cause)

/**
 * A melt that never paid its invoice. The mint either refused the melt or the failure
 * happened before anything was spent, and every proof the wallet could still see has been
 * re-published, so the balance is intact. Callers may safely retry the payment through
 * another rail — throwing this type is the ops layer's promise that retrying cannot pay
 * the same invoice twice. [failure] says which, for the UI.
 */
class MeltNotPaidException(
    val failure: CashuMeltNotice,
    cause: Throwable? = null,
) : Exception(failure.describe(), cause)

/**
 * A melt that was aborted between the pre-swap (which consumed the source proofs at the
 * mint) and the melt itself — typically the user denied the pre-swap keep-event sign on a
 * NIP-46 signer. [CashuWalletOps.salvageAbortedSpend] rolled the swap's outputs back into
 * the wallet first. The invoice was not paid, but the failure was the user's own denial,
 * so callers should not silently retry elsewhere.
 */
class MeltAbortedException(
    val failure: CashuMeltNotice.Aborted,
    cause: Throwable?,
) : Exception(failure.describe(), cause)

/**
 * A melt whose outcome the wallet could not learn: the mint reported it PENDING, answered with
 * a server error, or never answered. The invoice may still be paid, so callers must not pay it
 * through another rail; the wallet's proofs are left visible, and the NUT-07 scrub settles them
 * once the mint decides.
 */
class MeltUnconfirmedException(
    val failure: CashuMeltNotice.Unconfirmed,
    cause: Throwable?,
) : Exception(failure.describe(), cause)

/**
 * Whether this melt failure is the mint saying no: a 4xx answer, or a melt it reports UNPAID.
 * A PENDING melt, a 5xx (a proxy timing out on a mint that is still paying) and anything that
 * is not an answer from the mint (a timeout, a dropped connection) are not.
 */
internal fun Throwable.isMeltDeclined(): Boolean =
    when (this) {
        // A 4xx is a refusal, except for the answers that say a payment is under way or done
        // (11002 proofs pending, 11004 outputs pending, 20005 quote pending, 20006 invoice
        // already paid) and for a proxy giving up on a mint that may still be paying (408, 499).
        is MintHttpException -> {
            httpStatus in 400..499 &&
                httpStatus != 408 &&
                httpStatus != 499 &&
                code !in MELT_IN_FLIGHT_CODES &&
                detail?.lowercase()?.let { "pending" in it || "already paid" in it } != true
        }

        // CashuMintOperations.meltProofs: "Melt not completed (state=...)".
        is MintProtocolException -> {
            message?.contains("state=UNPAID") == true
        }

        // meltProofs' own check that the inputs cover the quote ("Inputs total X < required
        // Y"), made before anything is sent.
        is IllegalArgumentException -> {
            true
        }

        else -> {
            false
        }
    }

/** NUT-00 codes a melt can be answered with while its payment is under way or already done. */
private val MELT_IN_FLIGHT_CODES = setOf(11002, 11004, 20005, 20006)

/** The [CashuMeltNotice] a melt exception carries, or null for any other exception. */
val Throwable.cashuMeltNotice: CashuMeltNotice?
    get() =
        when (this) {
            is MeltNotPaidException -> failure
            is MeltAbortedException -> failure
            is MeltRecordAbortedException -> failure
            is MeltUnconfirmedException -> failure
            else -> null
        }

/** The [CashuMeltNotice] an exception thrown around a melt stands for; anything else is [CashuMeltNotice.Failed]. */
fun Throwable.toCashuMeltNotice(): CashuMeltNotice = cashuMeltNotice ?: CashuMeltNotice.Failed(describeMintError(this))

/**
 * How a melt that failed with this exception ended for a payment screen: an invoice the
 * mint settled before the wallet's recording failed is [CashuMeltOutcome.PaidUnrecorded]
 * — paying again would pay the recipient twice —, one whose outcome the mint never
 * confirmed is [CashuMeltOutcome.Unconfirmed], and anything else is
 * [CashuMeltOutcome.NotPaid]. A cancellation is not a failure; callers rethrow it first.
 */
fun Throwable.toCashuMeltOutcome(): CashuMeltOutcome =
    when (this) {
        is MeltRecordAbortedException -> CashuMeltOutcome.PaidUnrecorded(failure)
        is MeltUnconfirmedException -> CashuMeltOutcome.Unconfirmed(failure)
        else -> CashuMeltOutcome.NotPaid(toCashuMeltNotice())
    }

private fun salvageLog(recoverableFromSeedSats: Long): String =
    if (recoverableFromSeedSats > 0L) {
        "; run Recover from seed in the Cashu wallet settings to reclaim the $recoverableFromSeedSats sats."
    } else {
        "."
    }

/** English text of a melt failure, for logs and for callers that have no screen; `UserNoticeText` words the notice instead. */
fun CashuMeltNotice.describe(): String =
    when (this) {
        is CashuMeltNotice.CannotFund -> {
            if (heldSats == null) {
                "The cashu wallet can't cover this invoice with fee head-room"
            } else {
                "Insufficient unspent proofs: the wallet holds $heldSats sat, the payment needs $neededSats sat"
            }
        }

        is CashuMeltNotice.NoQuote -> {
            "The mint would not quote the invoice ($detail)"
        }

        is CashuMeltNotice.WrongQuote -> {
            "The mint quoted $quotedSats sats for an $invoiceSats-sat invoice; refusing to melt"
        }

        is CashuMeltNotice.FeeTooHigh -> {
            "The mint wants $feeSats sats of fees for an $invoiceSats-sat invoice; allowing at most $maxFeeSats"
        }

        is CashuMeltNotice.Refused -> {
            "The mint did not pay the invoice ($detail)"
        }

        is CashuMeltNotice.Refunded -> {
            "The mint did not pay the invoice and $returnedSats sats were returned to the wallet ($detail)"
        }

        is CashuMeltNotice.Aborted -> {
            if (recoverableFromSeedSats == 0L) {
                "The Lightning invoice was NOT paid: signing or publishing was denied, and the swap's " +
                    "$returnedSats sats were rolled back into the wallet."
            } else {
                "The Lightning invoice was NOT paid: signing or publishing was denied and the wallet's recovery " +
                    "events were denied too" + salvageLog(recoverableFromSeedSats)
            }
        }

        is CashuMeltNotice.Unconfirmed -> {
            "The mint has not confirmed whether the invoice was paid ($detail); do not pay it again until it does" +
                salvageLog(unrecordedSats)
        }

        is CashuMeltNotice.PaidUnrecorded -> {
            "The Lightning invoice was paid ($paidSats sats), but recording it in the wallet failed" + salvageLog(recoverableFromSeedSats)
        }

        is CashuMeltNotice.Failed -> {
            detail
        }
    }
