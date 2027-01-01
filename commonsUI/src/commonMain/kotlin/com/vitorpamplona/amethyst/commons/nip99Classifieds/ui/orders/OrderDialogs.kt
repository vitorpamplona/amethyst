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

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.InvoiceSource
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.MarketOrder
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderDesk
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.PaymentElsewhere
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.ProofVerdict
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.ReceiptCheck
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.askedPayment
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.sell.MarketTextField
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.market_action_cancel
import com.vitorpamplona.amethyst.commons.resources.market_action_check_payment
import com.vitorpamplona.amethyst.commons.resources.market_action_confirm
import com.vitorpamplona.amethyst.commons.resources.market_action_mark_as_paid
import com.vitorpamplona.amethyst.commons.resources.market_action_request_payment
import com.vitorpamplona.amethyst.commons.resources.market_arrives_in
import com.vitorpamplona.amethyst.commons.resources.market_arrives_unknown
import com.vitorpamplona.amethyst.commons.resources.market_buyer_proposed
import com.vitorpamplona.amethyst.commons.resources.market_buyer_says_paid
import com.vitorpamplona.amethyst.commons.resources.market_buyer_says_paid_no_amount
import com.vitorpamplona.amethyst.commons.resources.market_cancel_paid_buyer
import com.vitorpamplona.amethyst.commons.resources.market_cancel_paid_seller
import com.vitorpamplona.amethyst.commons.resources.market_cancel_reason
import com.vitorpamplona.amethyst.commons.resources.market_cancel_title
import com.vitorpamplona.amethyst.commons.resources.market_cancel_unpaid_buyer
import com.vitorpamplona.amethyst.commons.resources.market_cancel_unpaid_seller
import com.vitorpamplona.amethyst.commons.resources.market_carrier
import com.vitorpamplona.amethyst.commons.resources.market_check_your_wallet
import com.vitorpamplona.amethyst.commons.resources.market_check_your_wallet_for
import com.vitorpamplona.amethyst.commons.resources.market_copy_transaction
import com.vitorpamplona.amethyst.commons.resources.market_days
import com.vitorpamplona.amethyst.commons.resources.market_hours
import com.vitorpamplona.amethyst.commons.resources.market_invoice
import com.vitorpamplona.amethyst.commons.resources.market_keep_order
import com.vitorpamplona.amethyst.commons.resources.market_mark_as_paid_body
import com.vitorpamplona.amethyst.commons.resources.market_mark_as_paid_impossible
import com.vitorpamplona.amethyst.commons.resources.market_message_optional
import com.vitorpamplona.amethyst.commons.resources.market_no_receipt
import com.vitorpamplona.amethyst.commons.resources.market_no_wallet_to_be_paid
import com.vitorpamplona.amethyst.commons.resources.market_not_yet
import com.vitorpamplona.amethyst.commons.resources.market_notice_invoice_expired
import com.vitorpamplona.amethyst.commons.resources.market_notice_invoice_other_amount
import com.vitorpamplona.amethyst.commons.resources.market_notice_invoice_unusable
import com.vitorpamplona.amethyst.commons.resources.market_optional
import com.vitorpamplona.amethyst.commons.resources.market_paid_to
import com.vitorpamplona.amethyst.commons.resources.market_paid_to_address
import com.vitorpamplona.amethyst.commons.resources.market_paid_to_other
import com.vitorpamplona.amethyst.commons.resources.market_paid_to_other_help
import com.vitorpamplona.amethyst.commons.resources.market_paid_to_wallet
import com.vitorpamplona.amethyst.commons.resources.market_payable_for
import com.vitorpamplona.amethyst.commons.resources.market_payment_proof
import com.vitorpamplona.amethyst.commons.resources.market_payment_proof_help
import com.vitorpamplona.amethyst.commons.resources.market_proof_problem_missing
import com.vitorpamplona.amethyst.commons.resources.market_request_message_example
import com.vitorpamplona.amethyst.commons.resources.market_sats_unit
import com.vitorpamplona.amethyst.commons.resources.market_send_request
import com.vitorpamplona.amethyst.commons.resources.market_send_update
import com.vitorpamplona.amethyst.commons.resources.market_shipping_section
import com.vitorpamplona.amethyst.commons.resources.market_status
import com.vitorpamplona.amethyst.commons.resources.market_tell_seller
import com.vitorpamplona.amethyst.commons.resources.market_total
import com.vitorpamplona.amethyst.commons.resources.market_total_help
import com.vitorpamplona.amethyst.commons.resources.market_total_missing
import com.vitorpamplona.amethyst.commons.resources.market_tracking
import com.vitorpamplona.amethyst.commons.resources.market_tracking_help
import com.vitorpamplona.amethyst.commons.resources.market_transaction
import com.vitorpamplona.amethyst.commons.ui.components.CashuPreview
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormDivider
import com.vitorpamplona.amethyst.commons.ui.components.FormRadioRow
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.formDangerButtonColors
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderRole
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentProblem
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentMedium
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentProofTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.ShippingStatus
import com.vitorpamplona.quartz.utils.TimeUtils
import org.jetbrains.compose.resources.StringResource

