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

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.navigation.routes.routeToMessage
import com.vitorpamplona.amethyst.commons.nip99Classifieds.normalized
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.MarketOrder
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.MyOrders
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderAction
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderDesk
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderMove
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderPaymentRecord
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderPaymentState
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderStep
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.orders.pay.PayOrderDialog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.sell.MarketThumbnail
import com.vitorpamplona.amethyst.commons.notices.MarketNotice
import com.vitorpamplona.amethyst.commons.notices.ui.renderText
import com.vitorpamplona.amethyst.commons.notices.ui.text
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteEvent
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.market_action_acknowledge
import com.vitorpamplona.amethyst.commons.resources.market_action_acknowledge_help
import com.vitorpamplona.amethyst.commons.resources.market_action_cancel
import com.vitorpamplona.amethyst.commons.resources.market_action_cancel_paid_help
import com.vitorpamplona.amethyst.commons.resources.market_action_check_payment
import com.vitorpamplona.amethyst.commons.resources.market_action_complete
import com.vitorpamplona.amethyst.commons.resources.market_action_complete_help
import com.vitorpamplona.amethyst.commons.resources.market_action_confirm
import com.vitorpamplona.amethyst.commons.resources.market_action_confirm_help
import com.vitorpamplona.amethyst.commons.resources.market_action_delivered
import com.vitorpamplona.amethyst.commons.resources.market_action_mark_as_paid
import com.vitorpamplona.amethyst.commons.resources.market_action_mark_as_paid_help
import com.vitorpamplona.amethyst.commons.resources.market_action_pay
import com.vitorpamplona.amethyst.commons.resources.market_action_processing
import com.vitorpamplona.amethyst.commons.resources.market_action_processing_help
import com.vitorpamplona.amethyst.commons.resources.market_action_report
import com.vitorpamplona.amethyst.commons.resources.market_action_report_buyer_help
import com.vitorpamplona.amethyst.commons.resources.market_action_report_seller_help
import com.vitorpamplona.amethyst.commons.resources.market_action_request_again
import com.vitorpamplona.amethyst.commons.resources.market_action_request_again_help
import com.vitorpamplona.amethyst.commons.resources.market_action_request_payment
import com.vitorpamplona.amethyst.commons.resources.market_action_ship
import com.vitorpamplona.amethyst.commons.resources.market_action_update_shipping
import com.vitorpamplona.amethyst.commons.resources.market_action_update_shipping_help
import com.vitorpamplona.amethyst.commons.resources.market_actions
import com.vitorpamplona.amethyst.commons.resources.market_amount_less
import com.vitorpamplona.amethyst.commons.resources.market_amount_more
import com.vitorpamplona.amethyst.commons.resources.market_amount_ordered
import com.vitorpamplona.amethyst.commons.resources.market_amount_requested
import com.vitorpamplona.amethyst.commons.resources.market_amount_you_requested
import com.vitorpamplona.amethyst.commons.resources.market_buyer_note
import com.vitorpamplona.amethyst.commons.resources.market_cancel_asked_by_them
import com.vitorpamplona.amethyst.commons.resources.market_cancel_asked_by_you
import com.vitorpamplona.amethyst.commons.resources.market_checkout_send_again
import com.vitorpamplona.amethyst.commons.resources.market_copy_address
import com.vitorpamplona.amethyst.commons.resources.market_copy_order_id
import com.vitorpamplona.amethyst.commons.resources.market_delivery
import com.vitorpamplona.amethyst.commons.resources.market_dismiss
import com.vitorpamplona.amethyst.commons.resources.market_history
import com.vitorpamplona.amethyst.commons.resources.market_items
import com.vitorpamplona.amethyst.commons.resources.market_message
import com.vitorpamplona.amethyst.commons.resources.market_my_orders
import com.vitorpamplona.amethyst.commons.resources.market_not_delivered_yet
import com.vitorpamplona.amethyst.commons.resources.market_notice_ecash_going_back
import com.vitorpamplona.amethyst.commons.resources.market_notice_receipt_not_sent
import com.vitorpamplona.amethyst.commons.resources.market_open_conversation
import com.vitorpamplona.amethyst.commons.resources.market_order
import com.vitorpamplona.amethyst.commons.resources.market_order_id
import com.vitorpamplona.amethyst.commons.resources.market_order_loading
import com.vitorpamplona.amethyst.commons.resources.market_order_malformed
import com.vitorpamplona.amethyst.commons.resources.market_order_not_here
import com.vitorpamplona.amethyst.commons.resources.market_order_not_here_help
import com.vitorpamplona.amethyst.commons.resources.market_order_not_yours
import com.vitorpamplona.amethyst.commons.resources.market_order_without_items
import com.vitorpamplona.amethyst.commons.resources.market_pay_going_back
import com.vitorpamplona.amethyst.commons.resources.market_paying
import com.vitorpamplona.amethyst.commons.resources.market_payment_open
import com.vitorpamplona.amethyst.commons.resources.market_payment_open_title
import com.vitorpamplona.amethyst.commons.resources.market_problem_draft
import com.vitorpamplona.amethyst.commons.resources.market_quantity_is
import com.vitorpamplona.amethyst.commons.resources.market_receipt_not_sent_title
import com.vitorpamplona.amethyst.commons.resources.market_review_product
import com.vitorpamplona.amethyst.commons.resources.market_review_product_named
import com.vitorpamplona.amethyst.commons.resources.market_see_payment
import com.vitorpamplona.amethyst.commons.resources.market_send_receipt
import com.vitorpamplona.amethyst.commons.resources.market_sending
import com.vitorpamplona.amethyst.commons.resources.market_shipping_section
import com.vitorpamplona.amethyst.commons.resources.market_the_buyer
import com.vitorpamplona.amethyst.commons.resources.market_the_seller
import com.vitorpamplona.amethyst.commons.resources.market_try_again
import com.vitorpamplona.amethyst.commons.resources.market_unconfirmed_still
import com.vitorpamplona.amethyst.commons.resources.market_unknown_status
import com.vitorpamplona.amethyst.commons.resources.market_version_choose
import com.vitorpamplona.amethyst.commons.ui.components.EmptyState
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormControlRow
import com.vitorpamplona.amethyst.commons.ui.components.FormDivider
import com.vitorpamplona.amethyst.commons.ui.components.FormDividerIconIndent
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenColumn
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.LoadingState
import com.vitorpamplona.amethyst.commons.ui.navigation.host.canOpen
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.note.LoadUser
import com.vitorpamplona.amethyst.commons.ui.note.UserPicture
import com.vitorpamplona.amethyst.commons.ui.note.UsernameDisplay
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.util.formatGrouped
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderCreationEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderRole
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.ShippingStatus
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.StringResource

