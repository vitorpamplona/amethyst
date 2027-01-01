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
package com.vitorpamplona.amethyst.commons.notices

import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentProblem

/** Why an Open Markets order message or payment did not go ahead. */
sealed interface MarketNotice : UserNotice {
    /** Buying from oneself: an order needs two people. */
    data object OwnListing : MarketNotice

    /** Orders travel as NIP-17 messages, and those are off in Messages settings. */
    data object MessagesOff : MarketNotice

    /** Building or sending the order failed. Trying again sends the same order, never a second one. */
    data object OrderNotSent : MarketNotice

    /** A change to an order (a status, a request, a cancellation) did not go out. Trying again sends the same one. */
    data object OrderUpdateNotSent : MarketNotice

    /** The merchant's wallet made no invoice for a payment request. Null when the wallet is gone. */
    data class NoInvoiceFromWallet(
        val failure: NwcFailure?,
    ) : MarketNotice

    /** None of the seller's relays answered: changing a product now could miss its newest version or its variations. */
    data object ShopUnreachable : MarketNotice

    /** The order isn't here: it never arrived, or the user is not part of it. */
    data object OrderNotFound : MarketNotice

    /** The order moved on, and this can no longer be done to it. */
    data object NotPossibleNow : MarketNotice

    /** What would be paid is not what the buyer saw when they tapped: nothing was paid. */
    data object PaymentChanged : MarketNotice

    /** The bitcoin price moved since the buyer saw the total: they have to look at the new one. */
    data object TotalChanged : MarketNotice

    /** The seller published another version of what is being ordered, and it changes the order. Nothing was sent. */
    data object ListingChanged : MarketNotice

    /** The merchant's own invoice can't be sent: it is wrong, or not for this amount. */
    data class InvoiceDoesNotFit(
        val problems: Set<PaymentProblem>,
    ) : MarketNotice

    /** The payment went through, but the seller was not told yet. Sending the receipt again never pays again. */
    data object ReceiptNotSent : MarketNotice

    /** The order or the message was handed over, but no relay said it has it: the other person may not get it. */
    data object NotConfirmedByRelay : MarketNotice

    /** The account isn't saved on this device, so a payment is forgotten when the app closes. The buyer can pay anyway. */
    data object PaymentNotKept : MarketNotice

    /** The ecash could not be written down on this device, so the wallet kept it: nothing was paid. */
    data object EcashNotSaved : MarketNotice

    /** The ecash of this order is going back into the wallet: it can't pay the seller any more. */
    data object EcashGoingBack : MarketNotice

    /** The payment the buyer says did not go through is still under way: it was not cleared. */
    data object PaymentStillRunning : MarketNotice

    /** This order has a payment that may have gone through: paying again could pay twice. */
    data object PaymentUnclear : MarketNotice

    /** The ecash may have left the wallet, but never reached the seller. */
    data object EcashUnclear : MarketNotice

    /** The payments saved on this device can't be read: an order placed before may already be paid. */
    data object SavedPaymentsLost : MarketNotice

    /** The ecash request can't be paid from here. */
    data class EcashRequestUnsupported(
        val reason: Reason,
    ) : MarketNotice {
        enum class Reason {
            UNREADABLE,
            OTHER_AMOUNT,
            OTHER_UNIT,

            /** The seller locked the ecash in a way this wallet can't make. */
            LOCKED,

            /** The wallet has no ecash at a mint the seller takes, or not enough. */
            NO_FUNDS_AT_THEIR_MINTS,
            NO_WALLET,
        }
    }

    /** The text given as a proof is not the secret of the invoice that was to be paid. */
    data object ProofDoesNotMatch : MarketNotice
}
