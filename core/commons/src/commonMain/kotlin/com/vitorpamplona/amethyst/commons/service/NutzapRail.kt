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
package com.vitorpamplona.amethyst.commons.service

import com.vitorpamplona.amethyst.commons.cashu.ops.NutzapSendAbortedException
import com.vitorpamplona.amethyst.commons.cashu.ops.toNutzapNotice
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.payments.PayerFailure
import com.vitorpamplona.amethyst.commons.model.payments.PaymentAttempt
import com.vitorpamplona.amethyst.commons.notices.NutzapNotice
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException

/**
 * The nutzap route of the payment order: a zap's whole amount sent to its one recipient as
 * NIP-61 ecash, with no invoice. [canPay] says whether a zap can go this way at all; [pay]
 * sends it and answers what it says about the money, so the zap router can fall back to a
 * Lightning payer exactly as it does when a wallet refuses an invoice.
 */
class NutzapRail(
    private val account: Account,
) {
    /**
     * Whether [amountSats] to [recipient] on [note] can go as a nutzap now. Only a public zap
     * with no poll vote can: a kind:9321 is public and e-tags the note, and carries no vote.
     * The recipient must take ecash at a mint the wallet holds the whole amount at.
     */
    fun canPay(
        note: Note,
        recipient: User?,
        amountSats: Long,
        zapType: ZapReceiptEvent.ZapType,
        pollOption: Int?,
    ): Boolean {
        if (recipient == null || amountSats <= 0) return false
        if (zapType != ZapReceiptEvent.ZapType.PUBLIC || pollOption != null || note.isPrivateRumor()) return false
        if (note.event == null) return false
        val funding = account.cashuWalletState.peekNutzapFunding(recipient.pubkeyHex) ?: return false
        return funding.bestSingleMintSats >= amountSats
    }

    /**
     * Sends the nutzap. A failure before the mint swapped any ecash is [PaymentAttempt.Refused]:
     * nothing reached the recipient, so the next payer may pay. One after the swap is never
     * retried: [PaymentAttempt.PaidWithNotice] when the nutzap went out and only the wallet's
     * record failed, [PaymentAttempt.Unclear] when it did not, with what came back.
     */
    suspend fun pay(
        note: Note,
        recipient: User,
        amountSats: Long,
        message: String,
        onProgress: (Float) -> Unit = {},
    ): PaymentAttempt {
        val zappedEvent = note.toEventHint<Event>() ?: return PaymentAttempt.Refused(PayerFailure.Nutzap(NutzapNotice.NoEvent))
        return try {
            account.cashuWalletState.sendNutzap(
                amountSats = amountSats,
                recipientPubKey = recipient.pubkeyHex,
                zappedEvent = zappedEvent,
                message = message,
                onProgress = onProgress,
            )
            PaymentAttempt.Paid()
        } catch (e: CancellationException) {
            throw e
        } catch (e: NutzapSendAbortedException) {
            val failure = PayerFailure.Nutzap(e.notice)
            if (e.notice.sent) PaymentAttempt.PaidWithNotice(failure) else PaymentAttempt.Unclear(failure)
        } catch (e: Exception) {
            // Anything before the swap: no target mint, no proofs, the wallet still loading.
            Log.w(TAG, "Nutzap not sent; the next payer may pay", e)
            PaymentAttempt.Refused(PayerFailure.Nutzap(e.toNutzapNotice()))
        }
    }

    private companion object {
        const val TAG = "NutzapRail"
    }
}