/** One order: where it stands, what to do next, and everything both sides said about it. */
@Composable
fun MarketOrderScreen(
    orderKey: String,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val key = remember(orderKey) { OrderKey.parse(orderKey) }
    Scaffold(topBar = { TopBarWithBackButton(stringRes(Res.string.market_order), nav) }) { pad ->
        val modifier = Modifier.padding(pad).consumeWindowInsets(pad)
        if (key?.roleOf(accountViewModel.userProfile().pubkeyHex) == null) {
            EmptyState(
                title = stringRes(Res.string.market_order_not_yours),
                onRefresh = { nav.nav(Route.MyOrders) },
                refreshLabel = stringRes(Res.string.market_my_orders),
                modifier = modifier,
            )
        } else {
            LoadedOrder(key, accountViewModel, nav, modifier)
        }
    }
}

@Composable
private fun LoadedOrder(
    asked: OrderKey,
    accountViewModel: AccountViewModel,
    nav: INav,
    modifier: Modifier,
) {
    val account = accountViewModel.account
    // A message whose order wasn't here yet can't say which of the two is the buyer: the order does.
    val known by account.orderBook.orders.collectAsStateWithLifecycle()
    val key = if (asked !in known && asked.swapped() in known) asked.swapped() else asked
    val desk = accountViewModel.orderDesk
    val order by remember(key) { account.orderBook.orderFlow(key) }.collectAsStateWithLifecycle(account.orderBook[key])
    val move by remember(key) { desk.moveFlow(key) }.collectAsStateWithLifecycle(desk.moveOf(key))
    val device by accountViewModel.orderPayments.state.collectAsStateWithLifecycle()
    val payment = remember(device, key) { accountViewModel.orderPayments.paymentOf(key) }
    val now = rememberOrderNow()

    val found = order
    if (found == null) {
        OrderNotHere(key, accountViewModel, nav, modifier)
    } else {
        val me = accountViewModel.userProfile().pubkeyHex
        OrderContent(
            order = found,
            move = move,
            payment = payment,
            now = now,
            desk = desk,
            accountViewModel = accountViewModel,
            nav = nav,
            onReview = { subject: String -> nav.nav(Route.WriteProductReview(subject)) }.takeIf { canOpen(Route.WriteProductReview(me)) },
            modifier = modifier,
        )
    }
}

