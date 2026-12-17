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

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.onchain_send_sats_amount
import com.vitorpamplona.amethyst.commons.resources.onchain_send_sats_suffix
import com.vitorpamplona.amethyst.commons.resources.wallet_copied
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_copy_dialog_confirm
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_copy_payment_link
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_receive_amount_label
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_receive_network_note
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_receive_title
import com.vitorpamplona.amethyst.commons.ui.components.rememberModalSheetState
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.qrcode.QrCodeDrawer
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.bitcoinColor
import com.vitorpamplona.amethyst.commons.util.formatGrouped
import com.vitorpamplona.quartz.nipBCOnchainZaps.address.BitcoinUri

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
    val orange = MaterialTheme.colorScheme.bitcoinColor
    val addressCopy = rememberCopyFeedback()
    val linkCopy = rememberCopyFeedback()

    var amountInput by rememberSaveable { mutableStateOf("") }
    val amountSats = amountInput.toLongOrNull()?.takeIf { it > 0 && it <= BitcoinUri.MAX_SATS }
    val paymentUri = remember(address, amountSats) { BitcoinUri.build(address, amountSats) }
    // BIP-21 and BIP-173 recommend uppercase in QR codes: `BITCOIN:BC1P…` fits the compact
    // alphanumeric mode, a smaller code with larger modules that scans more easily. Only without
    // parameters: query keys such as `amount` are case-sensitive in many wallets.
    val qrContents = remember(paymentUri, amountSats) { if (amountSats == null) paymentUri.uppercase() else paymentUri }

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
                // The code on a white tile with a quiet zone, framed in the rail's colour, so it
                // reads as the thing to scan in both themes.
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = Color.White,
                    border = BorderStroke(1.dp, orange.copy(alpha = 0.35f)),
                    modifier = Modifier.widthIn(max = 280.dp).fillMaxWidth(),
                ) {
                    QrCodeDrawer(
                        contents = qrContents,
                        modifier = Modifier.padding(16.dp).fillMaxWidth(),
                    )
                }

                if (amountSats != null) {
                    Spacer(Modifier.height(12.dp))
                    Surface(
                        shape = CircleShape,
                        color = orange.copy(alpha = 0.14f),
                    ) {
                        Text(
                            text = stringRes(Res.string.onchain_send_sats_amount, formatGrouped(amountSats)),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = orange,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                AddressCopyCard(
                    address = address,
                    copied = addressCopy.copied,
                    onCopy = { addressCopy.copy(address) },
                )

                Spacer(Modifier.height(16.dp))

                OutlinedTextField(
                    value = amountInput,
                    onValueChange = { amountInput = it.filter(Char::isDigit).take(16) },
                    label = { Text(stringRes(Res.string.wallet_onchain_receive_amount_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    suffix = { Text(stringRes(Res.string.onchain_send_sats_suffix), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    colors = onchainTextFieldColors(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(12.dp))

                Row(modifier = Modifier.fillMaxWidth()) {
                    Icon(
                        symbol = MaterialSymbols.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 1.dp).size(14.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringRes(Res.string.wallet_onchain_receive_network_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Button(
                onClick = { linkCopy.copy(paymentUri) },
                colors = ButtonDefaults.buttonColors(containerColor = orange, contentColor = Color.White),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                        .height(52.dp),
            ) {
                Icon(
                    symbol = if (linkCopy.copied) MaterialSymbols.Check else MaterialSymbols.Link,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.size(8.dp))
                Text(
                    text = stringRes(if (linkCopy.copied) Res.string.wallet_copied else Res.string.wallet_onchain_copy_payment_link),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }
}

/** The address, grouped for reading back, as one tap target that copies it and says so. */
@Composable
private fun AddressCopyCard(
    address: String,
    copied: Boolean,
    onCopy: () -> Unit,
) {
    val copyLabel = stringRes(Res.string.wallet_onchain_copy_dialog_confirm)
    val copiedLabel = stringRes(Res.string.wallet_copied)
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClickLabel = copyLabel, onClick = onCopy)
                .semantics { if (copied) stateDescription = copiedLabel },
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GroupedAddress(
                address = address,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(12.dp))
            // An icon alone, so the address beside it keeps its width (and its two lines) when the
            // check replaces it: a "Copied" label is wider than "Copy" in most languages. Both
            // glyphs stay composed and trade places by alpha: swapping the glyph alone was not
            // always redrawn on Desktop.
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    symbol = MaterialSymbols.ContentCopy,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.bitcoinColor,
                    modifier = Modifier.size(22.dp).alpha(if (copied) 0f else 1f),
                )
                Icon(
                    symbol = MaterialSymbols.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.bitcoinColor,
                    modifier = Modifier.size(22.dp).alpha(if (copied) 1f else 0f),
                )
            }
        }
    }
}
