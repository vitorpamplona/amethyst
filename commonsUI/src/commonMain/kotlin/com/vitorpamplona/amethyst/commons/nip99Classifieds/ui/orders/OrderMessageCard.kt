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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.IgnoredReason
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.MarketOrder
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderAction
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderMessageSummary
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTimelineEntry
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.orders.pay.PayOrderDialog
import com.vitorpamplona.amethyst.commons.notices.ui.renderText
import com.vitorpamplona.amethyst.commons.notices.ui.txt
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.market_action_pay
import com.vitorpamplona.amethyst.commons.resources.market_amount_missing
import com.vitorpamplona.amethyst.commons.resources.market_card_order
import com.vitorpamplona.amethyst.commons.resources.market_card_payment_request
import com.vitorpamplona.amethyst.commons.resources.market_open_order
import com.vitorpamplona.amethyst.commons.resources.market_request_answered
import com.vitorpamplona.amethyst.commons.resources.market_request_ended
import com.vitorpamplona.amethyst.commons.resources.market_request_pay_by
import com.vitorpamplona.amethyst.commons.resources.market_request_unusable
import com.vitorpamplona.amethyst.commons.resources.market_the_buyer
import com.vitorpamplona.amethyst.commons.resources.market_the_seller
import com.vitorpamplona.amethyst.commons.resources.market_you
import com.vitorpamplona.amethyst.commons.resources.market_you_said_you_paid
import com.vitorpamplona.amethyst.commons.resources.market_you_said_you_paid_no_amount
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormDivider
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.DateTimeStyle
import com.vitorpamplona.amethyst.commons.ui.note.formatDateTime
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderCreationEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderRole
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderStatusEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentReceiptEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentRequestEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.ShippingUpdateEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.ShippingStatus

/** What a message about an order says in a few words, from the reader's side of the conversation. */
@Composable
private fun messageLine(
    message: OrderMessageEvent,
    isMine: Boolean,
): String {
    val summary = remember(message) { OrderMessageSummary.of(message) }
    if (isMine && summary is OrderMessageSummary.PaymentClaimed) {
        return summary.amountInSats?.let { stringRes(Res.string.market_you_said_you_paid, satsText(it)) } ?: stringRes(Res.string.market_you_said_you_paid_no_amount)
    }
    return summary.txt().renderText()
}

/**
 * An order message in a chat bubble, a notification or a quote: what it says in plain words, and a
 * way to its order. It never shows the address or an invoice; the order's own screen has those.
 */