/** Opened from a link or a notification before its messages arrived: they may be further back. */
@Composable
private fun OrderNotHere(
    key: OrderKey,
    accountViewModel: AccountViewModel,
    nav: INav,
    modifier: Modifier,
) {
    val history = accountViewModel.dataSources().account.giftWrapsHistory
    val isLoading by history.loadingMore.collectAsStateWithLifecycle()
    val status by history.status.collectAsStateWithLifecycle()
    LaunchedEffect(key, isLoading, status.exhausted) { if (!isLoading && !status.exhausted) history.advanceAll() }

    Column(modifier.fillMaxSize()) {
        if (status.exhausted) {
            EmptyState(
                title = stringRes(Res.string.market_order_not_here),
                description = stringRes(Res.string.market_order_not_here_help),
                onRefresh = { nav.nav(routeToMessage(key.counterpartOf(accountViewModel.userProfile().pubkeyHex), null, accountViewModel = accountViewModel)) },
                refreshLabel = stringRes(Res.string.market_open_conversation),
            )
        } else {
            LoadingState(stringRes(Res.string.market_order_loading))
        }
    }
}

/** Which form is open over the order. */
private sealed interface OrderDialog {
    data object Pay : OrderDialog

    data object MarkAsPaid : OrderDialog

    data object RequestPayment : OrderDialog

    data object CheckPayment : OrderDialog

    data class Ship(
        val status: ShippingStatus,
    ) : OrderDialog

    data object Cancel : OrderDialog
}

/** What the big button of an order does: the one step that moves it on. */
private fun primaryAction(
    order: MarketOrder,
    now: Long,
): Pair<StringResource, OrderAction>? {
    val actions = order.actions(now)
    val wanted =
        when (order.nextStep(now)) {
            OrderStep.SEND_AGAIN -> Res.string.market_checkout_send_again to OrderAction.SEND_AGAIN
            OrderStep.PAY -> Res.string.market_action_pay to OrderAction.PAY
            OrderStep.REQUEST_PAYMENT -> Res.string.market_action_request_payment to OrderAction.REQUEST_PAYMENT
            OrderStep.RENEW_REQUEST -> Res.string.market_action_request_again to OrderAction.REQUEST_PAYMENT
            OrderStep.VERIFY_PAYMENT -> Res.string.market_action_check_payment to OrderAction.CONFIRM_PAYMENT
            OrderStep.SHIP -> Res.string.market_action_ship to OrderAction.UPDATE_SHIPPING
            OrderStep.DELIVER -> Res.string.market_action_delivered to OrderAction.UPDATE_SHIPPING
            OrderStep.COMPLETE -> Res.string.market_action_complete to OrderAction.COMPLETE
            OrderStep.ORDER_NOT_SEEN, OrderStep.CHOOSE_VERSION, OrderStep.CLOSED -> null
        }
    return wanted?.takeIf { it.second in actions }
}

