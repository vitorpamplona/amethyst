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
package com.vitorpamplona.amethyst.commons.notices.ui

import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderMessageSummary
import com.vitorpamplona.amethyst.commons.notices.MarketNotice
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.market_listing_changed_title
import com.vitorpamplona.amethyst.commons.resources.market_no_invoice_title
import com.vitorpamplona.amethyst.commons.resources.market_not_confirmed_title
import com.vitorpamplona.amethyst.commons.resources.market_nothing_changed
import com.vitorpamplona.amethyst.commons.resources.market_notice_ecash_going_back
import com.vitorpamplona.amethyst.commons.resources.market_notice_ecash_locked
import com.vitorpamplona.amethyst.commons.resources.market_notice_ecash_no_funds
import com.vitorpamplona.amethyst.commons.resources.market_notice_ecash_no_wallet
import com.vitorpamplona.amethyst.commons.resources.market_notice_ecash_not_saved
import com.vitorpamplona.amethyst.commons.resources.market_notice_ecash_other_amount
import com.vitorpamplona.amethyst.commons.resources.market_notice_ecash_other_unit
import com.vitorpamplona.amethyst.commons.resources.market_notice_ecash_unclear
import com.vitorpamplona.amethyst.commons.resources.market_notice_ecash_unreadable
import com.vitorpamplona.amethyst.commons.resources.market_notice_invoice_expired
import com.vitorpamplona.amethyst.commons.resources.market_notice_invoice_other_amount
import com.vitorpamplona.amethyst.commons.resources.market_notice_invoice_unusable
import com.vitorpamplona.amethyst.commons.resources.market_notice_listing_changed
import com.vitorpamplona.amethyst.commons.resources.market_notice_messages_off
import com.vitorpamplona.amethyst.commons.resources.market_notice_not_confirmed
import com.vitorpamplona.amethyst.commons.resources.market_notice_not_possible_now
import com.vitorpamplona.amethyst.commons.resources.market_notice_order_not_found
import com.vitorpamplona.amethyst.commons.resources.market_notice_order_not_sent
import com.vitorpamplona.amethyst.commons.resources.market_notice_own_listing
import com.vitorpamplona.amethyst.commons.resources.market_notice_payment_changed
import com.vitorpamplona.amethyst.commons.resources.market_notice_payment_not_kept
import com.vitorpamplona.amethyst.commons.resources.market_notice_payment_running
import com.vitorpamplona.amethyst.commons.resources.market_notice_payment_unclear
import com.vitorpamplona.amethyst.commons.resources.market_notice_payments_lost
import com.vitorpamplona.amethyst.commons.resources.market_notice_proof_does_not_match
import com.vitorpamplona.amethyst.commons.resources.market_notice_receipt_not_sent
import com.vitorpamplona.amethyst.commons.resources.market_notice_total_changed
import com.vitorpamplona.amethyst.commons.resources.market_notice_update_not_sent
import com.vitorpamplona.amethyst.commons.resources.market_notice_wallet_gone
import com.vitorpamplona.amethyst.commons.resources.market_order_error_title
import com.vitorpamplona.amethyst.commons.resources.market_order_message_cancelled
import com.vitorpamplona.amethyst.commons.resources.market_order_message_completed
import com.vitorpamplona.amethyst.commons.resources.market_order_message_confirmed
import com.vitorpamplona.amethyst.commons.resources.market_order_message_delivered
import com.vitorpamplona.amethyst.commons.resources.market_order_message_exception
import com.vitorpamplona.amethyst.commons.resources.market_order_message_new
import com.vitorpamplona.amethyst.commons.resources.market_order_message_payment_asked
import com.vitorpamplona.amethyst.commons.resources.market_order_message_payment_asked_no_amount
import com.vitorpamplona.amethyst.commons.resources.market_order_message_payment_claimed
import com.vitorpamplona.amethyst.commons.resources.market_order_message_payment_claimed_no_amount
import com.vitorpamplona.amethyst.commons.resources.market_order_message_pending
import com.vitorpamplona.amethyst.commons.resources.market_order_message_preparing
import com.vitorpamplona.amethyst.commons.resources.market_order_message_processing
import com.vitorpamplona.amethyst.commons.resources.market_order_message_shipped
import com.vitorpamplona.amethyst.commons.resources.market_order_message_unsupported
import com.vitorpamplona.amethyst.commons.resources.market_payment_error_title
import com.vitorpamplona.amethyst.commons.resources.market_payment_not_kept_title
import com.vitorpamplona.amethyst.commons.resources.market_payment_open_title
import com.vitorpamplona.amethyst.commons.resources.market_payments_lost_title
import com.vitorpamplona.amethyst.commons.resources.market_receipt_not_sent_title
import com.vitorpamplona.amethyst.commons.resources.market_shop_unreachable
import com.vitorpamplona.amethyst.commons.resources.market_total_changed_title
import com.vitorpamplona.amethyst.commons.resources.payment_not_confirmed
import com.vitorpamplona.amethyst.commons.util.formatGrouped
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentProblem
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.ShippingStatus
import org.jetbrains.compose.resources.PluralStringResource
import org.jetbrains.compose.resources.StringResource

