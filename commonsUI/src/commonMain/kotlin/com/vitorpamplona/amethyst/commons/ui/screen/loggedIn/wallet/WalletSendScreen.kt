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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.action_paste
import com.vitorpamplona.amethyst.commons.resources.action_scan
import com.vitorpamplona.amethyst.commons.resources.back
import com.vitorpamplona.amethyst.commons.resources.ic_qrcode
import com.vitorpamplona.amethyst.commons.resources.wallet_paste_invoice
import com.vitorpamplona.amethyst.commons.resources.wallet_pay
import com.vitorpamplona.amethyst.commons.resources.wallet_payment_sending
import com.vitorpamplona.amethyst.commons.resources.wallet_payment_success
import com.vitorpamplona.amethyst.commons.resources.wallet_sats
import com.vitorpamplona.amethyst.commons.resources.wallet_send
import com.vitorpamplona.amethyst.commons.resources.wallet_send_no_amount
import com.vitorpamplona.amethyst.commons.resources.wallet_send_unreadable
import com.vitorpamplona.amethyst.commons.resources.wallet_tx_amount
import com.vitorpamplona.amethyst.commons.resources.wallet_tx_to
import com.vitorpamplona.amethyst.commons.service.lnurl.WalletSendTarget
import com.vitorpamplona.amethyst.commons.ui.components.FormFieldSpacing
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenPadding
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.components.util.getText
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.creators.invoice.ConfirmPaymentDialog
import com.vitorpamplona.amethyst.commons.ui.note.creators.invoice.InvoiceDetailsCard
import com.vitorpamplona.amethyst.commons.ui.painterRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.qrcode.SimpleQrCodeScanner
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.wallet.SendState
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.wallet.WalletViewModel
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.wallet.paymentFromUri
import com.vitorpamplona.amethyst.commons.util.formatGrouped
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletSendScreen(
    walletId: String,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val walletViewModel: WalletViewModel = rememberViewModel { WalletViewModel() }

    LaunchedEffect(accountViewModel, walletId) {
        walletViewModel.init(accountViewModel)
        walletViewModel.selectWallet(walletId)
    }

    DisposableEffect(Unit) {
        onDispose { walletViewModel.resetSendState() }
    }

    val sendState by walletViewModel.sendState.collectAsState()
    val wallets by walletViewModel.wallets.collectAsState()
    var invoiceText by remember { mutableStateOf("") }
    var qrScanning by remember { mutableStateOf(false) }
    var amountText by remember { mutableStateOf("") }
    val clipboard = LocalClipboard.current
    val clipboardScope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringRes(Res.string.wallet_send)) },
                navigationIcon = {
                    if (nav.canPop()) {
                        IconButton(onClick = { nav.popBack() }) {
                            Icon(
                                symbol = MaterialSymbols.AutoMirrored.ArrowBack,
                                contentDescription = stringRes(Res.string.back),
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .imePaddingSafe()
                    .fillMaxSize()
                    .padding(FormScreenPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (val state = sendState) {
                is SendState.Idle -> {
                    var now by remember(invoiceText) { mutableLongStateOf(TimeUtils.now()) }
                    val target = remember(invoiceText, now) { WalletSendTarget.parse(invoiceText, now) }
                    val satsToPay = target.satsToPay(amountText.toLongOrNull())
                    val wallet = wallets.firstOrNull { it.id == walletId }
                    // Keyed on the target, so an invoice that expires under the dialog closes it.
                    var confirming by remember(target) { mutableStateOf(false) }

                    if (target is WalletSendTarget.Invoice && !target.isExpired) {
                        LaunchedEffect(target, now) {
                            delay((target.expiresAt + 1 - now).coerceIn(1, TimeUtils.ONE_DAY.toLong()) * 1000)
                            now = TimeUtils.now()
                        }
                    }

                    if (confirming && satsToPay != null && wallet != null) {
                        ConfirmPaymentDialog(
                            amountSats = satsToPay,
                            sourceName = wallet.name,
                            onConfirm = {
                                confirming = false
                                when (target) {
                                    is WalletSendTarget.LightningAddress -> {
                                        walletViewModel.sendToLightningAddress(target.address, satsToPay)
                                    }

                                    is WalletSendTarget.Invoice -> {
                                        walletViewModel.sendPayment(target.bolt11, satsToPay.takeIf { target.needsAmount })
                                    }

                                    WalletSendTarget.Empty, WalletSendTarget.Unreadable -> {}
                                }
                            },
                            onDismiss = { confirming = false },
                        )
                    }

                    Column(
                        modifier = Modifier.fillMaxWidth().keyboardVerticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(FormFieldSpacing),
                    ) {
                        LabeledField(
                            label = Res.string.wallet_tx_to,
                            helper = stringRes(if (target == WalletSendTarget.Unreadable) Res.string.wallet_send_unreadable else Res.string.wallet_paste_invoice),
                            isError = target == WalletSendTarget.Unreadable,
                        ) {
                            FormTextField(
                                value = invoiceText,
                                onValueChange = { invoiceText = it },
                                placeholder = "lnbc1…",
                                isError = target == WalletSendTarget.Unreadable,
                                singleLine = false,
                                minLines = 3,
                                maxLines = 5,
                                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None),
                            )
                        }

                        // Paste and scan sit under the field, not in its trailing
                        // slot: two icon buttons there took ~100dp of the width and
                        // left a pasted address too little room to read.
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            InputActionButton(
                                label = stringRes(Res.string.action_paste),
                                onClick = { clipboardScope.launch { clipboard.getText()?.let { invoiceText = it } } },
                            ) {
                                Icon(
                                    symbol = MaterialSymbols.ContentPaste,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            InputActionButton(
                                label = stringRes(Res.string.action_scan),
                                onClick = { qrScanning = true },
                            ) {
                                Icon(
                                    painter = painterRes(Res.drawable.ic_qrcode, 3),
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        if (qrScanning) {
                            SimpleQrCodeScanner {
                                qrScanning = false
                                if (!it.isNullOrEmpty()) {
                                    // Lightning QRs usually carry the URI prefix (in either
                                    // case); the parser wants the bare invoice.
                                    invoiceText = paymentFromUri(it)
                                }
                            }
                        }

                        if (target is WalletSendTarget.Invoice) {
                            InvoiceDetailsCard(
                                lnInvoice = target.bolt11,
                                amount = target.amountSats?.let { formatGrouped(it) },
                                description = target.description,
                                expiresAt = target.expiresAt,
                                now = now,
                            )
                        }

                        // Neither a Lightning address nor some invoices name an amount, so the screen asks for one.
                        if (target.needsAmount) {
                            LabeledField(
                                label = Res.string.wallet_tx_amount,
                                helper = if (target is WalletSendTarget.Invoice) stringRes(Res.string.wallet_send_no_amount) else null,
                            ) {
                                FormTextField(
                                    value = amountText,
                                    onValueChange = { amountText = it.filter(Char::isDigit) },
                                    placeholder = "21000",
                                    leadingIcon = MaterialSymbols.Bolt,
                                    suffix = stringRes(Res.string.wallet_sats),
                                    textStyle = MaterialTheme.typography.titleMedium,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Button(
                            onClick = {
                                // The timer above stops while the device sleeps, so check the expiry again.
                                now = TimeUtils.now()
                                confirming = true
                            },
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .height(56.dp),
                            shape = RoundedCornerShape(16.dp),
                            enabled = satsToPay != null && wallet != null,
                        ) {
                            Text(
                                stringRes(Res.string.wallet_pay),
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                is SendState.Sending -> {
                    Spacer(modifier = Modifier.weight(1f))
                    CircularProgressIndicator(modifier = Modifier.size(48.dp))
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        stringRes(Res.string.wallet_payment_sending),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                }

                is SendState.Success -> {
                    Spacer(modifier = Modifier.weight(1f))
                    Icon(
                        symbol = MaterialSymbols.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        stringRes(Res.string.wallet_payment_success),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Button(
                        onClick = { nav.popBack() },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(56.dp),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Text(stringRes(Res.string.back))
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                }

                is SendState.Error -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            state.message,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(onClick = { walletViewModel.resetSendState() }) {
                            Text(stringRes(Res.string.back))
                        }
                    }
                }
            }
        }
    }
}

/** Paste / Scan under the input field: an icon and a label sharing the row's width. */
@Composable
private fun RowScope.InputActionButton(
    label: String,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
) {
    FilledTonalButton(
        onClick = onClick,
        modifier = Modifier.weight(1f).height(48.dp),
        shape = RoundedCornerShape(12.dp),
    ) {
        icon()
        Spacer(modifier = Modifier.width(8.dp))
        Text(label)
    }
}
