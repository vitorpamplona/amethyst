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
package com.vitorpamplona.amethyst.commons.ui.note.creators.invoice

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.vitorpamplona.amethyst.commons.model.payments.PaymentSource
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.clink_confirm_amount_sats
import com.vitorpamplona.amethyst.commons.resources.clink_confirm_pay_amount_via_source
import com.vitorpamplona.amethyst.commons.resources.clink_confirm_pay_via_source
import com.vitorpamplona.amethyst.commons.resources.clink_confirm_payment_title
import com.vitorpamplona.amethyst.commons.resources.no_wallet_found
import com.vitorpamplona.amethyst.commons.resources.pay
import com.vitorpamplona.amethyst.commons.resources.send_payment_source_cashu_wallet
import com.vitorpamplona.amethyst.commons.service.InvoicePayments
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.wallet.payInvoice
import com.vitorpamplona.amethyst.commons.ui.wallet.rememberWalletAppLauncher
import com.vitorpamplona.amethyst.commons.util.formatGrouped
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/**
 * Pays a single BOLT-11 from an in-post card (offer card, invoice card) through the
 * user's payment order, naming its first payer in the confirmation.
 *
 * Unlike the zap button, a deliberate small-amount tap that fires immediately, a card
 * "Pay" can be a larger or variable amount the post's author chose, so an **in-app**
 * payment is gated behind a confirmation dialog: a tap on a note is never enough to
 * spend. With no in-app payer on, the invoice goes straight to a wallet app, which
 * confirms on its own.
 *
 * What did not settle cleanly is told through the account's notices, after this card may
 * have left the screen. [onError] gets only a wallet app that could not be opened.
 *
 * Drive it from a nullable `bolt11` state: set it to trigger, [onClear] resets it.
 */
@Composable
fun InvoicePaymentDispatcher(
    bolt11: String?,
    accountViewModel: AccountViewModel,
    onClear: () -> Unit,
    onError: (String) -> Unit,
    onSuccess: () -> Unit = {},
) {
    val noWalletFoundStr = stringRes(Res.string.no_wallet_found)
    // The payment settles after composition has moved on; it reaches the caller's latest
    // callbacks, not the ones captured when the payment was confirmed.
    val currentOnSuccess by rememberUpdatedState(onSuccess)
    val currentOnError by rememberUpdatedState(onError)
    // Before the return: a payment every in-app payer refused reaches a wallet app after
    // [bolt11] was cleared.
    val walletLauncher = rememberWalletAppLauncher()
    if (bolt11 == null) return

    val pay: () -> Unit = {
        accountViewModel.payInvoiceAndReport(
            bolt11 = bolt11,
            onWalletApp = { walletLauncher.payInvoice(bolt11, noWalletFoundStr, { currentOnSuccess() }, { currentOnError(it) }) },
            onPaid = { currentOnSuccess() },
        )
    }

    val first =
        remember(bolt11) {
            accountViewModel.account.invoicePayments
                .payers()
                .firstOrNull()
        }

    if (first == null) {
        // No in-app payer is on: the payment goes to a wallet app if the user allows one, and
        // the wallet app confirms.
        LaunchedEffect(bolt11) {
            pay()
            onClear()
        }
        return
    }

    val amountSats = remember(bolt11) { InvoicePayments.amountSats(bolt11).takeIf { it > 0 } }

    ConfirmPaymentDialog(
        amountSats = amountSats,
        sourceName = first.label(),
        onConfirm = {
            // The payer named here goes first; when it refuses before any money moved the
            // next one in the order pays, then a wallet app if the user allows it.
            pay()
            onClear()
        },
        onDismiss = onClear,
    )
}

/** What the user calls [this]: the cashu wallet's label is localized, NWC and CLINK names are their own. */
@Composable
private fun PaymentSource.label(): String = if (this is PaymentSource.Cashu) stringRes(Res.string.send_payment_source_cashu_wallet) else name

/** Asks once before money moves, naming the amount and the wallet that pays. */
@Composable
internal fun ConfirmPaymentDialog(
    amountSats: Long?,
    sourceName: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val message =
        if (amountSats != null) {
            val amountText = pluralStringRes(Res.plurals.clink_confirm_amount_sats, amountSats.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), formatGrouped(amountSats))
            stringRes(Res.string.clink_confirm_pay_amount_via_source, amountText, sourceName)
        } else {
            stringRes(Res.string.clink_confirm_pay_via_source, sourceName)
        }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringRes(Res.string.clink_confirm_payment_title)) },
        text = { Text(message) },
        confirmButton = {
            Button(onClick = onConfirm) { Text(stringRes(Res.string.pay)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringRes(Res.string.cancel)) }
        },
    )
}