@Composable
fun OrderContent(
    order: MarketOrder,
    move: OrderMove?,
    payment: OrderPaymentRecord?,
    now: Long,
    desk: OrderDesk,
    accountViewModel: AccountViewModel,
    nav: INav,
    /** Opens the review form for a product address or a merchant. Null while there is none. */
    onReview: ((subject: String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val key = order.key
    var dialog by remember(key) { mutableStateOf<OrderDialog?>(null) }
    val step = order.nextStep(now)
    val primary = remember(order, now) { primaryAction(order, now) }

    val run: (OrderAction) -> Unit = { action ->
        when (action) {
            OrderAction.SEND_AGAIN -> desk.sendAgain(key)
            OrderAction.PAY -> dialog = OrderDialog.Pay
            OrderAction.MARK_AS_PAID -> dialog = OrderDialog.MarkAsPaid
            OrderAction.CANCEL -> dialog = OrderDialog.Cancel
            OrderAction.REQUEST_PAYMENT -> dialog = OrderDialog.RequestPayment
            OrderAction.CONFIRM_PAYMENT -> dialog = OrderDialog.CheckPayment
            OrderAction.UPDATE_SHIPPING -> dialog = OrderDialog.Ship(ShippingStatus.SHIPPED)
            OrderAction.ACKNOWLEDGE -> desk.setStatus(key, OrderStatus.PENDING)
            OrderAction.START_PROCESSING -> desk.setStatus(key, OrderStatus.PROCESSING)
            OrderAction.COMPLETE -> desk.setStatus(key, OrderStatus.COMPLETED)
        }
    }

    FormScreenColumn(modifier) {
        OrderHeader(order, step, now, primary, move) { action ->
            // Delivered needs no form; there is nothing left to say about the package.
            if (action == OrderAction.UPDATE_SHIPPING && step == OrderStep.DELIVER) desk.updateShipping(key, ShippingStatus.DELIVERED) else run(action)
        }
        // The header says that one already, with the button to try again.
        val isStillUnconfirmed = move?.action == OrderAction.SEND_AGAIN && move.failure == MarketNotice.NotConfirmedByRelay
        if (isStillUnconfirmed) {
            OrderNote(stringRes(Res.string.market_unconfirmed_still), MaterialSymbols.Warning, isWarning = true, modifier = Modifier.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Polite })
        } else if (move?.failure != null) {
            FailedMove(move, onRetry = { desk.retry(key) }, onDismiss = { desk.dismiss(key) })
        }
        if (!order.isUnconfirmed) NotDeliveredYet(order, accountViewModel)
        val running by accountViewModel.orderPayments.running.collectAsStateWithLifecycle()
        if (running == key) {
            // How it stands is only known once it ends.
            OrderNote(stringRes(Res.string.market_paying), MaterialSymbols.HourglassEmpty, modifier = Modifier.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Polite })
        } else if (move == null) {
            UnsettledPayment(payment, onSendReceipt = { desk.sendReceipt(key) }, onOpenPayment = { dialog = OrderDialog.Pay })
        }

        CounterpartCard(order, accountViewModel, nav)
        if (order.hasConflict) {
            order.versions.forEach { version ->
                ItemsSection(order.copy(creation = version), accountViewModel, nav, null)
                DeliverySection(version, accountViewModel)
                version.amountInSats()?.let { AmountRow(Res.string.market_amount_ordered, it, isMain = true) }
                OutlinedButton(onClick = { desk.chooseVersion(key, version.id) }, enabled = move?.isSending != true, modifier = Modifier.fillMaxWidth()) {
                    Text(stringRes(Res.string.market_version_choose))
                }
            }
        } else {
            ItemsSection(order, accountViewModel, nav, onReview.takeIf { order.myRole == OrderRole.BUYER && order.status == OrderStatus.COMPLETED })
            order.creation?.let { DeliverySection(it, accountViewModel) }
        }
        order.shippingDetails?.let { shipping ->
            FormSection(Res.string.market_shipping_section) {
                FormCard { Column(Modifier.padding(16.dp)) { ShippingFacts(shipping, order.myRole == OrderRole.MERCHANT) } }
            }
        }
        OtherActions(order, now, primary?.second, move, run) { nav.nav(problemMessage(order, it, accountViewModel)) }
        FormSection(Res.string.market_history) { OrderTimeline(order) }
        OrderIdRow(key.orderId)
    }

    val close = { dialog = null }
    when (val open = dialog) {
        null -> {}

        OrderDialog.Pay -> {
            PayOrderDialog(key, null, accountViewModel, nav, close)
        }

        OrderDialog.MarkAsPaid -> {
            MarkAsPaidDialog(order, accountViewModel.orderPayments.waitingElsewhere(key), desk, close)
        }

        OrderDialog.RequestPayment -> {
            RequestPaymentDialog(order, desk, close)
        }

        OrderDialog.CheckPayment -> {
            CheckPaymentDialog(order, accountViewModel, desk, close)
        }

        is OrderDialog.Ship -> {
            ShippingDialog(key, open.status, desk, close)
        }

        OrderDialog.Cancel -> {
            CancelOrderDialog(order, desk, close)
        }
    }
}

