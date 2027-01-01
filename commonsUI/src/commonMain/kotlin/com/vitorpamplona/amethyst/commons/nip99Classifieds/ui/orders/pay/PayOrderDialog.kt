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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.orders.pay

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.payments.PaymentSource
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.DirectPayment
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.BegunPaymentCheck
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.PayOrderStage
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.PayOrderState
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.PayOrderViewModel
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.PayWith
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.PaymentElsewhere
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.PaymentOptionCheck
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.PaymentRequestCheck
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.RequestBlocker
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.RequestWarning
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.checkout.MarketBusyRow
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.checkout.MarketNoteCard
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.checkout.MarketNoticeCard
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.checkout.satsText
import com.vitorpamplona.amethyst.commons.notices.MarketNotice
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cashu_settings_title
import com.vitorpamplona.amethyst.commons.resources.close
import com.vitorpamplona.amethyst.commons.resources.copied_to_clipboard
import com.vitorpamplona.amethyst.commons.resources.copy_to_clipboard
import com.vitorpamplona.amethyst.commons.resources.market_checkout_send_again
import com.vitorpamplona.amethyst.commons.resources.market_notice_ecash_going_back
import com.vitorpamplona.amethyst.commons.resources.market_notice_ecash_unclear
import com.vitorpamplona.amethyst.commons.resources.market_notice_not_possible_now
import com.vitorpamplona.amethyst.commons.resources.market_notice_payment_not_kept
import com.vitorpamplona.amethyst.commons.resources.market_notice_payments_lost
import com.vitorpamplona.amethyst.commons.resources.market_pay_accept
import com.vitorpamplona.amethyst.commons.resources.market_pay_amount
import com.vitorpamplona.amethyst.commons.resources.market_pay_before
import com.vitorpamplona.amethyst.commons.resources.market_pay_blocked
import com.vitorpamplona.amethyst.commons.resources.market_pay_blocked_cancelled
import com.vitorpamplona.amethyst.commons.resources.market_pay_blocked_expired
import com.vitorpamplona.amethyst.commons.resources.market_pay_blocked_malformed
import com.vitorpamplona.amethyst.commons.resources.market_pay_blocked_no_option
import com.vitorpamplona.amethyst.commons.resources.market_pay_blocked_not_buyer
import com.vitorpamplona.amethyst.commons.resources.market_pay_blocked_stranger
import com.vitorpamplona.amethyst.commons.resources.market_pay_button
import com.vitorpamplona.amethyst.commons.resources.market_pay_cancellation
import com.vitorpamplona.amethyst.commons.resources.market_pay_changed
import com.vitorpamplona.amethyst.commons.resources.market_pay_changed_unknown
import com.vitorpamplona.amethyst.commons.resources.market_pay_check_again
import com.vitorpamplona.amethyst.commons.resources.market_pay_check_again_may_pay
import com.vitorpamplona.amethyst.commons.resources.market_pay_check_again_one_wallet
import com.vitorpamplona.amethyst.commons.resources.market_pay_checked_not_paid
import com.vitorpamplona.amethyst.commons.resources.market_pay_done
import com.vitorpamplona.amethyst.commons.resources.market_pay_done_help
import com.vitorpamplona.amethyst.commons.resources.market_pay_ecash_not_sent_help
import com.vitorpamplona.amethyst.commons.resources.market_pay_elsewhere_help
import com.vitorpamplona.amethyst.commons.resources.market_pay_expires
import com.vitorpamplona.amethyst.commons.resources.market_pay_final
import com.vitorpamplona.amethyst.commons.resources.market_pay_from
import com.vitorpamplona.amethyst.commons.resources.market_pay_from_another
import com.vitorpamplona.amethyst.commons.resources.market_pay_from_another_help
import com.vitorpamplona.amethyst.commons.resources.market_pay_from_ecash
import com.vitorpamplona.amethyst.commons.resources.market_pay_from_order_help
import com.vitorpamplona.amethyst.commons.resources.market_pay_going_back
import com.vitorpamplona.amethyst.commons.resources.market_pay_how
import com.vitorpamplona.amethyst.commons.resources.market_pay_i_did_not_pay
import com.vitorpamplona.amethyst.commons.resources.market_pay_i_paid
import com.vitorpamplona.amethyst.commons.resources.market_pay_medium_bitcoin
import com.vitorpamplona.amethyst.commons.resources.market_pay_medium_ecash
import com.vitorpamplona.amethyst.commons.resources.market_pay_medium_fiat
import com.vitorpamplona.amethyst.commons.resources.market_pay_medium_lightning
import com.vitorpamplona.amethyst.commons.resources.market_pay_new_request
import com.vitorpamplona.amethyst.commons.resources.market_pay_new_request_no_amount
import com.vitorpamplona.amethyst.commons.resources.market_pay_new_request_open
import com.vitorpamplona.amethyst.commons.resources.market_pay_no_order
import com.vitorpamplona.amethyst.commons.resources.market_pay_not_placed
import com.vitorpamplona.amethyst.commons.resources.market_pay_not_placed_help
import com.vitorpamplona.amethyst.commons.resources.market_pay_nothing
import com.vitorpamplona.amethyst.commons.resources.market_pay_open_wallet
import com.vitorpamplona.amethyst.commons.resources.market_pay_option_amount
import com.vitorpamplona.amethyst.commons.resources.market_pay_option_broken
import com.vitorpamplona.amethyst.commons.resources.market_pay_option_expired
import com.vitorpamplona.amethyst.commons.resources.market_pay_option_not_checkable
import com.vitorpamplona.amethyst.commons.resources.market_pay_proof
import com.vitorpamplona.amethyst.commons.resources.market_pay_proof_bitcoin
import com.vitorpamplona.amethyst.commons.resources.market_pay_proof_lightning
import com.vitorpamplona.amethyst.commons.resources.market_pay_qr
import com.vitorpamplona.amethyst.commons.resources.market_pay_receipt_failed
import com.vitorpamplona.amethyst.commons.resources.market_pay_receipt_failed_help
import com.vitorpamplona.amethyst.commons.resources.market_pay_receipt_send
import com.vitorpamplona.amethyst.commons.resources.market_pay_receipt_send_again
import com.vitorpamplona.amethyst.commons.resources.market_pay_requests_differ
import com.vitorpamplona.amethyst.commons.resources.market_pay_show
import com.vitorpamplona.amethyst.commons.resources.market_pay_take_back
import com.vitorpamplona.amethyst.commons.resources.market_pay_title
import com.vitorpamplona.amethyst.commons.resources.market_pay_to
import com.vitorpamplona.amethyst.commons.resources.market_pay_unclear
import com.vitorpamplona.amethyst.commons.resources.market_pay_unclear_elsewhere
import com.vitorpamplona.amethyst.commons.resources.market_pay_unclear_help
import com.vitorpamplona.amethyst.commons.resources.market_pay_unclear_in_wallet
import com.vitorpamplona.amethyst.commons.resources.market_pay_unclear_wallet_gone
import com.vitorpamplona.amethyst.commons.resources.market_pay_without_record
import com.vitorpamplona.amethyst.commons.resources.market_pay_working
import com.vitorpamplona.amethyst.commons.resources.market_paying
import com.vitorpamplona.amethyst.commons.resources.market_paying_help
import com.vitorpamplona.amethyst.commons.resources.market_wallet_checked_pay
import com.vitorpamplona.amethyst.commons.resources.no_wallet_found
import com.vitorpamplona.amethyst.commons.resources.send_payment_source_cashu_wallet
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormCheckboxRow
import com.vitorpamplona.amethyst.commons.ui.components.FormDivider
import com.vitorpamplona.amethyst.commons.ui.components.FormRadioRow
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionDialog
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.components.util.setText
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.UserPicture
import com.vitorpamplona.amethyst.commons.ui.note.UsernameDisplay
import com.vitorpamplona.amethyst.commons.ui.note.dateAndTimeOfDay
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.qrcode.QrCodeDrawer
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.wallet.WalletAppResult
import com.vitorpamplona.amethyst.commons.ui.wallet.rememberWalletAppLauncher
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentProblem
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentMedium
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentOptionTag
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource

/** An invoice runs out while the dialog is open. */
private const val LOOK_AGAIN_MS = 5_000L

/**
 * Pays the order [key]: the payment request [requestId], or the newest one that can be paid when it
 * is null. It also shows how an earlier payment of the order stands, so opening it is always safe.
 */
@Composable
fun PayOrderDialog(
    key: OrderKey,
    requestId: String?,
    accountViewModel: AccountViewModel,
    nav: INav,
    onDismiss: () -> Unit,
) = PayOrderDialog(key, requestId, accountViewModel, nav, onDismiss, direct = null)

/** [direct] pays the order's own total without a request: only the checkout knows that it is final. */
@Composable
internal fun PayOrderDialog(
    key: OrderKey,
    requestId: String?,
    accountViewModel: AccountViewModel,
    nav: INav,
    onDismiss: () -> Unit,
    direct: DirectPayment?,
) {
    val payment: PayOrderViewModel =
        rememberViewModel(
            key = "PayOrder" + key.toValue() + requestId.orEmpty() + (direct != null),
            factory = PayOrderViewModel.Factory(accountViewModel.account, key, requestId, direct, accountViewModel.orderPayments),
        )
    val state by payment.state.collectAsStateWithLifecycle()
    LaunchedEffect(payment) {
        payment.opened()
        while (true) {
            delay(LOOK_AGAIN_MS)
            payment.refresh()
        }
    }
    M3ActionDialog(title = stringRes(Res.string.market_pay_title), onDismiss = onDismiss) {
        PayOrderContent(state, payment, accountViewModel, nav, onDismiss, Modifier.padding(horizontal = 20.dp))
    }
}