@Composable
fun OrderMessageCard(
    message: OrderMessageEvent,
    isQuoted: Boolean,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val book = accountViewModel.account.orderBook
    val orders by book.orders.collectAsStateWithLifecycle()
    val order = remember(message, orders) { book.orderOf(message) }
    val isMine = accountViewModel.isLoggedUser(message.pubKey)

    if (isQuoted) {
        Text(messageLine(message, isMine), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        return
    }
    val ignored = remember(message, order) { order?.timeline?.firstOrNull { it.message.id == message.id }?.ignored }
    var isPaying by remember { mutableStateOf(false) }

    OrderMessageBody(
        message = message,
        order = order,
        isMine = isMine,
        ignored = ignored,
        accountViewModel = accountViewModel,
        onOpen = order?.let { { nav.nav(Route.MarketOrder(it.key.toValue())) } },
        onPay = { isPaying = true },
    )
    if (isPaying && order != null) PayOrderDialog(order.key, message.id, accountViewModel, nav) { isPaying = false }
}

@Composable
private fun OrderMessageBody(
    message: OrderMessageEvent,
    order: MarketOrder?,
    isMine: Boolean,
    ignored: IgnoredReason?,
    accountViewModel: AccountViewModel,
    onOpen: (() -> Unit)?,
    onPay: () -> Unit,
) {
    // Narrow enough for a phone's bubble, wide enough for a price next to a picture.
    Column(Modifier.widthIn(min = 220.dp, max = 360.dp).padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when (message) {
            is OrderCreationEvent -> {
                Text(stringRes(Res.string.market_card_order), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OrderHeadline(message.items(), message.recipient(), accountViewModel, 56.dp) {
                    message.amountInSats()?.let { Text(satsText(it), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold) }
                }
            }

            is PaymentRequestEvent -> {
                RequestCard(message, order, onPay.takeIf { ignored == null && order?.myRole == OrderRole.BUYER })
            }

            else -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(message.symbol(), contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(messageLine(message, isMine), style = MaterialTheme.typography.titleSmall)
                }
                if (message is ShippingUpdateEvent) ShippingFacts(message, isMine)
            }
        }
        val words = message.content.trim()
        if (words.isNotEmpty()) SelectionContainer { Text(words, style = MaterialTheme.typography.bodyMedium, maxLines = 12, overflow = TextOverflow.Ellipsis) }
        if (ignored != null) OrderNote(stringRes(ignored.text()))
        if (onOpen != null) {
            TextButton(onClick = onOpen, contentPadding = PaddingValues(horizontal = 0.dp)) { Text(stringRes(Res.string.market_open_order)) }
        }
    }
}

@Composable
private fun RequestCard(
    request: PaymentRequestEvent,
    order: MarketOrder?,
    onPay: (() -> Unit)?,
) {
    val now = rememberOrderNow()
    Text(stringRes(Res.string.market_card_payment_request), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(
        request.amountInSats()?.let { satsText(it) } ?: stringRes(Res.string.market_amount_missing),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
    )
    // Without the order nobody can tell whether it still waits for a payment.
    if (order == null) return
    val isLive = order.liveRequests(now).any { it.id == request.id }
    val state =
        when {
            order.isAnswered(request) -> stringRes(Res.string.market_request_answered)
            isLive -> requestEnd(request, now)
            order.isClosed || order.isConfirmed -> null
            request.hasEnded(now) -> stringRes(Res.string.market_request_ended)
            else -> stringRes(Res.string.market_request_unusable)
        }
    if (state != null) Text(state, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (isLive && onPay != null && OrderAction.PAY in order.actions(now)) {
        Button(onClick = onPay) { Text(stringRes(Res.string.market_action_pay)) }
    }
}

/** When the last way to pay [request] ends, or null when it doesn't. */
@Composable
fun requestEnd(
    request: PaymentRequestEvent,
    now: Long,
): String? {
    val ends = request.paymentOptions().filterNot { request.isExpired(it, now) }.map { request.expiresAt(it) }
    if (ends.isEmpty() || ends.any { it == null }) return null
    val last = ends.filterNotNull().max()
    return stringRes(Res.string.market_request_pay_by, formatDateTime(last * 1000, DateTimeStyle.MEDIUM, DateTimeStyle.SHORT))
}

private fun OrderMessageEvent.symbol(): MaterialSymbol =
    when (this) {
        is PaymentReceiptEvent -> {
            MaterialSymbols.Payment
        }

        is ShippingUpdateEvent -> {
            if (status() == ShippingStatus.EXCEPTION) MaterialSymbols.Warning else MaterialSymbols.AutoMirrored.Send
        }

        is OrderStatusEvent -> {
            when (status()) {
                OrderStatus.CANCELLED -> MaterialSymbols.Cancel
                OrderStatus.CONFIRMED, OrderStatus.COMPLETED -> MaterialSymbols.CheckCircle
                OrderStatus.PENDING, OrderStatus.PROCESSING -> MaterialSymbols.Schedule
                null -> MaterialSymbols.Info
            }
        }

        else -> {
            MaterialSymbols.Info
        }
    }

/** The order's history, oldest first: what counted, and what didn't with the reason. */
@Composable
fun OrderTimeline(order: MarketOrder) {
    FormCard {
        order.timeline.forEachIndexed { index, entry ->
            if (index > 0) FormDivider()
            TimelineRow(entry, order)
        }
    }
}

@Composable
private fun TimelineRow(
    entry: OrderTimelineEntry,
    order: MarketOrder,
) {
    val message = entry.message
    val isMine = message.pubKey == order.me
    val who =
        when {
            isMine -> Res.string.market_you
            message.pubKey == order.key.merchant -> Res.string.market_the_seller
            else -> Res.string.market_the_buyer
        }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringRes(who), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                formatDateTime(message.createdAt * 1000, DateTimeStyle.MEDIUM, DateTimeStyle.SHORT),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            messageLine(message, isMine),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (entry.ignored == null) FontWeight.Medium else FontWeight.Normal,
            color = if (entry.ignored == null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // The buyer's note has its own place at the top of the order.
        val words = if (message is OrderCreationEvent) "" else message.content.trim()
        if (words.isNotEmpty()) SelectionContainer { Text(words, style = MaterialTheme.typography.bodyMedium, maxLines = 12, overflow = TextOverflow.Ellipsis) }
        entry.ignored?.let { OrderNote(stringRes(it.text())) }
    }
}
