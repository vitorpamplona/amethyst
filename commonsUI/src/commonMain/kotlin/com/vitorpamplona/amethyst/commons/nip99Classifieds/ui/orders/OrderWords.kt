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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.orders

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.IgnoredReason
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.MarketOrder
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderStep
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.ProofDoubt
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.ProofVerdict
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.everyMinute
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.needsMe
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.market_doubt_already_used
import com.vitorpamplona.amethyst.commons.resources.market_doubt_not_my_invoice
import com.vitorpamplona.amethyst.commons.resources.market_doubt_not_redeemed
import com.vitorpamplona.amethyst.commons.resources.market_doubt_open_amount
import com.vitorpamplona.amethyst.commons.resources.market_doubt_other_amount
import com.vitorpamplona.amethyst.commons.resources.market_ignored_after_cancellation
import com.vitorpamplona.amethyst.commons.resources.market_ignored_backwards
import com.vitorpamplona.amethyst.commons.resources.market_ignored_malformed
import com.vitorpamplona.amethyst.commons.resources.market_ignored_repeated
import com.vitorpamplona.amethyst.commons.resources.market_ignored_unsupported
import com.vitorpamplona.amethyst.commons.resources.market_ignored_wrong_role
import com.vitorpamplona.amethyst.commons.resources.market_not_confirmed_title
import com.vitorpamplona.amethyst.commons.resources.market_proof_check_yourself
import com.vitorpamplona.amethyst.commons.resources.market_proof_does_not_prove
import com.vitorpamplona.amethyst.commons.resources.market_proof_matches
import com.vitorpamplona.amethyst.commons.resources.market_proof_problem_amount
import com.vitorpamplona.amethyst.commons.resources.market_proof_problem_missing
import com.vitorpamplona.amethyst.commons.resources.market_proof_problem_network
import com.vitorpamplona.amethyst.commons.resources.market_proof_problem_preimage
import com.vitorpamplona.amethyst.commons.resources.market_proof_problem_unreadable
import com.vitorpamplona.amethyst.commons.resources.market_sats
import com.vitorpamplona.amethyst.commons.resources.market_shipping_status_delivered
import com.vitorpamplona.amethyst.commons.resources.market_shipping_status_exception
import com.vitorpamplona.amethyst.commons.resources.market_shipping_status_processing
import com.vitorpamplona.amethyst.commons.resources.market_shipping_status_shipped
import com.vitorpamplona.amethyst.commons.resources.market_stand_buyer_complete_help
import com.vitorpamplona.amethyst.commons.resources.market_stand_buyer_deliver_help
import com.vitorpamplona.amethyst.commons.resources.market_stand_buyer_exception_help
import com.vitorpamplona.amethyst.commons.resources.market_stand_buyer_pay
import com.vitorpamplona.amethyst.commons.resources.market_stand_buyer_pay_help
import com.vitorpamplona.amethyst.commons.resources.market_stand_buyer_renew
import com.vitorpamplona.amethyst.commons.resources.market_stand_buyer_renew_help
import com.vitorpamplona.amethyst.commons.resources.market_stand_buyer_sent
import com.vitorpamplona.amethyst.commons.resources.market_stand_buyer_sent_help
import com.vitorpamplona.amethyst.commons.resources.market_stand_buyer_ship
import com.vitorpamplona.amethyst.commons.resources.market_stand_buyer_ship_help
import com.vitorpamplona.amethyst.commons.resources.market_stand_buyer_verify
import com.vitorpamplona.amethyst.commons.resources.market_stand_buyer_verify_help
import com.vitorpamplona.amethyst.commons.resources.market_stand_cancelled
import com.vitorpamplona.amethyst.commons.resources.market_stand_cancelled_by_buyer
import com.vitorpamplona.amethyst.commons.resources.market_stand_cancelled_by_seller
import com.vitorpamplona.amethyst.commons.resources.market_stand_cancelled_by_you
import com.vitorpamplona.amethyst.commons.resources.market_stand_completed
import com.vitorpamplona.amethyst.commons.resources.market_stand_completed_help
import com.vitorpamplona.amethyst.commons.resources.market_stand_delivered
import com.vitorpamplona.amethyst.commons.resources.market_stand_exception
import com.vitorpamplona.amethyst.commons.resources.market_stand_not_seen
import com.vitorpamplona.amethyst.commons.resources.market_stand_not_seen_help
import com.vitorpamplona.amethyst.commons.resources.market_stand_on_its_way
import com.vitorpamplona.amethyst.commons.resources.market_stand_seller_complete_help
import com.vitorpamplona.amethyst.commons.resources.market_stand_seller_deliver_help
import com.vitorpamplona.amethyst.commons.resources.market_stand_seller_exception_help
import com.vitorpamplona.amethyst.commons.resources.market_stand_seller_new
import com.vitorpamplona.amethyst.commons.resources.market_stand_seller_new_help
import com.vitorpamplona.amethyst.commons.resources.market_stand_seller_pay
import com.vitorpamplona.amethyst.commons.resources.market_stand_seller_pay_help
import com.vitorpamplona.amethyst.commons.resources.market_stand_seller_renew_help
import com.vitorpamplona.amethyst.commons.resources.market_stand_seller_ship
import com.vitorpamplona.amethyst.commons.resources.market_stand_seller_ship_help
import com.vitorpamplona.amethyst.commons.resources.market_stand_seller_verify
import com.vitorpamplona.amethyst.commons.resources.market_stand_seller_verify_help
import com.vitorpamplona.amethyst.commons.resources.market_stand_seller_versions_help
import com.vitorpamplona.amethyst.commons.resources.market_stand_unusable_request
import com.vitorpamplona.amethyst.commons.resources.market_stand_versions
import com.vitorpamplona.amethyst.commons.resources.market_turn_buyer
import com.vitorpamplona.amethyst.commons.resources.market_turn_seller
import com.vitorpamplona.amethyst.commons.resources.market_turn_yours
import com.vitorpamplona.amethyst.commons.resources.market_unconfirmed_help
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.util.formatGrouped
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderCreationEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderRole
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentProblem
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentRequestEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.ShippingStatus
import com.vitorpamplona.quartz.utils.TimeUtils
import org.jetbrains.compose.resources.StringResource

