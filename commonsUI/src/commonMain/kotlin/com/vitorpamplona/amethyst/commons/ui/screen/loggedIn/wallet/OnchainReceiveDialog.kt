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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.wallet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.onchain_send_sats_suffix
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_copy_dialog_confirm
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_copy_payment_link
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_receive_amount_label
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_receive_network_note
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_receive_title
import com.vitorpamplona.amethyst.commons.ui.components.rememberModalSheetState
import com.vitorpamplona.amethyst.commons.ui.components.util.setText
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.qrcode.QrCodeDrawer
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.quartz.nipBCOnchainZaps.address.BitcoinUri
import kotlinx.coroutines.launch

/**
 * Bottom sheet for funding the NIP-BC wallet from another wallet or an exchange: the account's
 * Taproot address as a BIP-21 QR code the other wallet scans, the address itself to copy, and an
 * optional amount that turns the code into a payment request (`bitcoin:<address>?amount=…`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnchainReceiveDialog(
    address: String,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()

    var amountInput by rememberSaveable { mutableStateOf("") }
    val amountSats = amountInput.toLongOrNull()?.takeIf { it > 0 && it <= BitcoinUri.MAX_SATS }
    val paymentUri = remember(address, amountSats) { BitcoinUri.build(address, amountSats) }
    // BIP-21 and BIP-173 recommend uppercase in QR codes: `BITCOIN:BC1P…` fits the compact
    // alphanumeric mode, a smaller code with larger modules that scans more easily. Only without
    // parameters: query keys such as `amount` are case-sensitive in many wallets.
    val qrContents = remember(paymentUri, amountSats) { if (amountSats == null) paymentUri.uppercase() else paymentUri }
    // Groups of four read back far more easily when a user checks the address against another screen.
    val groupedAddress = remember(address) { address.chunked(4).joinToString(" ") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .imePaddingSafe()
                    .navigationBarsPadding(),
        ) {
            OnchainSheetHeader(
                title = stringRes(Res.string.wallet_onchain_receive_title),
                onClose = onDismiss,
            )

            Column(
                modifier =
                    Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                QrCodeDrawer(
                    contents = qrContents,
                    modifier = Modifier.widthIn(max = 280.dp).fillMaxWidth(),
                )

                Spacer(Modifier.height(16.dp))

                SelectionContainer {
                    Text(
                        text = groupedAddress,
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                        textAlign = TextAlign.Center,
                    )
                }

                Spacer(Modifier.height(16.dp))

                OutlinedTextField(
                    value = amountInput,
                    onValueChange = { amountInput = it.filter(Char::isDigit).take(16) },
                    label = { Text(stringRes(Res.string.wallet_onchain_receive_amount_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    suffix = { Text(stringRes(Res.string.onchain_send_sats_suffix), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(12.dp))

                Text(
                    text = stringRes(Res.string.wallet_onchain_receive_network_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Stacked, not side by side: on a phone two labels this long don't fit one row in most locales.
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { scope.launch { clipboard.setText(address) } },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        symbol = MaterialSymbols.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(stringRes(Res.string.wallet_onchain_copy_dialog_confirm), maxLines = 1)
                }
                Button(
                    onClick = { scope.launch { clipboard.setText(paymentUri) } },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        symbol = MaterialSymbols.Link,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(stringRes(Res.string.wallet_onchain_copy_payment_link), maxLines = 1)
                }
            }
        }
    }
}