/** A form over an order: what it is about, its fields, and one button that sends it. */
@Composable
private fun OrderFormDialog(
    title: StringResource,
    confirm: StringResource,
    canConfirm: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismiss: StringResource = Res.string.cancel,
    isDanger: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        // The fields have the dialog's usual colour: on the page's own they can be seen.
        modifier = Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, AlertDialogDefaults.shape),
        containerColor = MaterialTheme.colorScheme.background,
        title = { Text(stringRes(title)) },
        text = { Column(Modifier.keyboardVerticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp), content = content) },
        confirmButton = {
            Button(
                enabled = canConfirm,
                colors = if (isDanger) formDangerButtonColors() else ButtonDefaults.buttonColors(),
                onClick = {
                    // Closed first: the order shows how the send goes, and a second tap finds no button.
                    onDismiss()
                    onConfirm()
                },
            ) { Text(stringRes(confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringRes(dismiss)) } },
    )
}

@Composable
private fun MessageField(
    value: String,
    placeholder: StringResource,
    onChange: (String) -> Unit,
) = LabeledField(Res.string.market_message_optional) { FormTextField(value, onChange, placeholder = stringRes(placeholder)) }

private const val HOUR = 3_600L
private const val DAY = 24 * HOUR

/** The seller asks for the money: how much, with which invoice, and until when. */
@Composable
fun RequestPaymentDialog(
    order: MarketOrder,
    desk: OrderDesk,
    onDismiss: () -> Unit,
) {
    val sources = remember { desk.invoices.sources() }
    var amount by rememberSaveable { mutableStateOf((order.requestedSats ?: order.proposedSats)?.toString().orEmpty()) }
    // The index of the picked source; past the end is an invoice the seller pastes.
    var picked by rememberSaveable { mutableStateOf(0) }
    var invoice by rememberSaveable { mutableStateOf("") }
    var expiry by rememberSaveable { mutableStateOf(DAY) }
    var message by rememberSaveable { mutableStateOf("") }

    val sats = amount.trim().toLongOrNull()?.takeIf { it > 0 }
    val source = sources.getOrNull(picked)
    val invoiceProblem = if (source == null && invoice.isNotBlank() && sats != null) remember(invoice, sats) { writtenInvoiceProblem(invoice, sats) } else null

    OrderFormDialog(
        title = Res.string.market_action_request_payment,
        confirm = Res.string.market_send_request,
        canConfirm = sats != null && (source != null || (invoice.isNotBlank() && invoiceProblem == null)),
        onConfirm = { if (sats != null) desk.requestPayment(order.key, sats, source ?: InvoiceSource.Written(invoice), expiry, message.trim()) },
        onDismiss = onDismiss,
    ) {
        val proposed = order.proposedSats
        MarketTextField(
            label = Res.string.market_total,
            value = amount,
            onValueChange = { typed -> amount = typed.filter { it.isDigit() }.take(15) },
            isNumber = true,
            suffix = stringRes(Res.string.market_sats_unit),
            error = if (sats == null) stringRes(Res.string.market_total_missing) else null,
            helper = if (proposed != null && sats != proposed) stringRes(Res.string.market_buyer_proposed, satsText(proposed)) else stringRes(Res.string.market_total_help),
        )
        LabeledField(Res.string.market_paid_to) {
            FormCard(Modifier.selectableGroup()) {
                sources.forEachIndexed { index, option ->
                    val (title, help) = option.words()
                    FormRadioRow(title, selected = picked == index, onClick = { picked = index }, subtitle = help)
                    FormDivider()
                }
                FormRadioRow(stringRes(Res.string.market_paid_to_other), selected = source == null, onClick = { picked = sources.size }, subtitle = stringRes(Res.string.market_paid_to_other_help))
            }
        }
        if (sources.isEmpty()) OrderNote(stringRes(Res.string.market_no_wallet_to_be_paid))
        if (source == null) {
            LabeledField(Res.string.market_invoice, helper = invoiceProblem?.let { stringRes(it) }, isError = invoiceProblem != null) {
                FormTextField(invoice, { invoice = it.trim() }, placeholder = "lnbc…", isError = invoiceProblem != null)
            }
        }
        LabeledField(Res.string.market_payable_for) {
            ChoiceChips(
                listOf(HOUR to pluralStringRes(Res.plurals.market_hours, 1, 1), DAY to pluralStringRes(Res.plurals.market_days, 1, 1), 7 * DAY to pluralStringRes(Res.plurals.market_days, 7, 7)),
                expiry,
            ) { expiry = it }
        }
        MessageField(message, Res.string.market_request_message_example) { message = it }
    }
}