/** The sats, exactly, with the word that fits them. */
@Composable
fun satsText(sats: Long): String = pluralStringRes(Res.plurals.market_sats, sats.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(), formatGrouped(sats))

/** The time now, moved on every minute: a payment request ends while the screen is open. */
@Composable
fun rememberOrderNow(): Long {
    val now by produceState(TimeUtils.now()) { everyMinute().collect { value = it } }
    return now
}

/** Where an order stands and whose move it is, as one of its two people reads it. */
@Immutable
class OrderStanding(
    val title: StringResource,
    val explanation: StringResource,
    val icon: MaterialSymbol,
    /** Whose turn it is, or null when nobody has to do anything. */
    val turn: StringResource?,
    val isMyTurn: Boolean,
) {
    companion object {
        fun of(
            order: MarketOrder,
            now: Long,
        ): OrderStanding {
            val step = order.nextStep(now)
            val isBuyer = order.myRole != OrderRole.MERCHANT
            val (title, explanation, icon) = if (isBuyer) forBuyer(order, step, now) else forSeller(order, step, now)
            val isMine = order.needsMe(now)
            val turn =
                when {
                    step.turn == null || step == OrderStep.DELIVER -> null
                    isMine -> Res.string.market_turn_yours
                    isBuyer -> Res.string.market_turn_seller
                    else -> Res.string.market_turn_buyer
                }
            return OrderStanding(title, explanation, icon, turn, isMine)
        }

        private fun forBuyer(
            order: MarketOrder,
            step: OrderStep,
            now: Long,
        ): Triple<StringResource, StringResource, MaterialSymbol> =
            when (step) {
                OrderStep.ORDER_NOT_SEEN -> Triple(Res.string.market_stand_not_seen, Res.string.market_stand_not_seen_help, MaterialSymbols.HourglassEmpty)
                OrderStep.SEND_AGAIN -> Triple(Res.string.market_not_confirmed_title, Res.string.market_unconfirmed_help, MaterialSymbols.Warning)
                OrderStep.REQUEST_PAYMENT -> Triple(Res.string.market_stand_buyer_sent, Res.string.market_stand_buyer_sent_help, MaterialSymbols.Schedule)
                OrderStep.CHOOSE_VERSION -> Triple(Res.string.market_stand_versions, Res.string.market_stand_seller_versions_help, MaterialSymbols.Warning)
                OrderStep.RENEW_REQUEST -> Triple(renewTitle(order, now), Res.string.market_stand_buyer_renew_help, MaterialSymbols.Schedule)
                OrderStep.PAY -> Triple(Res.string.market_stand_buyer_pay, Res.string.market_stand_buyer_pay_help, MaterialSymbols.Payment)
                OrderStep.VERIFY_PAYMENT -> Triple(Res.string.market_stand_buyer_verify, Res.string.market_stand_buyer_verify_help, MaterialSymbols.HourglassEmpty)
                OrderStep.SHIP -> Triple(Res.string.market_stand_buyer_ship, Res.string.market_stand_buyer_ship_help, MaterialSymbols.Paid)
                OrderStep.DELIVER -> deliver(order, Res.string.market_stand_buyer_deliver_help, Res.string.market_stand_buyer_exception_help)
                OrderStep.COMPLETE -> Triple(Res.string.market_stand_delivered, Res.string.market_stand_buyer_complete_help, MaterialSymbols.CheckCircle)
                OrderStep.CLOSED -> closed(order)
            }

        private fun forSeller(
            order: MarketOrder,
            step: OrderStep,
            now: Long,
        ): Triple<StringResource, StringResource, MaterialSymbol> =
            when (step) {
                // Only a buyer's own order is ever sent again.
                OrderStep.ORDER_NOT_SEEN, OrderStep.SEND_AGAIN -> Triple(Res.string.market_stand_not_seen, Res.string.market_stand_not_seen_help, MaterialSymbols.HourglassEmpty)

                OrderStep.REQUEST_PAYMENT -> Triple(Res.string.market_stand_seller_new, Res.string.market_stand_seller_new_help, MaterialSymbols.MoveToInbox)

                OrderStep.CHOOSE_VERSION -> Triple(Res.string.market_stand_versions, Res.string.market_stand_seller_versions_help, MaterialSymbols.Warning)

                OrderStep.RENEW_REQUEST -> Triple(renewTitle(order, now), Res.string.market_stand_seller_renew_help, MaterialSymbols.Schedule)

                OrderStep.PAY -> Triple(Res.string.market_stand_seller_pay, Res.string.market_stand_seller_pay_help, MaterialSymbols.HourglassEmpty)

                OrderStep.VERIFY_PAYMENT -> Triple(Res.string.market_stand_seller_verify, Res.string.market_stand_seller_verify_help, MaterialSymbols.Payment)

                OrderStep.SHIP -> Triple(Res.string.market_stand_seller_ship, Res.string.market_stand_seller_ship_help, MaterialSymbols.Paid)

                OrderStep.DELIVER -> deliver(order, Res.string.market_stand_seller_deliver_help, Res.string.market_stand_seller_exception_help)

                OrderStep.COMPLETE -> Triple(Res.string.market_stand_delivered, Res.string.market_stand_seller_complete_help, MaterialSymbols.CheckCircle)

                OrderStep.CLOSED -> closed(order)
            }

        private fun renewTitle(
            order: MarketOrder,
            now: Long,
        ) = if (order.requests.firstOrNull()?.hasEnded(now) == false) Res.string.market_stand_unusable_request else Res.string.market_stand_buyer_renew

        private fun deliver(
            order: MarketOrder,
            onItsWay: StringResource,
            problem: StringResource,
        ) = if (order.shippingStatus == ShippingStatus.EXCEPTION) {
            Triple(Res.string.market_stand_exception, problem, MaterialSymbols.Warning)
        } else {
            Triple(Res.string.market_stand_on_its_way, onItsWay, MaterialSymbols.AutoMirrored.Send)
        }

        private fun closed(order: MarketOrder): Triple<StringResource, StringResource, MaterialSymbol> {
            if (!order.isCancelled) return Triple(Res.string.market_stand_completed, Res.string.market_stand_completed_help, MaterialSymbols.CheckCircle)
            val by =
                when (order.cancellation?.by) {
                    order.myRole -> Res.string.market_stand_cancelled_by_you
                    OrderRole.BUYER -> Res.string.market_stand_cancelled_by_buyer
                    else -> Res.string.market_stand_cancelled_by_seller
                }
            return Triple(Res.string.market_stand_cancelled, by, MaterialSymbols.Cancel)
        }
    }
}

