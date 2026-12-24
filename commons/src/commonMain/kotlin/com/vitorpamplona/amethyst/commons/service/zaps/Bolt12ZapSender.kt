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
package com.vitorpamplona.amethyst.commons.service.zaps

import com.vitorpamplona.amethyst.commons.model.payments.nwcErrorCode
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.IErrorResponseLike
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.NwcErrorCode
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PayMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.PaySuccessResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Request
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Response
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.builder.Bolt12ZapBuilder
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.intent.Bolt12ZapIntentEvent
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.zap.Bolt12ZapEvent
import com.vitorpamplona.quartz.utils.Log
import kotlin.coroutines.cancellation.CancellationException

/**
 * The two halves of a NIP-B1 BOLT12 zap around the NWC `pay` round-trip, shared by the app's
 * `AccountZapActions.sendBolt12Zap` and `amy zap --with nwc`:
 *  - [prepare] signs the kind-9737 intent (with a throwaway key for an anonymous zap, so it
 *    carries no `P` and cannot be traced; the 9737 and the 9736 must share that key) and builds
 *    the `pay` request whose `payer_note` binds the payment to the intent. A NONZAP pays the
 *    offer with no intent and publishes nothing.
 *  - [complete] reads the wallet's answer: only a payer proof that validates becomes a kind-9736
 *    zap, so no invalid receipt is ever published.
 */
object Bolt12ZapSender {
    class Prepared internal constructor(
        val request: Request,
        val intent: Bolt12ZapIntentEvent?,
        internal val zapSigner: NostrSigner?,
        internal val anonymous: Boolean,
    )

    /** What the wallet's answer says about the money. */
    sealed interface Outcome {
        /** Paid and receipted: publish [zap]. */
        data class Zapped(
            val zap: Bolt12ZapEvent,
        ) : Outcome

        /** A NONZAP that the wallet paid. Nothing to publish. */
        data object PaidNonZap : Outcome

        /** Paid, but the wallet returned no payer proof: no receipt can be made. Never retry. */
        data object PaidNoReceipt : Outcome

        /** Paid, but the proof does not bind to the intent: nothing is published. Never retry. */
        data object InvalidReceipt : Outcome

        /**
         * The wallet answered, but with nothing that says it paid: a reply that could not be
         * read, or one of another kind. Whether money moved is unknown. Never retry.
         */
        data object Unconfirmed : Outcome

        /** The wallet refused ([code], [detail]). Whether another route may retry is [com.vitorpamplona.amethyst.commons.service.Bolt12LightningFallback]'s call. */
        data class NotPaid(
            val code: NwcErrorCode?,
            val detail: String?,
        ) : Outcome
    }

    /** The NIP-B1 instruction for [offer]. */
    fun instruction(offer: String) = "bitcoin:?lno=$offer"

    suspend fun prepare(
        accountSigner: NostrSigner,
        recipientPubKey: HexKey,
        zappedEvent: Event?,
        offer: String,
        amountMillisats: Long,
        message: String,
        zapType: ZapReceiptEvent.ZapType,
    ): Prepared {
        // NONZAP means "pay, but publish no receipt": settle the offer without binding a zap
        // intent or emitting a 9736, matching the privacy of a bolt11 NONZAP.
        if (zapType == ZapReceiptEvent.ZapType.NONZAP) {
            return Prepared(PayMethod.create(instruction(offer), amountMillisats), null, null, false)
        }

        val anonymous = zapType == ZapReceiptEvent.ZapType.ANONYMOUS
        val zapSigner = if (anonymous) NostrSignerInternal(KeyPair()) else accountSigner

        val intent =
            if (zappedEvent == null) {
                Bolt12ZapBuilder.buildProfileIntent(zapSigner, recipientPubKey, amountMillisats, offer, message)
            } else {
                Bolt12ZapBuilder.buildIntent(zapSigner, recipientPubKey, amountMillisats, offer, EventHintBundle(zappedEvent), message)
            }

        val request = PayMethod.create(instruction(offer), amountMillisats, Bolt12ZapBuilder.payerNote(intent))
        return Prepared(request, intent, zapSigner, anonymous)
    }

    /**
     * Reads [response] to [prepared]'s request. [isValid] checks the assembled 9736 (the app's
     * cache validator, or quartz's on amy): a proof that fails it is [Outcome.InvalidReceipt].
     */
    suspend fun complete(
        prepared: Prepared,
        response: Response?,
        isValid: suspend (Bolt12ZapEvent) -> Boolean,
    ): Outcome {
        if (response is IErrorResponseLike) return Outcome.NotPaid(response.nwcErrorCode(), response.errorMessage())
        // Only a `pay` success says the money moved; anything else (unreadable, another kind) does not.
        if (response !is PaySuccessResponse) return Outcome.Unconfirmed

        val intent = prepared.intent ?: return Outcome.PaidNonZap
        val signer = prepared.zapSigner ?: return Outcome.PaidNonZap

        val proof = response.result?.payer_proof
        if (proof.isNullOrBlank()) return Outcome.PaidNoReceipt

        return try {
            val zap = Bolt12ZapBuilder.buildZap(signer, intent, proof, prepared.anonymous)
            if (isValid(zap)) Outcome.Zapped(zap) else Outcome.InvalidReceipt
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The payment already settled: a failure here (a remote signer error) means "paid, no receipt".
            Log.w("Bolt12ZapSender", "BOLT12 zap receipt assembly failed after payment", e)
            Outcome.PaidNoReceipt
        }
    }
}