/**
 * The order already shows my last step, but no relay of the other side took it: they don't know yet.
 * The relay pool sends it again once it reconnects. Silent for messages of an earlier app run.
 */
@Composable
private fun NotDeliveredYet(
    order: MarketOrder,
    accountViewModel: AccountViewModel,
) {
    val mine =
        remember(order) {
            order.timeline
                .lastOrNull { it.message.pubKey == order.me }
                ?.message
                ?.id
        } ?: return
    val delivery by remember(mine) { accountViewModel.account.chatDeliveryTracker.deliveryFlow(mine) }.collectAsStateWithLifecycle()
    val isWaiting = delivery?.otherRecipients?.let { others -> others.isNotEmpty() && others.none { it.isDelivered } } == true
    // Every message waits a moment for its relays: only a wait worth telling shows.
    val isLate by produceState(false, mine, isWaiting) {
        value = false
        if (isWaiting) {
            delay(5_000)
            value = true
        }
    }
    if (isLate) OrderNote(stringRes(Res.string.market_not_delivered_yet), modifier = Modifier.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Polite })
}

private fun problemMessage(
    order: MarketOrder,
    draft: String,
    accountViewModel: AccountViewModel,
) = routeToMessage(order.counterpart, draft, accountViewModel = accountViewModel)

