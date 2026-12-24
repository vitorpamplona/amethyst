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
package com.vitorpamplona.amethyst.commons.model

import com.vitorpamplona.amethyst.commons.model.Bolt12ZapFailure
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcSignerState
import com.vitorpamplona.amethyst.commons.model.payments.PaymentOrder
import com.vitorpamplona.amethyst.commons.onchain.OnchainZapSendError
import com.vitorpamplona.amethyst.commons.onchain.OnchainZapSendResult
import com.vitorpamplona.amethyst.commons.onchain.OnchainZapSendStage
import com.vitorpamplona.amethyst.commons.onchain.OnchainZapSender
import com.vitorpamplona.amethyst.commons.onchain.OnchainZapShare
import com.vitorpamplona.amethyst.commons.service.zaps.Bolt12ZapSender
import com.vitorpamplona.amethyst.commons.service.zaps.ZapContext
import com.vitorpamplona.amethyst.commons.service.zaps.ZapPlanner
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip47WalletConnect.Nip47WalletConnect
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcErrorCode
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Request
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Response
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.verify.Bolt12ZapValidation
import com.vitorpamplona.quartz.nipBCOnchainZaps.silentpayments.SilentPaymentAddress
import com.vitorpamplona.quartz.utils.BigDecimal
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

private const val ONCHAIN_BACKEND_NOT_CONFIGURED = "Bitcoin chain backend is not configured"

/**
 * Zap and payment orchestration for an [Account]: NIP-57 zap requests, NIP-47
 * NWC wallet requests (with spoof tracking), NIP-B1 BOLT12 zaps, and NIP-BC
 * onchain zaps/sends. Event building lives in the commons ZapPlanner/
 * Bolt12ZapActions; this class wires wallet selection, signing, and relay
 * routing to the account.
 */