/** The words of a [MarketNotice]. Exhaustive, like [text]. */
internal fun MarketNotice.marketText(): NoticeText =
    when (this) {
        MarketNotice.OwnListing -> notice(Res.string.market_order_error_title, Res.string.market_notice_own_listing)
        MarketNotice.MessagesOff -> notice(Res.string.market_order_error_title, Res.string.market_notice_messages_off)
        MarketNotice.OrderNotSent -> notice(Res.string.market_order_error_title, Res.string.market_notice_order_not_sent)
        MarketNotice.OrderUpdateNotSent -> notice(Res.string.market_order_error_title, Res.string.market_notice_update_not_sent)
        is MarketNotice.NoInvoiceFromWallet -> NoticeText(Res.string.market_no_invoice_title, failure?.txt() ?: NoticeTxt.Str(Res.string.market_notice_wallet_gone))
        MarketNotice.ShopUnreachable -> notice(Res.string.market_nothing_changed, Res.string.market_shop_unreachable)
        MarketNotice.OrderNotFound -> notice(Res.string.market_order_error_title, Res.string.market_notice_order_not_found)
        MarketNotice.PaymentChanged -> notice(Res.string.market_order_error_title, Res.string.market_notice_payment_changed)
        MarketNotice.NotPossibleNow -> notice(Res.string.market_order_error_title, Res.string.market_notice_not_possible_now)
        MarketNotice.ListingChanged -> notice(Res.string.market_listing_changed_title, Res.string.market_notice_listing_changed)
        MarketNotice.TotalChanged -> notice(Res.string.market_total_changed_title, Res.string.market_notice_total_changed)
        is MarketNotice.InvoiceDoesNotFit -> notice(Res.string.market_payment_error_title, invoiceProblem(problems))
        MarketNotice.ReceiptNotSent -> notice(Res.string.market_receipt_not_sent_title, Res.string.market_notice_receipt_not_sent)
        MarketNotice.NotConfirmedByRelay -> notice(Res.string.market_not_confirmed_title, Res.string.market_notice_not_confirmed)
        MarketNotice.PaymentNotKept -> notice(Res.string.market_payment_not_kept_title, Res.string.market_notice_payment_not_kept)
        MarketNotice.EcashNotSaved -> notice(Res.string.market_payment_error_title, Res.string.market_notice_ecash_not_saved)
        MarketNotice.EcashGoingBack -> notice(Res.string.market_payment_error_title, Res.string.market_notice_ecash_going_back)
        MarketNotice.PaymentStillRunning -> notice(Res.string.market_payment_open_title, Res.string.market_notice_payment_running)
        MarketNotice.PaymentUnclear -> notice(Res.string.payment_not_confirmed, Res.string.market_notice_payment_unclear)
        MarketNotice.EcashUnclear -> notice(Res.string.payment_not_confirmed, Res.string.market_notice_ecash_unclear)
        MarketNotice.SavedPaymentsLost -> notice(Res.string.market_payments_lost_title, Res.string.market_notice_payments_lost)
        is MarketNotice.EcashRequestUnsupported -> notice(Res.string.market_payment_error_title, ecashProblem(reason))
        MarketNotice.ProofDoesNotMatch -> notice(Res.string.market_payment_error_title, Res.string.market_notice_proof_does_not_match)
    }