@Composable
private fun OrderHeader(
    order: MarketOrder,
    step: OrderStep,
    now: Long,
    primary: Pair<StringResource, OrderAction>?,
    move: OrderMove?,
    onPrimary: (OrderAction) -> Unit,
) {
    val standing = remember(order, now) { OrderStanding.of(order, now) }
    FormCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(standing.icon, contentDescription = null, modifier = Modifier.padding(top = 2.dp).size(26.dp), tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (standing.turn != null) TurnChip(stringRes(standing.turn), standing.isMyTurn)
                    Text(stringRes(standing.title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                    Text(stringRes(standing.explanation), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Amounts(order)
            if (step == OrderStep.PAY) {
                order
                    .liveRequests(now)
                    .firstOrNull()
                    ?.let { requestEnd(it, now) }
                    ?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            order.statusMessage?.content?.trim()?.ifEmpty { null }?.let { words ->
                if (order.isClosed) SelectionContainer { Text("“$words”", style = MaterialTheme.typography.bodyMedium, maxLines = 6, overflow = TextOverflow.Ellipsis) }
            }
            val cancellation = order.cancellation
            if (cancellation != null && !order.isCancelled) {
                OrderNote(stringRes(if (cancellation.by == order.myRole) Res.string.market_cancel_asked_by_you else Res.string.market_cancel_asked_by_them), MaterialSymbols.Warning, isWarning = true)
            }
            order.unsupportedStatus?.let { OrderNote(stringRes(Res.string.market_unknown_status, it.take(40))) }
            if (order.creationProblems.isNotEmpty()) OrderNote(stringRes(Res.string.market_order_malformed), MaterialSymbols.Warning, isWarning = true)
            if (primary != null) {
                Button(
                    onClick = { onPrimary(primary.second) },
                    // A message that has to go out first holds everything else back.
                    enabled = move == null || (!move.isSending && move.unsent == null),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    if (move?.isSending == true) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(stringRes(Res.string.market_sending))
                    } else {
                        Text(stringRes(primary.first))
                    }
                }
            } else if (move?.isSending == true) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
    }
}

/** The buyer's total beside the seller's: they often differ, and the difference is what to look at. */
@Composable
private fun Amounts(order: MarketOrder) {
    val proposed = order.proposedSats
    val requested = order.requestedSats
    if (proposed == null && requested == null) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (proposed != null) AmountRow(Res.string.market_amount_ordered, proposed, isMain = requested == null)
        if (requested != null) AmountRow(if (order.myRole == OrderRole.MERCHANT) Res.string.market_amount_you_requested else Res.string.market_amount_requested, requested, isMain = true)
        if (proposed != null && requested != null && proposed != requested) {
            val difference = satsText(if (requested > proposed) requested - proposed else proposed - requested)
            OrderNote(stringRes(if (requested > proposed) Res.string.market_amount_more else Res.string.market_amount_less, difference))
        }
    }
}

@Composable
private fun AmountRow(
    label: StringResource,
    sats: Long,
    isMain: Boolean,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringRes(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(satsText(sats), style = if (isMain) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium, fontWeight = if (isMain) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
private fun FailedMove(
    move: OrderMove,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    val notice = move.failure ?: return
    val text = remember(notice) { notice.text() }
    ProblemCard(stringRes(text.title), text.message.renderText()) {
        // A message that was written has to go out: the order here shows it already.
        if (move.unsent == null) TextButton(onClick = onDismiss) { Text(stringRes(Res.string.market_dismiss)) }
        TextButton(onClick = onRetry) { Text(stringRes(Res.string.market_try_again)) }
    }
}

@Composable
private fun ProblemCard(
    title: String,
    body: String,
    buttons: @Composable () -> Unit,
) {
    FormCard {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(MaterialSymbols.Warning, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.error)
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
            }
            Text(body, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp, end = 8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { buttons() }
        }
    }
}

/** A payment made from this device that isn't over: the money moved or may have, and the seller doesn't know. */
@Composable
private fun UnsettledPayment(
    payment: OrderPaymentRecord?,
    onSendReceipt: () -> Unit,
    onOpenPayment: () -> Unit,
) {
    when (payment?.state) {
        OrderPaymentState.PAID if (payment.returning) -> {
            ProblemCard(stringRes(Res.string.market_pay_going_back), stringRes(Res.string.market_notice_ecash_going_back)) {
                TextButton(onClick = onOpenPayment) { Text(stringRes(Res.string.market_see_payment)) }
            }
        }

        OrderPaymentState.PAID -> {
            ProblemCard(stringRes(Res.string.market_receipt_not_sent_title), stringRes(Res.string.market_notice_receipt_not_sent)) {
                // Ecash the seller never got can also go back.
                if (payment.canGoBack) TextButton(onClick = onOpenPayment) { Text(stringRes(Res.string.market_see_payment)) }
                TextButton(onClick = onSendReceipt) { Text(stringRes(Res.string.market_send_receipt)) }
            }
        }

        OrderPaymentState.UNCLEAR, OrderPaymentState.PAYING, OrderPaymentState.ELSEWHERE -> {
            ProblemCard(stringRes(Res.string.market_payment_open_title), stringRes(Res.string.market_payment_open)) {
                TextButton(onClick = onOpenPayment) { Text(stringRes(Res.string.market_see_payment)) }
            }
        }

        OrderPaymentState.RECEIPT_SENT, null -> {}
    }
}

@Composable
private fun CounterpartCard(
    order: MarketOrder,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    FormCard {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            UserPicture(order.counterpart, 40.dp, accountViewModel = accountViewModel, nav = nav)
            Column(Modifier.weight(1f)) {
                Text(
                    stringRes(if (order.myRole == OrderRole.BUYER) Res.string.market_the_seller else Res.string.market_the_buyer),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LoadUser(order.counterpart) { user -> if (user != null) UsernameDisplay(user, accountViewModel = accountViewModel) }
            }
            FilledTonalButton(onClick = { nav.nav(routeToMessage(order.counterpart, null, accountViewModel = accountViewModel)) }) {
                Icon(MaterialSymbols.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringRes(Res.string.market_message))
            }
        }
    }
}

@Composable
private fun ItemsSection(
    order: MarketOrder,
    accountViewModel: AccountViewModel,
    nav: INav,
    onReview: ((String) -> Unit)?,
) {
    val creation = order.creation ?: return
    FormSection(Res.string.market_items) {
        FormCard {
            if (order.items.isEmpty()) Text(stringRes(Res.string.market_order_without_items), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
            order.items.forEachIndexed { index, item ->
                if (index > 0) FormDivider()
                OrderedProduct(item.address, order.key.merchant, accountViewModel) { title, image ->
                    Row(
                        Modifier.fillMaxWidth().clickable(role = Role.Button) { nav.nav(Route.Note(item.address.toValue())) }.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        MarketThumbnail(image, 56.dp)
                        Column(Modifier.weight(1f)) {
                            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(stringRes(Res.string.market_quantity_is, formatGrouped(item.quantity)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (onReview != null) {
                        val named = stringRes(Res.string.market_review_product_named, title)
                        TextButton(
                            onClick = { onReview(item.address.toValue()) },
                            modifier = Modifier.padding(start = 72.dp).semantics { contentDescription = named },
                        ) {
                            Icon(MaterialSymbols.StarBorder, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringRes(Res.string.market_review_product))
                        }
                    }
                }
            }
            val note = creation.content.trim()
            if (note.isNotEmpty()) {
                FormDivider()
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(stringRes(Res.string.market_buyer_note), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SelectionContainer { Text(note, style = MaterialTheme.typography.bodyMedium) }
                }
            }
        }
    }
}

/** Where the order goes and how to reach the buyer, as they wrote it, with one button to copy it. */
@Composable
private fun DeliverySection(
    creation: OrderCreationEvent,
    accountViewModel: AccountViewModel,
) {
    val lines = remember(creation) { creation.addressLines() }
    val courierNote =
        creation
            .address()
            ?.note
            ?.trim()
            ?.ifEmpty { null }
    val contact = listOfNotNull(creation.phone()?.trim()?.ifEmpty { null }, creation.email()?.trim()?.ifEmpty { null })
    val shippingName = shippingOptionName(creation, accountViewModel)
    if (lines.isEmpty() && courierNote == null && contact.isEmpty() && shippingName == null) return
    FormSection(Res.string.market_delivery) {
        FormCard {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (shippingName != null) Text(shippingName, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            (lines + contact).forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
                        }
                    }
                    if (courierNote != null) Text(courierNote, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (lines.isNotEmpty()) CopyOrderText((lines + contact + listOfNotNull(courierNote)).joinToString("\n"), stringRes(Res.string.market_copy_address))
            }
        }
    }
}

/**
 * What the seller calls the option the buyer picked, asked for when it isn't here yet. Only the
 * seller's own: the buyer writes the address, and could name one that says anything.
 */
@Composable
private fun shippingOptionName(
    creation: OrderCreationEvent,
    accountViewModel: AccountViewModel,
): String? {
    val address = remember(creation) { creation.shippingOption()?.normalized()?.takeIf { it.kind == ShippingOptionEvent.KIND && it.pubKeyHex == creation.merchant()?.lowercase() } } ?: return null
    val note = remember(address) { LocalCache.getOrCreateAddressableNote(address) }
    val option by observeNoteEvent<ShippingOptionEvent>(note, accountViewModel)
    return option?.title()?.ifBlank { null }
}

/** Everything else this side may do, and the way to say that something went wrong. */
@Composable
private fun OtherActions(
    order: MarketOrder,
    now: Long,
    primary: OrderAction?,
    move: OrderMove?,
    run: (OrderAction) -> Unit,
    onReport: (draft: String) -> Unit,
) {
    val isFree = move == null || (!move.isSending && move.unsent == null)
    val actions = remember(order, now) { order.actions(now) }
    val rows =
        SecondaryActions
            // Allowed at any time, but "preparing it" after it left only confuses the buyer.
            .filterNot { it.action == OrderAction.START_PROCESSING && order.shipping != null }
            .filter { it.action in actions && (it.action != primary || (it.action == OrderAction.UPDATE_SHIPPING && order.nextStep(now) == OrderStep.DELIVER)) }
    val draft = stringRes(Res.string.market_problem_draft, order.key.orderId) + " "
    FormSection(Res.string.market_actions) {
        FormCard {
            rows.forEach { row ->
                val isSending = move?.isSending == true && move.action == row.action
                val title = if (row.action == OrderAction.CONFIRM_PAYMENT && order.hasPaymentClaim) Res.string.market_action_check_payment else row.title
                ActionRow(row.icon, stringRes(title), row.help(order), isFree, isSending, row.isDanger) { run(row.action) }
                FormDivider(FormDividerIconIndent)
            }
            ActionRow(MaterialSymbols.Flag, stringRes(Res.string.market_action_report), stringRes(if (order.myRole == OrderRole.BUYER) Res.string.market_action_report_seller_help else Res.string.market_action_report_buyer_help), true, false, false) { onReport(draft) }
        }
    }
}

private class SecondaryAction(
    val action: OrderAction,
    val icon: MaterialSymbol,
    val title: StringResource,
    val help: @Composable (MarketOrder) -> String?,
    val isDanger: Boolean = false,
)

private val SecondaryActions =
    listOf(
        SecondaryAction(OrderAction.MARK_AS_PAID, MaterialSymbols.Payment, Res.string.market_action_mark_as_paid, { stringRes(Res.string.market_action_mark_as_paid_help) }),
        SecondaryAction(OrderAction.ACKNOWLEDGE, MaterialSymbols.CheckCircle, Res.string.market_action_acknowledge, { stringRes(Res.string.market_action_acknowledge_help) }),
        SecondaryAction(OrderAction.REQUEST_PAYMENT, MaterialSymbols.Payment, Res.string.market_action_request_again, { stringRes(Res.string.market_action_request_again_help) }),
        SecondaryAction(OrderAction.CONFIRM_PAYMENT, MaterialSymbols.Paid, Res.string.market_action_confirm, { stringRes(Res.string.market_action_confirm_help) }),
        SecondaryAction(OrderAction.START_PROCESSING, MaterialSymbols.Schedule, Res.string.market_action_processing, { stringRes(Res.string.market_action_processing_help) }),
        SecondaryAction(OrderAction.UPDATE_SHIPPING, MaterialSymbols.AutoMirrored.Send, Res.string.market_action_update_shipping, { stringRes(Res.string.market_action_update_shipping_help) }),
        SecondaryAction(OrderAction.COMPLETE, MaterialSymbols.CheckCircle, Res.string.market_action_complete, { stringRes(Res.string.market_action_complete_help) }),
        SecondaryAction(
            OrderAction.CANCEL,
            MaterialSymbols.Cancel,
            Res.string.market_action_cancel,
            { order -> if (order.isConfirmed || order.hasPaymentClaim) stringRes(Res.string.market_action_cancel_paid_help) else null },
            isDanger = true,
        ),
    )

@Composable
private fun ActionRow(
    icon: MaterialSymbol,
    title: String,
    help: String?,
    isEnabled: Boolean,
    isSending: Boolean,
    isDanger: Boolean,
    onClick: () -> Unit,
) {
    FormControlRow(
        title = title,
        subtitle = help,
        icon = icon,
        enabled = isEnabled || isSending,
        isDanger = isDanger,
        modifier = Modifier.clickable(enabled = isEnabled, role = Role.Button, onClick = onClick),
    ) {
        if (isSending) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        } else {
            Icon(MaterialSymbols.ChevronRight, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun OrderIdRow(orderId: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(stringRes(Res.string.market_order_id), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SelectionContainer { Text(orderId, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        CopyOrderText(orderId, stringRes(Res.string.market_copy_order_id))
    }
}