private fun writtenInvoiceProblem(
    invoice: String,
    sats: Long,
): StringResource? {
    val problems = InvoiceSource.Written(invoice).problems(sats)
    return when {
        problems.isEmpty() -> null
        PaymentProblem.AMOUNT_DIFFERS in problems -> Res.string.market_notice_invoice_other_amount
        PaymentProblem.EXPIRED in problems -> Res.string.market_notice_invoice_expired
        else -> Res.string.market_notice_invoice_unusable
    }
}

@Composable
private fun InvoiceSource.words(): Pair<String, String?> =
    when (this) {
        is InvoiceSource.Wallet -> stringRes(Res.string.market_paid_to_wallet) to name.ifBlank { null }
        is InvoiceSource.LightningAddress -> stringRes(Res.string.market_paid_to_address) to address
        is InvoiceSource.Written -> stringRes(Res.string.market_paid_to_other) to null
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChoiceChips(
    choices: List<Pair<T, String>>,
    current: T,
    onPick: (T) -> Unit,
) {
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.forEach { (value, label) -> FilterChip(selected = value == current, onClick = { onPick(value) }, label = { Text(label) }) }
    }
}

/** What the buyer's receipt proves and doesn't. The seller confirms after looking in their own wallet. */
@Composable
fun CheckPaymentDialog(
    order: MarketOrder,
    accountViewModel: AccountViewModel,
    desk: OrderDesk,
    onDismiss: () -> Unit,
) {
    val book = accountViewModel.account.orderBook
    val check = remember(order) { order.receipts.firstOrNull()?.let { receipt -> ReceiptCheck.of(receipt, order) { book.otherUsesOf(it, receipt.id) } } }
    OrderFormDialog(
        title = Res.string.market_action_check_payment,
        confirm = Res.string.market_action_confirm,
        canConfirm = true,
        onConfirm = { desk.setStatus(order.key, OrderStatus.CONFIRMED) },
        onDismiss = onDismiss,
        dismiss = Res.string.market_not_yet,
    ) {
        if (check == null) {
            Text(stringRes(Res.string.market_no_receipt), style = MaterialTheme.typography.bodyMedium)
        } else {
            ReceiptWords(check, accountViewModel)
        }
        val expected = order.requestedSats ?: order.proposedSats
        val advice = if (expected != null) stringRes(Res.string.market_check_your_wallet_for, satsText(expected)) else stringRes(Res.string.market_check_your_wallet)
        Text(advice, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ReceiptWords(
    check: ReceiptCheck,
    accountViewModel: AccountViewModel,
) {
    val claimed = check.amountInSats
    Text(
        if (claimed != null) stringRes(Res.string.market_buyer_says_paid, satsText(claimed)) else stringRes(Res.string.market_buyer_says_paid_no_amount),
        style = MaterialTheme.typography.bodyLarge,
    )
    if (check.proofs.isEmpty()) OrderNote(stringRes(Res.string.market_proof_problem_missing), MaterialSymbols.Warning, isWarning = true)
    // More proofs than anybody sends would only hide the first ones.
    check.proofs.sortedBy { it.verdict.ordinal }.take(MAX_PROOFS).forEach { proof ->
        val isBad = proof.verdict == ProofVerdict.DOES_NOT_PROVE_IT
        val icon =
            when (proof.verdict) {
                ProofVerdict.MATCHES_MY_INVOICE -> MaterialSymbols.CheckCircle
                ProofVerdict.CHECK_YOURSELF -> MaterialSymbols.Info
                ProofVerdict.DOES_NOT_PROVE_IT -> MaterialSymbols.Warning
            }
        OrderNote(stringRes(proof.verdict.text()), icon, isBad)
        proof.problems
            .mapNotNull { it.proofText() }
            .distinct()
            .forEach { OrderNote(stringRes(it)) }
        proof.doubts.forEach { OrderNote(stringRes(it.text())) }
        ProofReference(proof.proof, accountViewModel)
    }
}

private const val MAX_PROOFS = 5

/** What the seller needs to look the payment up: the transaction, or the ecash itself, which is only money once taken. */
@Composable
private fun ProofReference(
    proof: PaymentProofTag,
    accountViewModel: AccountViewModel,
) {
    val token = proof.proof?.trim()?.takeIf { proof.medium == PaymentMedium.ECASH && it.startsWith("cashu", ignoreCase = true) }
    if (token != null) {
        CashuPreview(token, accountViewModel)
    } else if (proof.medium == PaymentMedium.BITCOIN) {
        val transaction = proof.proof?.trim()?.ifEmpty { null } ?: return
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringRes(Res.string.market_transaction), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(transaction, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            CopyOrderText(transaction, stringRes(Res.string.market_copy_transaction))
        }
    }
}

/** Where the package is: the status, who carries it, and when it should arrive. */
@Composable
fun ShippingDialog(
    key: OrderKey,
    first: ShippingStatus,
    desk: OrderDesk,
    onDismiss: () -> Unit,
) {
    val last = remember(key) { desk.shippingOf(key) }
    var status by remember { mutableStateOf(first) }
    var carrier by rememberSaveable { mutableStateOf(last?.carrier().orEmpty()) }
    var tracking by rememberSaveable { mutableStateOf(last?.tracking().orEmpty()) }
    var days by rememberSaveable { mutableStateOf(0) }
    var message by rememberSaveable { mutableStateOf("") }
    OrderFormDialog(
        title = Res.string.market_shipping_section,
        confirm = Res.string.market_send_update,
        canConfirm = true,
        onConfirm = { desk.updateShipping(key, status, tracking, carrier, if (days > 0) TimeUtils.now() + days * DAY else null, message.trim()) },
        onDismiss = onDismiss,
    ) {
        LabeledField(Res.string.market_status) { ChoiceChips(ShippingStatus.entries.map { it to stringRes(it.label()) }, status) { status = it } }
        MarketTextField(Res.string.market_carrier, carrier, { carrier = it }, placeholder = stringRes(Res.string.market_optional))
        MarketTextField(Res.string.market_tracking, tracking, { tracking = it }, placeholder = stringRes(Res.string.market_optional), helper = stringRes(Res.string.market_tracking_help))
        if (status == ShippingStatus.PROCESSING || status == ShippingStatus.SHIPPED) {
            LabeledField(Res.string.market_arrives_in) {
                ChoiceChips(listOf(0 to stringRes(Res.string.market_arrives_unknown)) + EtaDays.map { it to pluralStringRes(Res.plurals.market_days, it, it) }, days) { days = it }
            }
        }
        MessageField(message, Res.string.market_optional) { message = it }
    }
}

private val EtaDays = listOf(1, 3, 7, 14, 30)

/** Cancelling tells the other side; after a payment it is only a wish, and no money comes back by itself. */
@Composable
fun CancelOrderDialog(
    order: MarketOrder,
    desk: OrderDesk,
    onDismiss: () -> Unit,
) {
    var reason by rememberSaveable { mutableStateOf("") }
    val isBuyer = order.myRole == OrderRole.BUYER
    val isPaid = order.isConfirmed || order.hasPaymentClaim
    OrderFormDialog(
        title = Res.string.market_cancel_title,
        confirm = Res.string.market_action_cancel,
        canConfirm = true,
        onConfirm = { desk.cancel(order.key, reason.trim()) },
        onDismiss = onDismiss,
        dismiss = Res.string.market_keep_order,
        isDanger = true,
    ) {
        Text(
            stringRes(
                when {
                    isPaid && isBuyer -> Res.string.market_cancel_paid_buyer
                    isPaid -> Res.string.market_cancel_paid_seller
                    isBuyer -> Res.string.market_cancel_unpaid_buyer
                    else -> Res.string.market_cancel_unpaid_seller
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
        MessageField(reason, Res.string.market_cancel_reason) { reason = it }
    }
}

/** The buyer paid from somewhere else: the seller only knows if they are told. */
@Composable
fun MarkAsPaidDialog(
    order: MarketOrder,
    waiting: PaymentElsewhere?,
    desk: OrderDesk,
    onDismiss: () -> Unit,
) {
    val payment = remember(order, waiting) { waiting ?: order.askedPayment() }
    var proof by rememberSaveable { mutableStateOf("") }
    OrderFormDialog(
        title = Res.string.market_action_mark_as_paid,
        confirm = Res.string.market_tell_seller,
        canConfirm = payment != null,
        onConfirm = { if (payment != null) desk.markAsPaid(payment, proof) },
        onDismiss = onDismiss,
    ) {
        if (payment == null) {
            Text(stringRes(Res.string.market_mark_as_paid_impossible), style = MaterialTheme.typography.bodyMedium)
        } else {
            Text(stringRes(Res.string.market_mark_as_paid_body, satsText(payment.amountInSats)), style = MaterialTheme.typography.bodyMedium)
            MarketTextField(
                label = Res.string.market_payment_proof,
                value = proof,
                onValueChange = { proof = it.trim() },
                placeholder = stringRes(Res.string.market_optional),
                helper = stringRes(Res.string.market_payment_proof_help),
            )
        }
    }
}