private fun notice(
    title: StringResource,
    message: StringResource,
) = NoticeText(title, NoticeTxt.Str(message))

private fun invoiceProblem(problems: Set<PaymentProblem>): StringResource =
    when {
        PaymentProblem.AMOUNT_DIFFERS in problems -> Res.string.market_notice_invoice_other_amount
        PaymentProblem.EXPIRED in problems -> Res.string.market_notice_invoice_expired
        else -> Res.string.market_notice_invoice_unusable
    }

private fun ecashProblem(reason: MarketNotice.EcashRequestUnsupported.Reason): StringResource =
    when (reason) {
        MarketNotice.EcashRequestUnsupported.Reason.UNREADABLE -> Res.string.market_notice_ecash_unreadable
        MarketNotice.EcashRequestUnsupported.Reason.OTHER_AMOUNT -> Res.string.market_notice_ecash_other_amount
        MarketNotice.EcashRequestUnsupported.Reason.OTHER_UNIT -> Res.string.market_notice_ecash_other_unit
        MarketNotice.EcashRequestUnsupported.Reason.LOCKED -> Res.string.market_notice_ecash_locked
        MarketNotice.EcashRequestUnsupported.Reason.NO_FUNDS_AT_THEIR_MINTS -> Res.string.market_notice_ecash_no_funds
        MarketNotice.EcashRequestUnsupported.Reason.NO_WALLET -> Res.string.market_notice_ecash_no_wallet
    }

/** One line for an order message in a chat row or a notification. Holds no address, invoice or proof. */
fun OrderMessageSummary.txt(): NoticeTxt =
    when (this) {
        is OrderMessageSummary.NewOrder -> NoticeTxt.Str(Res.string.market_order_message_new)
        is OrderMessageSummary.PaymentAsked -> amountInSats?.let { sats(Res.plurals.market_order_message_payment_asked, it) } ?: NoticeTxt.Str(Res.string.market_order_message_payment_asked_no_amount)
        is OrderMessageSummary.PaymentClaimed -> amountInSats?.let { sats(Res.plurals.market_order_message_payment_claimed, it) } ?: NoticeTxt.Str(Res.string.market_order_message_payment_claimed_no_amount)
        is OrderMessageSummary.StatusChanged -> NoticeTxt.Str(status.text())
        is OrderMessageSummary.ShippingChanged -> NoticeTxt.Str(status.text())
        is OrderMessageSummary.Unsupported -> NoticeTxt.Str(Res.string.market_order_message_unsupported)
    }

private fun sats(
    res: PluralStringResource,
    amount: Long,
) = NoticeTxt.Plural(res, amount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), listOf(NoticeTxt.Raw(formatGrouped(amount))))

private fun OrderStatus.text(): StringResource =
    when (this) {
        OrderStatus.PENDING -> Res.string.market_order_message_pending
        OrderStatus.CONFIRMED -> Res.string.market_order_message_confirmed
        OrderStatus.PROCESSING -> Res.string.market_order_message_processing
        OrderStatus.COMPLETED -> Res.string.market_order_message_completed
        OrderStatus.CANCELLED -> Res.string.market_order_message_cancelled
    }

private fun ShippingStatus.text(): StringResource =
    when (this) {
        ShippingStatus.PROCESSING -> Res.string.market_order_message_preparing
        ShippingStatus.SHIPPED -> Res.string.market_order_message_shipped
        ShippingStatus.DELIVERED -> Res.string.market_order_message_delivered
        ShippingStatus.EXCEPTION -> Res.string.market_order_message_exception
    }
