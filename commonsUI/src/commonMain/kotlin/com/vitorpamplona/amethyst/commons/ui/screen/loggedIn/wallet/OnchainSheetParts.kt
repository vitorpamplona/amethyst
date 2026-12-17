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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.onchain.WithdrawDestination
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.clear
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_address_type_legacy
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_address_type_script
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_address_type_segwit
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_address_type_silent_payment
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_address_type_taproot
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_withdraw_request_from
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.util.setText
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.bitcoinColor
import com.vitorpamplona.quartz.nipBCOnchainZaps.address.BitcoinAddressType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource

/** How long a copy button shows its check mark before it reads "Copy" again. */
internal const val COPIED_FEEDBACK_MS = 1_800L

/** Text field colors for the Bitcoin sheets: the rail's orange where the app's primary would show. */
@Composable
internal fun onchainTextFieldColors(): TextFieldColors {
    val orange = MaterialTheme.colorScheme.bitcoinColor
    return OutlinedTextFieldDefaults.colors(
        focusedBorderColor = orange,
        focusedLabelColor = orange,
        cursorColor = orange,
    )
}

/**
 * A copy action that confirms itself: [copied] turns true for a moment after [copy] runs. The
 * clipboard gives no feedback of its own on Desktop or iOS, and a toast would sit behind a sheet.
 *
 * [copied] is snapshot state read where the label is drawn, so the change reaches a sheet's own
 * composition directly instead of through its caller's recomposition, which a desktop sheet
 * did not pick up.
 */
@Stable
internal class CopyFeedback(
    private val scope: CoroutineScope,
) {
    var copied by mutableStateOf(false)
        private set

    /** Set on every composition: the desktop hands out a new one after a copy. */
    internal var clipboard: Clipboard? = null

    private var reset: Job? = null

    fun copy(text: String) {
        reset?.cancel()
        copied = true
        reset =
            scope.launch {
                clipboard?.setText(text)
                delay(COPIED_FEEDBACK_MS)
                copied = false
            }
    }
}

@Composable
internal fun rememberCopyFeedback(): CopyFeedback {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    // Not keyed on the clipboard: a new instance would drop the "copied" moment it just started.
    return remember(scope) { CopyFeedback(scope) }.also { it.clipboard = clipboard }
}

/**
 * [address] in groups of four, every other group dimmed, so it can be read back against another
 * screen one group at a time.
 */
@Composable
internal fun GroupedAddress(
    address: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    textAlign: TextAlign = TextAlign.Start,
) {
    val strong = MaterialTheme.colorScheme.onSurface
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    val text =
        remember(address, strong, dim) {
            buildAnnotatedString {
                address.chunked(4).forEachIndexed { i, group ->
                    if (i > 0) append(' ')
                    withStyle(SpanStyle(color = if (i % 2 == 0) strong else dim)) { append(group) }
                }
            }
        }
    Text(
        text = text,
        style = style,
        fontFamily = FontFamily.Monospace,
        textAlign = textAlign,
        modifier = modifier,
    )
}

/** A round tinted badge holding [symbol]. */
@Composable
internal fun OnchainBadge(
    symbol: MaterialSymbol,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.bitcoinColor,
) {
    Box(
        modifier =
            modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(tint.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(symbol = symbol, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
    }
}

private fun BitcoinAddressType.labelRes(): StringResource =
    when (this) {
        BitcoinAddressType.P2PKH -> Res.string.wallet_onchain_address_type_legacy
        BitcoinAddressType.P2SH -> Res.string.wallet_onchain_address_type_script
        BitcoinAddressType.P2WPKH, BitcoinAddressType.P2WSH -> Res.string.wallet_onchain_address_type_segwit
        BitcoinAddressType.P2TR -> Res.string.wallet_onchain_address_type_taproot
    }

/**
 * The destination a withdrawal will pay, once the field holds one: its type, the request's label
 * when it came from a payment request, and the whole address grouped for checking, which a
 * single-line field scrolled to a URI's tail never showed. [onClear] goes back to the field.
 *
 * @param note A line under the address: why it can't be paid ([isError]), or what a silent
 *        payment does.
 */
@Composable
internal fun WithdrawDestinationCard(
    destination: WithdrawDestination,
    requestLabel: String?,
    note: String?,
    isError: Boolean,
    onClear: () -> Unit,
) {
    val orange = MaterialTheme.colorScheme.bitcoinColor
    val isSilent = destination is WithdrawDestination.SilentPayment
    val typeLabel =
        when (destination) {
            is WithdrawDestination.Address -> stringRes(destination.address.type.labelRes())
            is WithdrawDestination.SilentPayment -> stringRes(Res.string.wallet_onchain_address_type_silent_payment)
        }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = orange.copy(alpha = 0.08f),
        border = BorderStroke(1.dp, if (isError) MaterialTheme.colorScheme.error else orange.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(start = 14.dp, top = 10.dp, end = 4.dp, bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OnchainBadge(if (isSilent) MaterialSymbols.Shield else MaterialSymbols.CurrencyBitcoin)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    if (requestLabel != null) {
                        Text(
                            text = stringRes(Res.string.wallet_onchain_withdraw_request_from, requestLabel),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                        Text(
                            text = typeLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            text = typeLabel,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                IconButton(onClick = onClear) {
                    Icon(
                        symbol = MaterialSymbols.Close,
                        contentDescription = stringRes(Res.string.clear),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            GroupedAddress(
                address = destination.display,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 10.dp, end = 10.dp),
            )

            if (note != null) {
                Row(
                    modifier = Modifier.padding(top = 10.dp, end = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        symbol = if (isError) MaterialSymbols.Info else MaterialSymbols.Shield,
                        contentDescription = null,
                        tint = if (isError) MaterialTheme.colorScheme.error else orange,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
