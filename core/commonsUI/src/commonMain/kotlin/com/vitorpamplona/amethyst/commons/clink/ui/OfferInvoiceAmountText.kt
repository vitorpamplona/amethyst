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
package com.vitorpamplona.amethyst.commons.clink.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.vitorpamplona.amethyst.commons.clink.OfferInvoiceAmount
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.clink_confirm_payment_title
import com.vitorpamplona.amethyst.commons.resources.clink_offer_invoice_no_amount
import com.vitorpamplona.amethyst.commons.resources.clink_offer_invoice_not_whole_sats
import com.vitorpamplona.amethyst.commons.resources.clink_offer_invoice_unreadable
import com.vitorpamplona.amethyst.commons.resources.clink_offer_invoice_wrong_amount
import com.vitorpamplona.amethyst.commons.resources.clink_offer_variable_price_confirm
import com.vitorpamplona.amethyst.commons.resources.pay
import com.vitorpamplona.amethyst.commons.ui.loadPluralStringRes
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.util.formatGrouped

/** Why an offer's invoice was not paid, in words. */
suspend fun OfferInvoiceAmount.Rejected.loadText(): String =
    when (this) {
        is OfferInvoiceAmount.WrongAmount -> {
            loadPluralStringRes(
                Res.plurals.clink_offer_invoice_wrong_amount,
                invoiceSats.toPluralCount(),
                formatGrouped(invoiceSats),
                formatGrouped(expectedSats),
            )
        }

        OfferInvoiceAmount.NoAmount -> {
            loadStringRes(Res.string.clink_offer_invoice_no_amount)
        }

        OfferInvoiceAmount.NotWholeSats -> {
            loadStringRes(Res.string.clink_offer_invoice_not_whole_sats)
        }

        OfferInvoiceAmount.Unreadable -> {
            loadStringRes(Res.string.clink_offer_invoice_unreadable)
        }
    }

/**
 * Asks the payer to approve the price a variable-price offer's service set
 * ([OfferInvoiceAmount.NeedsApproval]) before it is paid.
 */
@Composable
fun ClinkVariablePriceDialog(
    sats: Long,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringRes(Res.string.clink_confirm_payment_title)) },
        text = { Text(pluralStringRes(Res.plurals.clink_offer_variable_price_confirm, sats.toPluralCount(), formatGrouped(sats))) },
        confirmButton = { Button(onClick = onConfirm) { Text(stringRes(Res.string.pay)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringRes(Res.string.cancel)) } },
    )
}

private fun Long.toPluralCount(): Int = coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