@Composable
internal fun PayOrderContent(
    state: PayOrderState,
    payment: PayOrderViewModel,
    accountViewModel: AccountViewModel,
    nav: INav,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Kept while a wrong proof is being checked, so it can be corrected.
    var proof by rememberSaveable(state.key.toValue()) { mutableStateOf("") }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        val takesNewRequest = state.stage.let { it is PayOrderStage.Choose || it is PayOrderStage.ChooseDirect || it is PayOrderStage.Blocked || it is PayOrderStage.Paid }
        if (takesNewRequest) state.newer?.let { NewRequest(it.amountInSats, payment::openNewer) }
        when (val stage = state.stage) {
            PayOrderStage.Paying -> {
                MarketBusyRow(stringRes(Res.string.market_paying))
                Help(stringRes(Res.string.market_paying_help))
                Notice(state)
                CloseButton(onDismiss)
            }

            PayOrderStage.Working -> {
                MarketBusyRow(stringRes(Res.string.market_pay_working))
                Notice(state)
                CloseButton(onDismiss)
            }

            PayOrderStage.NotPlaced -> {
                Headline(MaterialSymbols.Warning, stringRes(Res.string.market_pay_not_placed), isWarning = true)
                Help(stringRes(Res.string.market_pay_not_placed_help))
                // The words above say the same as this notice.
                if (state.notice != MarketNotice.NotConfirmedByRelay) Notice(state)
                MainButton(stringRes(Res.string.market_checkout_send_again), onClick = payment::sendOrderAgain)
                CloseButton(onDismiss)
            }

            is PayOrderStage.Choose -> {
                Recipient(state, accountViewModel, nav)
                Request(stage, state, payment)
                PayControls(state, payment, onDismiss)
            }

            is PayOrderStage.ChooseDirect -> {
                Recipient(state, accountViewModel, nav)
                (stage.direct as? DirectPayment.ToLightningAddress)?.let { Help(it.address) }
                PayControls(state, payment, onDismiss)
            }

            is PayOrderStage.Elsewhere -> {
                Recipient(state, accountViewModel, nav)
                Elsewhere(stage.payment, stage.check, state, payment, proof, onProofChange = { proof = it }, onDismiss)
            }

            is PayOrderStage.Unclear -> {
                Headline(MaterialSymbols.Warning, stringRes(Res.string.market_pay_unclear), isWarning = true)
                if (stage.isEcashLost) {
                    // No wallet history to ask: the balance tells, and the seed brings it back.
                    Text(satsText(stage.record.amountInSats), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Help(stringRes(Res.string.market_notice_ecash_unclear))
                    MainButton(stringRes(Res.string.cashu_settings_title)) {
                        onDismiss()
                        nav.nav(Route.CashuWalletSettings)
                    }
                } else {
                    val amount = satsText(stage.record.amountInSats)
                    val payer = stage.payer
                    Help(
                        when {
                            payer != null -> stringRes(Res.string.market_pay_unclear_in_wallet, payerText(payer), amount)
                            stage.record.payer != null -> stringRes(Res.string.market_pay_unclear_wallet_gone, amount)
                            else -> stringRes(Res.string.market_pay_unclear_help, amount)
                        },
                    )
                    if (stage.record.openedElsewhere) Help(stringRes(Res.string.market_pay_unclear_elsewhere))
                    Notice(state)
                    // The Cashu wallet can't be asked about an invoice: the buyer looks.
                    if (payer != null && payer !is PaymentSource.Cashu) {
                        MainButton(stringRes(Res.string.market_pay_check_again), onClick = payment::checkAgain)
                        Help(stringRes(Res.string.market_pay_check_again_one_wallet))
                        if (stage.mayPayNow) Help(stringRes(Res.string.market_pay_check_again_may_pay))
                    }
                }
                OtherButton(stringRes(Res.string.market_pay_checked_not_paid), payment::iDidNotPay)
                CloseButton(onDismiss)
            }

            is PayOrderStage.ReceiptNotSent if (stage.record.returning) -> {
                Headline(MaterialSymbols.Warning, stringRes(Res.string.market_pay_going_back), isWarning = true)
                Text(satsText(stage.record.amountInSats), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Help(stringRes(Res.string.market_notice_ecash_going_back))
                if (state.notice != MarketNotice.EcashGoingBack) Notice(state)
                MainButton(stringRes(Res.string.market_pay_take_back), onClick = payment::takeBack)
                CloseButton(onDismiss)
            }

            is PayOrderStage.ReceiptNotSent -> {
                Headline(MaterialSymbols.Warning, stringRes(Res.string.market_pay_receipt_failed), isWarning = true)
                val help = if (stage.record.canGoBack) Res.string.market_pay_ecash_not_sent_help else Res.string.market_pay_receipt_failed_help
                Help(stringRes(help, satsText(stage.record.amountInSats)))
                // The headline says already that the receipt didn't go out.
                if (state.notice != MarketNotice.ReceiptNotSent) Notice(state)
                MainButton(stringRes(Res.string.market_pay_receipt_send), onClick = payment::sendReceipt)
                if (stage.record.canGoBack) OtherButton(stringRes(Res.string.market_pay_take_back), payment::takeBack)
                CloseButton(onDismiss)
            }

            is PayOrderStage.Paid -> {
                Headline(MaterialSymbols.CheckCircle, stringRes(Res.string.market_pay_done))
                stage.amountInSats?.let { Text(satsText(it), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
                if (state.order?.isConfirmed != true) Help(stringRes(Res.string.market_pay_done_help))
                Notice(state)
                MainButton(stringRes(Res.string.close), onClick = onDismiss)
                if (stage.canSendAgain) OtherButton(stringRes(Res.string.market_pay_receipt_send_again), payment::sendReceipt)
            }

            is PayOrderStage.Blocked -> {
                Headline(MaterialSymbols.Warning, stringRes(Res.string.market_pay_blocked), isWarning = true)
                Help(stringRes(blockerText(stage.check.blockers)))
                Notice(state)
                CloseButton(onDismiss)
            }

            PayOrderStage.NothingToPay -> {
                Help(stringRes(Res.string.market_pay_nothing))
                CloseButton(onDismiss)
            }

            PayOrderStage.NoOrder -> {
                Help(stringRes(Res.string.market_pay_no_order))
                CloseButton(onDismiss)
            }
        }
    }
}

/** The one on screen stays until the buyer opens this one. */
@Composable
private fun NewRequest(
    amountInSats: Long?,
    onOpen: () -> Unit,
) {
    MarketNoteCard(if (amountInSats != null) stringRes(Res.string.market_pay_new_request, satsText(amountInSats)) else stringRes(Res.string.market_pay_new_request_no_amount))
    OtherButton(stringRes(Res.string.market_pay_new_request_open), onOpen)
}

@Composable
private fun Recipient(
    state: PayOrderState,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val seller = remember(state.key) { LocalCache.getOrCreateUser(state.key.merchant) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        UserPicture(seller, 40.dp, accountViewModel = accountViewModel, nav = nav)
        Column(Modifier.weight(1f)) {
            Help(stringRes(Res.string.market_pay_to))
            UsernameDisplay(seller, accountViewModel = accountViewModel)
        }
    }
    val amount = state.amountInSats ?: (state.stage as? PayOrderStage.Elsewhere)?.payment?.amountInSats ?: return
    Column {
        Help(stringRes(Res.string.market_pay_amount))
        Text(satsText(amount), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    }
}

/** What the seller asks for: their words, what differs from the order, and the ways to pay. */
@Composable
private fun Request(
    stage: PayOrderStage.Choose,
    state: PayOrderState,
    payment: PayOrderViewModel,
) {
    val check = stage.check
    val words = check.request.content.trim()
    if (words.isNotEmpty()) {
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            Text(words, Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 6, overflow = TextOverflow.Ellipsis)
        }
    }
    state.changes.forEach { MarketNoteCard(warningText(it, state, check), isWarning = true) }

    val options = check.options
    if (options.size > 1) {
        FormSection(stringRes(Res.string.market_pay_how)) {
            FormCard {
                Column(Modifier.selectableGroup()) {
                    options.forEachIndexed { index, it ->
                        if (index > 0) FormDivider()
                        FormRadioRow(
                            title = mediumText(it.option),
                            subtitle = optionProblemText(it) ?: it.expiresAt?.let { end -> stringRes(Res.string.market_pay_expires, dateAndTimeOfDay(end)) },
                            selected = state.option == it.option,
                            enabled = it.isPayable,
                            onClick = { payment.selectOption(it.option) },
                        )
                    }
                }
            }
        }
    } else {
        options.firstOrNull()?.let { only ->
            Help(listOfNotNull(mediumText(only.option), only.expiresAt?.let { stringRes(Res.string.market_pay_expires, dateAndTimeOfDay(it)) }).joinToString(" · "))
        }
    }
}

/** Which wallet pays, and the button that moves the money. The amount is on the button: pressing it is the confirmation. */
@Composable
private fun PayControls(
    state: PayOrderState,
    payment: PayOrderViewModel,
    onDismiss: () -> Unit,
) {
    if (state.isLightning) {
        WalletChoice(state, payment)
    } else if (!state.goesElsewhere) {
        Help(stringRes(Res.string.market_pay_from_ecash))
    }
    if (state.changes.isNotEmpty()) {
        FormCard { FormCheckboxRow(stringRes(Res.string.market_pay_accept), state.acceptsChanges, payment::acceptChanges) }
    }
    if (state.asksWalletCheck) {
        MarketNoteCard(stringRes(Res.string.market_notice_payments_lost), isWarning = true)
        FormCard { FormCheckboxRow(stringRes(Res.string.market_wallet_checked_pay), state.walletChecked, payment::checkedWallet) }
    }
    if (state.isForgotten) {
        MarketNoteCard(stringRes(Res.string.market_notice_payment_not_kept), isWarning = true)
        FormCard { FormCheckboxRow(stringRes(Res.string.market_pay_without_record), state.acceptsForgetting, payment::acceptForgetting) }
    }
    Notice(state)
    val amount = state.amountInSats ?: return
    MainButton(
        if (state.goesElsewhere) stringRes(Res.string.market_pay_show) else stringRes(Res.string.market_pay_button, satsText(amount)),
        isEnabled = state.canPay,
        onClick = { payment.pay(state.offer) },
    )
    Help(stringRes(Res.string.market_pay_final))
    CloseButton(onDismiss)
}

@Composable
private fun WalletChoice(
    state: PayOrderState,
    payment: PayOrderViewModel,
) {
    val first = state.payers.firstOrNull()
    FormSection(stringRes(Res.string.market_pay_from)) {
        FormCard {
            Column(Modifier.selectableGroup()) {
                if (first != null) {
                    FormRadioRow(
                        title = payerText(first),
                        subtitle = if (state.payers.size > 1) stringRes(Res.string.market_pay_from_order_help) else null,
                        selected = state.payWith == PayWith.PaymentOrder,
                        onClick = { payment.selectWallet(PayWith.PaymentOrder) },
                    )
                    FormDivider()
                }
                state.payers.drop(1).forEach { payer ->
                    FormRadioRow(
                        title = payerText(payer),
                        selected = state.payWith == PayWith.Wallet(payer.id),
                        onClick = { payment.selectWallet(PayWith.Wallet(payer.id)) },
                    )
                    FormDivider()
                }
                FormRadioRow(
                    title = stringRes(Res.string.market_pay_from_another),
                    subtitle = stringRes(Res.string.market_pay_from_another_help),
                    selected = state.payWith == PayWith.AnotherWallet,
                    onClick = { payment.selectWallet(PayWith.AnotherWallet) },
                )
            }
        }
    }
}

@Composable
private fun payerText(payer: PaymentSource): String = if (payer is PaymentSource.Cashu) stringRes(Res.string.send_payment_source_cashu_wallet) else payer.name

/** The payment for another wallet: a code, the text, a way to open it, and what the buyer says happened. */
@Composable
private fun ColumnScope.Elsewhere(
    elsewhere: PaymentElsewhere,
    check: BegunPaymentCheck,
    state: PayOrderState,
    payment: PayOrderViewModel,
    proof: String,
    onProofChange: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val launcher = rememberWalletAppLauncher()
    val noWalletFound = stringRes(Res.string.no_wallet_found)
    var copied by remember(elsewhere) { mutableStateOf(false) }
    var problem by remember(elsewhere) { mutableStateOf<String?>(null) }
    val medium = PaymentMedium.of(elsewhere.medium)
    val canOpen = medium == PaymentMedium.LIGHTNING || medium == PaymentMedium.BITCOIN

    if (check.isWanted) {
        if (RequestWarning.CANCELLATION_ASKED in check.warnings) MarketNoteCard(stringRes(Res.string.market_pay_cancellation), isWarning = true)
        if (RequestWarning.REQUESTS_DIFFER in check.warnings) MarketNoteCard(stringRes(Res.string.market_pay_requests_differ), isWarning = true)
        Help(stringRes(Res.string.market_pay_elsewhere_help, satsText(elsewhere.amountInSats)))
        val qr = stringRes(Res.string.market_pay_qr)
        QrCodeDrawer(
            contents = elsewhere.uri,
            modifier =
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .widthIn(max = 280.dp)
                    .fillMaxWidth()
                    .semantics { contentDescription = qr },
        )
        Text(
            elsewhere.reference,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    scope.launch {
                        clipboard.setText(elsewhere.reference)
                        copied = true
                    }
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) { Text(stringRes(if (copied) Res.string.copied_to_clipboard else Res.string.copy_to_clipboard), textAlign = TextAlign.Center) }
            if (canOpen) {
                OutlinedButton(
                    onClick = {
                        launcher.pay(elsewhere.uri, noWalletFound) { result ->
                            when (result) {
                                // Only a browser's wallet extension answers with the proof.
                                is WalletAppResult.Paid -> payment.iPaid(result.preimage)

                                is WalletAppResult.Failed -> problem = result.message

                                is WalletAppResult.NotConfirmed -> problem = result.message

                                WalletAppResult.HandedOver, WalletAppResult.Elsewhere -> problem = null
                            }
                        }
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text(stringRes(Res.string.market_pay_open_wallet), textAlign = TextAlign.Center) }
            }
        }
        problem?.let { MarketNoteCard(it, isWarning = true) }
    } else {
        // It may be paid already, so the questions below stay. Nothing here helps to pay it now.
        Headline(MaterialSymbols.Warning, stringRes(Res.string.market_pay_blocked), isWarning = true)
        Help(stringRes(blockerText(check.blockers)))
    }
    LabeledField(
        Res.string.market_pay_proof,
        helper =
            when (medium) {
                PaymentMedium.LIGHTNING -> stringRes(Res.string.market_pay_proof_lightning)
                PaymentMedium.BITCOIN -> stringRes(Res.string.market_pay_proof_bitcoin)
                else -> null
            },
    ) {
        // Outlined: a filled field has the colour of the dialog it is on.
        OutlinedTextField(
            value = proof,
            onValueChange = onProofChange,
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth(),
        )
    }
    // Beside the button, not at the top: the page is usually scrolled down to here.
    Notice(state)
    MainButton(stringRes(Res.string.market_pay_i_paid)) { payment.iPaid(proof) }
    OtherButton(stringRes(Res.string.market_pay_i_did_not_pay), payment::iDidNotPay)
    CloseButton(onDismiss)
}

@Composable
private fun Headline(
    icon: MaterialSymbol,
    text: String,
    isWarning: Boolean = false,
) {
    Row(
        Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(32.dp), tint = if (isWarning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Help(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Notice(state: PayOrderState) {
    state.notice?.let { MarketNoticeCard(it) }
}

@Composable
private fun MainButton(
    text: String,
    isEnabled: Boolean = true,
    onClick: () -> Unit,
) = Button(onClick = onClick, enabled = isEnabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(text, textAlign = TextAlign.Center) }

@Composable
private fun OtherButton(
    text: String,
    onClick: () -> Unit,
) = OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(text, textAlign = TextAlign.Center) }

@Composable
private fun CloseButton(onDismiss: () -> Unit) = TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringRes(Res.string.close)) }

@Composable
private fun mediumText(option: PaymentOptionTag): String =
    when (option.medium) {
        PaymentMedium.LIGHTNING -> stringRes(Res.string.market_pay_medium_lightning)
        PaymentMedium.BITCOIN -> stringRes(Res.string.market_pay_medium_bitcoin)
        PaymentMedium.ECASH -> stringRes(Res.string.market_pay_medium_ecash)
        PaymentMedium.FIAT -> stringRes(Res.string.market_pay_medium_fiat)
        else -> option.mediumCode
    }

@Composable
private fun optionProblemText(check: PaymentOptionCheck): String? {
    val text =
        when {
            check.isPayable -> return null
            PaymentProblem.EXPIRED in check.problems -> Res.string.market_pay_option_expired
            PaymentProblem.AMOUNT_DIFFERS in check.problems -> Res.string.market_pay_option_amount
            check.problems == setOf(PaymentProblem.NOT_CHECKABLE) -> Res.string.market_pay_option_not_checkable
            else -> Res.string.market_pay_option_broken
        }
    return stringRes(text)
}

@Composable
private fun warningText(
    warning: RequestWarning,
    state: PayOrderState,
    check: PaymentRequestCheck,
): String =
    when (warning) {
        RequestWarning.TOTAL_CHANGED -> {
            val asked = satsText(check.amountInSats ?: 0)
            val ordered = state.order?.proposedSats
            if (ordered != null) stringRes(Res.string.market_pay_changed, satsText(ordered), asked) else stringRes(Res.string.market_pay_changed_unknown, asked)
        }

        RequestWarning.REQUESTS_DIFFER -> {
            stringRes(Res.string.market_pay_requests_differ)
        }

        RequestWarning.PAID_BEFORE -> {
            stringRes(Res.string.market_pay_before)
        }

        RequestWarning.CANCELLATION_ASKED -> {
            stringRes(Res.string.market_pay_cancellation)
        }

        RequestWarning.SAVED_PAYMENTS_LOST -> {
            stringRes(Res.string.market_notice_payments_lost)
        }
    }

/** The reason that explains the most, when there are several. */
private fun blockerText(blockers: Set<RequestBlocker>): StringResource =
    when {
        RequestBlocker.NOT_FROM_THE_MERCHANT in blockers -> Res.string.market_pay_blocked_stranger
        RequestBlocker.NOT_THE_BUYER in blockers -> Res.string.market_pay_blocked_not_buyer
        RequestBlocker.CANCELLED in blockers -> Res.string.market_pay_blocked_cancelled
        RequestBlocker.ALREADY_PAID in blockers -> Res.string.market_notice_not_possible_now
        RequestBlocker.UNKNOWN_ORDER in blockers -> Res.string.market_pay_no_order
        RequestBlocker.EXPIRED in blockers -> Res.string.market_pay_blocked_expired
        RequestBlocker.MALFORMED in blockers -> Res.string.market_pay_blocked_malformed
        else -> Res.string.market_pay_blocked_no_option
    }