/** Why a message changed nothing in its order. */
fun IgnoredReason.text(): StringResource =
    when (this) {
        IgnoredReason.WRONG_ROLE -> Res.string.market_ignored_wrong_role
        IgnoredReason.UNSUPPORTED -> Res.string.market_ignored_unsupported
        IgnoredReason.MALFORMED -> Res.string.market_ignored_malformed
        IgnoredReason.REPEATED_ORDER -> Res.string.market_ignored_repeated
        IgnoredReason.BACKWARDS -> Res.string.market_ignored_backwards
        IgnoredReason.AFTER_CANCELLATION -> Res.string.market_ignored_after_cancellation
    }

fun ShippingStatus.label(): StringResource =
    when (this) {
        ShippingStatus.PROCESSING -> Res.string.market_shipping_status_processing
        ShippingStatus.SHIPPED -> Res.string.market_shipping_status_shipped
        ShippingStatus.DELIVERED -> Res.string.market_shipping_status_delivered
        ShippingStatus.EXCEPTION -> Res.string.market_shipping_status_exception
    }

/** What a receipt's best proof says, in words a seller can act on. */
fun ProofVerdict.text(): StringResource =
    when (this) {
        ProofVerdict.MATCHES_MY_INVOICE -> Res.string.market_proof_matches
        ProofVerdict.CHECK_YOURSELF -> Res.string.market_proof_check_yourself
        ProofVerdict.DOES_NOT_PROVE_IT -> Res.string.market_proof_does_not_prove
    }

