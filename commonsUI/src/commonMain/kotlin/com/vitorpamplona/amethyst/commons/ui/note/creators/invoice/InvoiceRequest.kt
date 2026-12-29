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

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.amount_in_sats
import com.vitorpamplona.amethyst.commons.resources.invoice_summary_to
import com.vitorpamplona.amethyst.commons.resources.lightning_tips
import com.vitorpamplona.amethyst.commons.resources.note_to_receiver
import com.vitorpamplona.amethyst.commons.resources.sats
import com.vitorpamplona.amethyst.commons.resources.send_sats
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerButton
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionCard
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTextTile
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/**
 * A lightning invoice to [lud16], for the screens that are not on the option cards yet (and the
 * post editor): the same tiles as [InvoiceOptionCard], in a card with no remove button.
 */
@Composable
fun InvoiceRequest(
    lud16: String,
    user: User,
    accountViewModel: AccountViewModel,
    titleText: String? = null,
    buttonText: String? = null,
    onNewInvoice: (String) -> Unit,
    onError: (String, String) -> Unit,
) {
    ComposerOptionCard(
        icon = MaterialSymbols.CurrencyBitcoin,
        title = titleText ?: stringRes(Res.string.lightning_tips),
        summary = stringRes(Res.string.invoice_summary_to, lud16),
    ) {
        InvoiceTiles(
            lud16 = lud16,
            user = user,
            accountViewModel = accountViewModel,
            buttonText = buttonText ?: stringRes(Res.string.send_sats),
            onNewInvoice = onNewInvoice,
            onError = onError,
        )
    }
}

/**
 * The amount, a note to the payer's wallet, and the button that asks [lud16]'s server for the
 * invoice. The button waits while a request is out.
 */
@Composable
fun InvoiceTiles(
    lud16: String,
    user: User,
    accountViewModel: AccountViewModel,
    buttonText: String,
    onNewInvoice: (String) -> Unit,
    onError: (String, String) -> Unit,
) {
    var amount by remember { mutableStateOf("1000") }
    var message by remember { mutableStateOf("") }
    var requesting by remember { mutableStateOf(false) }

    val amountDescription = stringRes(Res.string.amount_in_sats)
    ComposerTextTile(
        value = amount,
        onValueChange = { text -> amount = text.filter { it.isDigit() } },
        placeholder = "1000",
        prose = false,
        leadingIcon = MaterialSymbols.Bolt,
        suffix = stringRes(Res.string.sats),
        keyboardOptions = KeyboardOptions.Default.copy(keyboardType = KeyboardType.Number),
        modifier = Modifier.semantics { contentDescription = amountDescription },
    )

    ComposerTextTile(
        value = message,
        onValueChange = { message = it },
        placeholder = stringRes(Res.string.note_to_receiver),
        leadingIcon = MaterialSymbols.AutoMirrored.Message,
    )

    val sats = amount.toLongOrNull() ?: 0L
    ComposerButton(
        text = buttonText,
        icon = MaterialSymbols.Bolt,
        enabled = sats > 0 && !requesting,
        onClick = {
            requesting = true
            accountViewModel.sendSats(
                lnAddress = lud16,
                user = user,
                milliSats = sats * 1000,
                message = message,
                onNewInvoice = {
                    requesting = false
                    onNewInvoice(it)
                },
                onError = { title, error ->
                    requesting = false
                    onError(title, error)
                },
                onProgress = {},
            )
        },
    )
}