class AccountZapActions(
    private val account: Account,
) {
    /** The [ZapContext] [ZapPlanner] builds this account's zap requests over; amy builds them over its own. */
    val zapContext: ZapContext by lazy { AccountZapContext(account) }

    suspend fun createZapRequestFor(
        event: Event,
        pollOption: Int?,
        message: String = "",
        zapType: ZapReceiptEvent.ZapType,
        toUser: User?,
        additionalRelays: Set<NormalizedRelayUrl>? = null,
        amountMillisats: Long? = null,
        lnurl: String? = null,
    ) = ZapRequestEvent.create(
        zappedEvent = event,
        // Where the provider should publish the receipt (ZapPlanner.eventReceiptRelays). Zapping group
        // content pins that to the room's host relay: the receipt belongs where the message it pays for
        // lives, so the room can show it and the recipient's group query can find it. Everything else
        // keeps the ordinary NIP-65 inbox routing. The recipient's and the author's inboxes join either.
        relays = ZapPlanner.eventReceiptRelays(event, toUser?.pubkeyHex, zapContext, additionalRelays ?: emptySet()),
        signer = account.signer,
        pollOption = pollOption,
        message = message,
        zapType = zapType,
        toUserPubHex = toUser?.pubkeyHex,
        amountMillisats = amountMillisats,
        lnurl = lnurl,
    )

    suspend fun calculateIfNoteWasZappedByAccount(
        zappedNote: Note?,
        afterTimeInSeconds: Long,
    ): Boolean = zappedNote?.isZappedBy(account.userProfile(), afterTimeInSeconds, account) == true

    suspend fun calculateZappedAmount(zappedNote: Note): BigDecimal = zappedNote.zappedAmountWithNWCPayments(account.nip47SignerState, account.userProfile())

    suspend fun sendNwcRequest(
        request: Request,
        onTimeout: () -> Unit = {},
        onResponse: (Response?) -> Unit,
    ) {
        val (event, relay) = account.nip47SignerState.sendNwcRequest(request, onTimeout, onResponse)
        account.client.publish(event, setOf(relay))
    }

    suspend fun sendNwcRequestToWallet(
        walletUri: Nip47WalletConnect.Nip47URINorm,
        request: Request,
        onTimeout: () -> Unit = {},
        onResponse: (Response?) -> Unit,
    ): HexKey {
        val (event, relay) = account.nip47SignerState.sendNwcRequestToWallet(walletUri, request, onTimeout, onResponse)
        account.client.publish(event, setOf(relay))
        return event.id
    }

    /**
     * Number of spoofed (wrong-author) NIP-47 replies that have arrived for
     * the given request id. 0 if the request is unknown or already resolved.
     */
    fun nwcSpoofAttempts(requestId: HexKey): Int = LocalCache.paymentTracker.spoofAttemptsFor(requestId)

    /**
     * Removes a pending NIP-47 request from the tracker. Call this when the
     * UI gives up waiting (timeout) so the entry doesn't stick around.
     */
    fun cleanupNwcRequest(requestId: HexKey) = LocalCache.paymentTracker.cleanup(requestId)

    /**
     * @param onTimeout invoked when no kind-23195 reply arrives before
     *   [NwcSignerState.NWC_RESPONSE_TIMEOUT_MS]. Pass one on any path with a user
     *   watching: without it a response lost in transit is indistinguishable from
     *   the action never having happened.
     */
    suspend fun sendZapPaymentRequestFor(
        bolt11: String,
        zappedNote: Note?,
        onTimeout: () -> Unit = {},
        metadata: Map<String, Any?>? = null,
        walletUri: Nip47WalletConnect.Nip47URINorm? = account.nip47SignerState.defaultWalletUri.value,
        onResponse: (Response?) -> Unit,
    ) {
        val (event, relay) = account.nip47SignerState.sendZapPaymentRequestFor(bolt11, zappedNote, onTimeout, metadata, walletUri, onResponse)
        account.client.publish(event, setOf(relay))
    }

    /**
     * Sends a `pay_invoice` for [bolt11] to the NWC wallet at [walletUri] and waits for its
     * answer: the reply, or [NwcReply.TimedOut] once [NwcSignerState.NWC_RESPONSE_TIMEOUT_MS]
     * passes without one. Throws only when the request could not be built, signed or sent, so
     * nothing reached the wallet. Every payment that needs an NWC wallet's answer waits here.
     */
    suspend fun payInvoiceOverNwc(
        bolt11: String,
        walletUri: Nip47WalletConnect.Nip47URINorm,
        zappedNote: Note? = null,
        metadata: Map<String, Any?>? = null,
    ): NwcReply {
        val reply = CompletableDeferred<NwcReply>()
        sendZapPaymentRequestFor(
            bolt11 = bolt11,
            zappedNote = zappedNote,
            onTimeout = { reply.complete(NwcReply.TimedOut) },
            metadata = metadata,
            walletUri = walletUri,
            onResponse = { reply.complete(NwcReply.Answered(it)) },
        )
        return reply.await()
    }

    /**
     * The NWC wallet that pays a BOLT12 offer ([PaymentOrder.bolt12Payer]): the first
     * Lightning payer when it can, so a recipient who also takes BOLT11 is paid as the user
     * ranked the order; when the offer is the recipient's only Lightning route
     * ([recipientTakesBolt11] false), the first wallet in the order that can. A wallet can
     * when it advertises the nwc#2 `pay` method, the rail a BOLT12 zap needs to obtain a
     * payer proof, read from its cached kind:13194 info event; a missing one reads as no `pay`.
     */
    fun bolt12Wallet(recipientTakesBolt11: Boolean): Nip47WalletConnect.Nip47URINorm? = PaymentOrder.bolt12Payer(account.settings.paymentRoutes(), recipientTakesBolt11) { paysOffers(it.uri) }?.uri

    private fun paysOffers(uri: Nip47WalletConnect.Nip47URINorm): Boolean =
        account.nip47SignerState.infoCache
            ?.current(uri)
            ?.supportsMethod(NwcMethod.PAY) == true

    /**
     * True when this account can pay a BOLT12 offer at all, from any wallet in the order: the
     * sender-side half of the BOLT12 route; the recipient-side half is a published kind:10058
     * offer. Which wallet pays a given recipient is [bolt12Wallet]'s call.
     */
    fun canZapViaBolt12(): Boolean = bolt12Wallet(recipientTakesBolt11 = false) != null

    /**
     * Sends a NIP-B1 BOLT12 zap to [recipientPubKey] over the NWC [wallet] ([bolt12Wallet] picks it).
     *
     * Signs a kind 9737 intent, pays [offer] via the nwc#2 `pay` method with the
     * intent-bound `payer_note`, then — only if the wallet returns a payer proof that
     * validates — builds, self-consumes, and publishes the kind 9736 zap. Validation
     * is the fail-safe: a wallet that drops or misroutes the note yields a proof that
     * fails the binding check, so no invalid receipt is ever published (the payment
     * still happened; [onError] reports [Bolt12ZapFailure.InvalidReceipt]). [zappedEvent] is null for
     * a profile zap. Requires an NWC wallet (see [hasNwcWallet]); BOLT12 zaps have no
     * external-wallet or LNURL fallback because only NWC returns the proof.
     *
     * Outcomes are split by what they say about the money:
     *  - [onNotPaid]: the wallet answered with an error. The wallet does the offer →
     *    invoice exchange itself, so a stale or dead offer lands here too. Whether a
     *    retry is safe depends on the code — `PAYMENT_FAILED` may be a timeout with the
     *    HTLC still in flight — see `Bolt12LightningFallback`.
     *  - [onError]: paid but no valid receipt, or nothing conclusive. Never retry.
     *  - [onTimeout]: the wallet never answered. Unknown state — never retry.
     */
    suspend fun sendBolt12Zap(
        zappedEvent: Event?,
        recipientPubKey: HexKey,
        offer: String,
        amountMillisats: Long,
        message: String,
        zapType: ZapReceiptEvent.ZapType,
        wallet: Nip47WalletConnect.Nip47URINorm,
        // Paid, but no receipt came of it; the caller words it.
        onError: (Bolt12ZapFailure) -> Unit,
        // (code, detail) — the wallet refused or failed the payment; no funds moved.
        onNotPaid: suspend (NwcErrorCode?, String?) -> Unit,
        onTimeout: () -> Unit,
        onProcessed: () -> Unit,
    ) {
        // The intent (a throwaway key for an anonymous zap) and the bound `pay` request, as amy
        // builds them: Bolt12ZapSender. A NONZAP pays the offer and publishes nothing.
        val prepared = Bolt12ZapSender.prepare(account.signer, recipientPubKey, zappedEvent, offer, amountMillisats, message, zapType)

        sendNwcRequestToWallet(wallet, prepared.request, onTimeout) { response ->
            account.scope.launch {
                // try/finally so a failure while assembling/publishing the receipt (e.g. a
                // remote signer error) still steps progress and surfaces an error, instead
                // of vanishing as an uncaught coroutine exception. The payment already
                // settled at this point, so such a failure means "paid, no receipt".
                try {
                    val outcome =
                        Bolt12ZapSender.complete(prepared, response) { zap ->
                            account.cache.bolt12ZapValidator.validate(zap, verifyEventSignature = false) is Bolt12ZapValidation.Valid
                        }
                    when (outcome) {
                        is Bolt12ZapSender.Outcome.Zapped -> {
                            account.cache.justConsumeMyOwnEvent(outcome.zap)
                            account.client.publish(outcome.zap, account.broadcaster.computeRelayListToBroadcast(outcome.zap))
                        }

                        Bolt12ZapSender.Outcome.PaidNonZap -> {}

                        Bolt12ZapSender.Outcome.PaidNoReceipt -> {
                            onError(Bolt12ZapFailure.PaidNoReceipt)
                        }

                        Bolt12ZapSender.Outcome.InvalidReceipt -> {
                            onError(Bolt12ZapFailure.InvalidReceipt)
                        }

                        Bolt12ZapSender.Outcome.Unconfirmed -> {
                            onError(Bolt12ZapFailure.Unconfirmed)
                        }

                        is Bolt12ZapSender.Outcome.NotPaid -> {
                            onNotPaid(outcome.code, outcome.detail)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("Account", "BOLT12 zap receipt assembly failed after payment", e)
                    // A NONZAP has no receipt to fail: its payment either went or was refused above.
                    if (prepared.intent != null) onError(Bolt12ZapFailure.PaidNoReceipt)
                } finally {
                    onProcessed()
                }
            }
        }
    }

    suspend fun createZapRequestFor(
        user: User,
        message: String = "",
        zapType: ZapReceiptEvent.ZapType,
        amountMillisats: Long? = null,
        lnurl: String? = null,
    ): ZapRequestEvent {
        val zapRequest =
            ZapRequestEvent.create(
                userHex = user.pubkeyHex,
                relays = ZapPlanner.profileReceiptRelays(user.pubkeyHex, zapContext),
                signer = account.signer,
                message = message,
                zapType = zapType,
                amountMillisats = amountMillisats,
                lnurl = lnurl,
            )

        account.cache.justConsumeMyOwnEvent(zapRequest)
        return zapRequest
    }

    private fun onchainBackendNotConfigured() =
        OnchainZapSendResult.Failure(
            OnchainZapSendStage.LOADING_UTXOS,
            OnchainZapSendError.BACKEND_NOT_CONFIGURED,
            ONCHAIN_BACKEND_NOT_CONFIGURED,
        )

    /**
     * Send a NIP-BC onchain zap: build a Bitcoin transaction paying the recipient's
     * derived Taproot address, sign it, broadcast it, and publish the kind:8333
     * zap receipt. Pass [zappedEvent] to attribute the zap to a specific event, or
     * leave it null for a profile zap. [maxFeeSats], the fee the user was shown, stops a send
     * whose fee rose since the preview (see [OnchainZapSender.send]).
     */
    suspend fun sendOnchainZap(
        recipientPubKey: HexKey,
        amountSats: Long,
        feeRateSatPerVByte: Double,
        comment: String = "",
        zappedEvent: EventHintBundle<out Event>? = null,
        maxFeeSats: Long? = null,
    ): OnchainZapSendResult {
        val backend =
            account.cache.onchainBackend
                ?: return onchainBackendNotConfigured()
        return runOnchainSend {
            OnchainZapSender
                .send(
                    backend = backend,
                    signer = account.signer,
                    senderPubKey = account.signer.pubKey,
                    recipientPubKey = recipientPubKey,
                    amountSats = amountSats,
                    feeRateSatPerVByte = feeRateSatPerVByte,
                    comment = comment,
                    zappedEvent = zappedEvent,
                    maxFeeSats = maxFeeSats,
                ) { template -> account.broadcaster.signAndComputeBroadcast(template) }
        }
    }

    /**
     * Pay an explicit Bitcoin address (e.g. a profile's NIP-A3 `bitcoin`
     * payment target) from the NIP-BC Taproot wallet. A plain wallet send —
     * no kind:8333 receipt is published. See [OnchainZapSender.sendToAddress].
     */
    suspend fun sendOnchainToAddress(
        recipientAddress: String,
        amountSats: Long,
        feeRateSatPerVByte: Double,
        maxFeeSats: Long? = null,
    ): OnchainZapSendResult {
        val backend =
            account.cache.onchainBackend
                ?: return onchainBackendNotConfigured()
        return runOnchainSend {
            OnchainZapSender
                .sendToAddress(
                    backend = backend,
                    signer = account.signer,
                    senderPubKey = account.signer.pubKey,
                    recipientAddress = recipientAddress,
                    amountSats = amountSats,
                    feeRateSatPerVByte = feeRateSatPerVByte,
                    maxFeeSats = maxFeeSats,
                )
        }
    }

    /** Whether this account's signer can pay silent payment addresses (it holds the key). */
    fun canPaySilentPayments(): Boolean = account.signer.supportsSilentPayments()

    /**
     * Pay a BIP-352 silent payment address from the account's NIP-BC wallet.
     * No receipt, like [sendOnchainToAddress]. See [OnchainZapSender.sendToSilentPayment].
     */
    suspend fun sendOnchainToSilentPayment(
        recipient: SilentPaymentAddress,
        amountSats: Long,
        feeRateSatPerVByte: Double,
        maxFeeSats: Long? = null,
    ): OnchainZapSendResult {
        val backend =
            account.cache.onchainBackend
                ?: return onchainBackendNotConfigured()
        return runOnchainSend {
            OnchainZapSender
                .sendToSilentPayment(
                    backend = backend,
                    signer = account.signer,
                    senderPubKey = account.signer.pubKey,
                    recipient = recipient,
                    amountSats = amountSats,
                    feeRateSatPerVByte = feeRateSatPerVByte,
                    maxFeeSats = maxFeeSats,
                )
        }
    }

    /**
     * Send a NIP-BC onchain split zap: a single Bitcoin transaction paying
     * each recipient their precomputed share, plus one kind:8333 receipt per
     * recipient. See [OnchainZapSender.sendSplit] for failure semantics.
     */
    suspend fun sendOnchainZapWithSplits(
        recipients: List<OnchainZapShare>,
        feeRateSatPerVByte: Double,
        comment: String = "",
        zappedEvent: EventHintBundle<out Event>? = null,
        maxFeeSats: Long? = null,
    ): OnchainZapSendResult {
        val backend =
            account.cache.onchainBackend
                ?: return onchainBackendNotConfigured()
        return runOnchainSend {
            OnchainZapSender
                .sendSplit(
                    backend = backend,
                    signer = account.signer,
                    senderPubKey = account.signer.pubKey,
                    recipients = recipients,
                    feeRateSatPerVByte = feeRateSatPerVByte,
                    comment = comment,
                    zappedEvent = zappedEvent,
                    maxFeeSats = maxFeeSats,
                ) { template -> account.broadcaster.signAndComputeBroadcast(template) }
        }
    }

    /**
     * Runs an on-chain send to its end, off the main thread. Once the signed transaction may be
     * on its way to the explorer, cancelling the caller (a sheet closed or a screen popped
     * mid-send) must not cut it short: the balance would never refresh, and the user, shown no
     * result, might pay again. Coin selection, signing and the signature checks also stay off the
     * UI thread, where a sweep of hundreds of coins would stall frames.
     */
    private suspend fun runOnchainSend(send: suspend () -> OnchainZapSendResult): OnchainZapSendResult = withContext(NonCancellable + Dispatchers.Default) { send().alsoRefreshBalanceIfSpent() }

    /**
     * Once a transaction is on the chain the cached balance is wrong — and it is
     * what the zap picker gates the on-chain rail on, so leaving it would keep
     * offering amounts the wallet just spent. Covers the failure case too: a
     * receipt that fails to publish still broadcast the payment.
     */
    private fun OnchainZapSendResult.alsoRefreshBalanceIfSpent(): OnchainZapSendResult {
        val broadcast =
            this is OnchainZapSendResult.Success ||
                (this is OnchainZapSendResult.Failure && broadcastTxid != null)
        if (broadcast) account.onchainWalletState.invalidate()
        return this
    }
}

/** What came back from a NIP-47 request: a reply (null when it could not be read), or none in time. */
sealed interface NwcReply {
    data class Answered(
        val response: Response?,
    ) : NwcReply

    data object TimedOut : NwcReply
}