fun ProofDoubt.text(): StringResource =
    when (this) {
        ProofDoubt.NOT_MY_INVOICE -> Res.string.market_doubt_not_my_invoice
        ProofDoubt.AMOUNT_IS_NOT_THE_REQUESTED -> Res.string.market_doubt_other_amount
        ProofDoubt.INVOICE_WITHOUT_AMOUNT -> Res.string.market_doubt_open_amount
        ProofDoubt.ALREADY_USED -> Res.string.market_doubt_already_used
        ProofDoubt.NOT_REDEEMED -> Res.string.market_doubt_not_redeemed
    }

/** Null for what only the wallet or the explorer can tell: the verdict says that already. */
fun PaymentProblem.proofText(): StringResource? =
    when (this) {
        PaymentProblem.NOT_CHECKABLE -> null
        PaymentProblem.NO_PROOF -> Res.string.market_proof_problem_missing
        PaymentProblem.PREIMAGE_DIFFERS -> Res.string.market_proof_problem_preimage
        PaymentProblem.AMOUNT_DIFFERS, PaymentProblem.RECEIPT_AMOUNT_DIFFERS -> Res.string.market_proof_problem_amount
        PaymentProblem.AMOUNT_NOT_PROVEN -> Res.string.market_doubt_open_amount
        PaymentProblem.WRONG_NETWORK -> Res.string.market_proof_problem_network
        else -> Res.string.market_proof_problem_unreadable
    }

/** The delivery address of an order, one part per line, whichever way the buyer's app wrote it. */
fun OrderCreationEvent.addressLines(): List<String> {
    val parts = address() ?: return listOfNotNull(freeFormAddress()?.trim()?.ifEmpty { null })
    val town = listOfNotNull(parts.city, parts.region, parts.postal).mapNotNull { it.trim().ifEmpty { null } }.joinToString(" ")
    return (listOf(parts.name, parts.line1, parts.line2, town, parts.country) + parts.other.values).mapNotNull { it?.trim()?.ifEmpty { null } }
}

/** Whether every way to pay it is past its time. One that can't be paid for another reason has not ended. */
fun PaymentRequestEvent.hasEnded(now: Long): Boolean = paymentOptions().let { options -> options.isNotEmpty() && options.all { isExpired(it, now) } }

/** A tracking code is text; only a web address is a link. */
fun trackingLink(tracking: String): String? = tracking.trim().takeIf { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }?.takeIf { url -> url.none { it.isWhitespace() } }
