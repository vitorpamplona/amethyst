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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nipBCOnchainZaps.OnchainBalanceStatus
import com.vitorpamplona.amethyst.commons.onchain.OnchainWithdrawCheck
import com.vitorpamplona.amethyst.commons.onchain.OnchainWithdrawPlanner
import com.vitorpamplona.amethyst.commons.onchain.OnchainZapSendResult
import com.vitorpamplona.amethyst.commons.onchain.WithdrawDestination
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.accessibility_scan_qr_code
import com.vitorpamplona.amethyst.commons.resources.ic_qrcode
import com.vitorpamplona.amethyst.commons.resources.onchain_send_amount
import com.vitorpamplona.amethyst.commons.resources.onchain_send_button_amount
import com.vitorpamplona.amethyst.commons.resources.onchain_send_close
import com.vitorpamplona.amethyst.commons.resources.onchain_send_done
import com.vitorpamplona.amethyst.commons.resources.onchain_send_result_fee
import com.vitorpamplona.amethyst.commons.resources.onchain_send_sats_amount
import com.vitorpamplona.amethyst.commons.resources.onchain_send_sats_suffix
import com.vitorpamplona.amethyst.commons.resources.onchain_send_to
import com.vitorpamplona.amethyst.commons.resources.paste_from_clipboard
import com.vitorpamplona.amethyst.commons.resources.send
import com.vitorpamplona.amethyst.commons.resources.try_again
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_send_address_placeholder
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_send_available
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_send_balance_failed
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_send_below_dust
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_send_insufficient
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_send_invalid_address
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_send_irreversible
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_send_max
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_send_no_receipt
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_send_own_address
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_send_pending
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_send_silent_payment
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_send_silent_payment_unsupported
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_send_success
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_send_title
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_send_total
import com.vitorpamplona.amethyst.commons.ui.components.AdaptiveModal
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.util.getText
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.layouts.LocalScreenLayout
import com.vitorpamplona.amethyst.commons.ui.painterRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.qrcode.SimpleQrCodeScanner
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.bitcoinColor
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.amethyst.commons.util.formatGrouped
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.FeeEstimates
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.Utxo
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Modal (a bottom sheet on a phone, a centered dialog on a wide window) that sends from the
 * NIP-BC wallet to another Bitcoin wallet: any standard mainnet address (`bc1q…`, `bc1p…`, `1…`, `3…`), typed, pasted, or scanned from the other
 * wallet's receive QR code (a BIP-21 `bitcoin:` URI's amount fills the amount field).
 *
 * A plain wallet send, not a zap: no kind:8333 receipt is published. Validation and the fee
 * preview come from [OnchainWithdrawPlanner], which runs the send path's own coin selection on
 * the wallet's cached UTXOs, so "Max" and the fee shown are what the transaction will carry.
 *
 * The wallet card has one Send: [OnchainZapSendDialog] shows this dialog's form,
 * [OnchainAddressSendForm], inside its own modal when its recipient field gets an address. [initialDestination] and [initialAmountSats] carry what was typed there;
 * an amount in a `bitcoin:` link wins over [initialAmountSats]. [initialSendMax] keeps a Max the
 * user had picked. [initialFees] are estimates the caller already fetched, so the form doesn't
 * wait for them again.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnchainAddressSendDialog(
    accountViewModel: AccountViewModel,
    onDismiss: () -> Unit,
    initialDestination: String = "",
    initialAmountSats: Long? = null,
    initialSendMax: Boolean = false,
    initialFees: FeeEstimates? = null,
) {
    var sending by remember { mutableStateOf(false) }
    AdaptiveModal(
        onDismissRequest = { if (!sending) onDismiss() },
        dismissible = !sending,
    ) {
        OnchainAddressSendForm(
            accountViewModel = accountViewModel,
            onDismiss = onDismiss,
            onSendingChange = { sending = it },
            initialDestination = initialDestination,
            initialAmountSats = initialAmountSats,
            initialSendMax = initialSendMax,
            initialFees = initialFees,
        )
    }
}

/**
 * The body of [OnchainAddressSendDialog], without the modal around it, so [OnchainZapSendDialog]
 * can swap to it inside its own sheet when the recipient turns out to be an address: closing one
 * modal and opening another made the sheet slide out and back in, a blink. [onSendingChange]
 * tells the modal when a send is under way, so it won't dismiss mid-send.
 *
 * [onAddressCleared], when given, is called instead of emptying the field when the user clears
 * the address, with the amount typed (or Max), so the host can go back to picking a Nostr user.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OnchainAddressSendForm(
    accountViewModel: AccountViewModel,
    onDismiss: () -> Unit,
    onSendingChange: (Boolean) -> Unit,
    initialDestination: String = "",
    initialAmountSats: Long? = null,
    initialSendMax: Boolean = false,
    initialFees: FeeEstimates? = null,
    onAddressCleared: ((amount: String, sendMax: Boolean) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val wallet = accountViewModel.account.onchainWalletState
    val senderPubKey = accountViewModel.account.signer.pubKey

    var addressInput by rememberSaveable { mutableStateOf(initialDestination) }
    var amountInput by rememberSaveable {
        val requested = OnchainWithdrawPlanner.parseDestination(initialDestination)?.amountSats ?: initialAmountSats
        mutableStateOf(requested?.toString().orEmpty())
    }
    // While on, the amount follows the maximum as the fee tier or the balance changes.
    var sendMax by rememberSaveable { mutableStateOf(initialSendMax && OnchainWithdrawPlanner.parseDestination(initialDestination)?.amountSats == null) }
    var feeTier by remember { mutableStateOf(FeeTier.NORMAL) }
    var sending by remember { mutableStateOf(false) }
    // The modal around this form reads it too, so a send under way can't be swiped away.
    val setSending: (Boolean) -> Unit = {
        sending = it
        onSendingChange(it)
    }
    var result by remember { mutableStateOf<OnchainZapSendResult?>(null) }

    val fees = rememberOnchainFeeEstimates(initialFees)
    val funds by wallet.funds.collectAsStateWithLifecycle()
    val balanceStatus by wallet.status.collectAsStateWithLifecycle()
    // The fee preview needs the UTXO set; fetch it if the cached one is stale.
    LaunchedEffect(Unit) { wallet.refresh() }

    val feeRate = fees?.rateFor(feeTier)
    val maxSats =
        remember(funds, feeRate) {
            val f = funds
            if (f != null && feeRate != null) OnchainWithdrawPlanner.maxSendableSats(f.utxos, feeRate) else null
        }

    val request = remember(addressInput) { OnchainWithdrawPlanner.parseDestination(addressInput) }

    // A scanned or pasted payment request carries the amount the other wallet asked for. Applied
    // on the edit itself, not in an effect keyed on the request, which would fire again after a
    // configuration change and overwrite an amount the user had changed since.
    val onDestinationChange: (String) -> Unit = { input ->
        if (input.isBlank() && onAddressCleared != null) {
            onAddressCleared(if (sendMax) "" else amountInput, sendMax)
        } else {
            addressInput = input
            OnchainWithdrawPlanner.parseDestination(input)?.amountSats?.let { requested ->
                amountInput = requested.toString()
                sendMax = false
            }
        }
    }

    val amountSats = if (sendMax) maxSats else amountInput.toLongOrNull()
    // A silent payment needs the wallet key's ECDH share, which only a signer holding the key here gives.
    val canPaySilentPayments = remember(accountViewModel) { accountViewModel.account.zaps.canPaySilentPayments() }
    val preview =
        rememberPaymentPreview(AddressPreviewInput(addressInput, amountSats, feeRate, funds?.utxos, canPaySilentPayments)) {
            OnchainWithdrawPlanner.check(it.destination, it.amountSats, it.feeRate, senderPubKey, it.utxos, it.canPaySilentPayments)
        }
    // Shown while the next preview is worked out; only a current one may enable the button.
    val check = preview.value ?: OnchainWithdrawCheck.NoAddress

    val isLargeScreen = LocalScreenLayout.current.isLargeScreen
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                // A phone's sheet fills the screen; a desktop dialog fits its content.
                .then(if (isLargeScreen) Modifier else Modifier.fillMaxHeight())
                .imePaddingSafe()
                .navigationBarsPadding(),
    ) {
        OnchainSheetHeader(
            title = stringRes(Res.string.wallet_onchain_send_title),
            onClose = { if (!sending) onDismiss() },
        )

        when (val r = result) {
            is OnchainZapSendResult.Success -> {
                Column(
                    modifier =
                        Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    SuccessBody(r, title = stringRes(Res.string.wallet_onchain_send_success))
                }
                DoneButton(label = stringRes(Res.string.onchain_send_done), onClick = onDismiss)
            }

            is OnchainZapSendResult.Failure -> {
                Column(
                    modifier =
                        Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    FailureBody(r)
                }
                DoneButton(label = stringRes(Res.string.onchain_send_close), onClick = onDismiss)
            }

            null -> {
                if (sending) {
                    SendingState()
                } else {
                    Column(
                        modifier =
                            Modifier
                                .weight(1f, fill = !isLargeScreen)
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 20.dp),
                    ) {
                        DestinationSection(
                            addressInput = addressInput,
                            onAddressChange = onDestinationChange,
                            check = check,
                            requestLabel = request?.label?.takeIf { it.isNotBlank() },
                            destination = request?.let { OnchainWithdrawPlanner.destinationOf(it, canPaySilentPayments) },
                        )

                        // The zap sheet's Send publishes a receipt; an address gets none. Say so.
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringRes(Res.string.wallet_onchain_send_no_receipt),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        SectionSpacer()

                        AddressAmountSection(
                            amountText = if (sendMax) maxSats?.toString().orEmpty() else amountInput,
                            onAmountChange = {
                                sendMax = false
                                amountInput = it
                            },
                            onMax = { sendMax = true },
                            sendMax = sendMax,
                            maxSats = maxSats,
                            pendingSats = funds?.unconfirmedSats ?: 0L,
                            check = check,
                        )

                        SectionSpacer()

                        FeeSection(
                            feeTier = feeTier,
                            onFeeTierChange = { feeTier = it },
                            fees = fees,
                        )

                        (check as? OnchainWithdrawCheck.Ready)?.let { ready ->
                            SectionSpacer()
                            PaymentSummary(feeSats = ready.feeSats, totalSats = ready.totalSats)
                        }

                        if (check == OnchainWithdrawCheck.WaitingForBalance && balanceStatus == OnchainBalanceStatus.ERROR) {
                            SectionSpacer()
                            BalanceUnavailableNotice(onRetry = { wallet.refresh(force = true) })
                        }

                        Spacer(Modifier.height(16.dp))
                    }

                    // Next to the button it guards, where it is read just before the tap.
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 24.dp, end = 24.dp, top = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            symbol = MaterialSymbols.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringRes(Res.string.wallet_onchain_send_irreversible),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    val ready = (check as? OnchainWithdrawCheck.Ready)?.takeIf { preview.isCurrent }
                    Button(
                        onClick = {
                            // A second tap (or a held Enter key) before the sheet recomposes must not pay twice.
                            if (sending) return@Button
                            val toSend = ready ?: return@Button
                            val rate = feeRate ?: return@Button
                            setSending(true)
                            scope.launch {
                                // Released however the send ends, or the modal would never close.
                                try {
                                    val zaps = accountViewModel.account.zaps
                                    result =
                                        when (val payTo = toSend.destination) {
                                            is WithdrawDestination.Address -> {
                                                zaps.sendOnchainToAddress(payTo.address.address, toSend.amountSats, rate, maxFeeSats = toSend.feeSats)
                                            }

                                            is WithdrawDestination.SilentPayment -> {
                                                zaps.sendOnchainToSilentPayment(payTo.address, toSend.amountSats, rate, maxFeeSats = toSend.feeSats)
                                            }
                                        }
                                } finally {
                                    setSending(false)
                                }
                            }
                        },
                        enabled = ready != null,
                        colors =
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.bitcoinColor,
                                contentColor = Color.White,
                            ),
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 12.dp)
                                .height(52.dp),
                    ) {
                        Icon(
                            symbol = MaterialSymbols.CurrencyBitcoin,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text =
                                if (ready != null) {
                                    stringRes(Res.string.onchain_send_button_amount, formatGrouped(ready.amountSats))
                                } else {
                                    stringRes(Res.string.send)
                                },
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun DestinationSection(
    addressInput: String,
    onAddressChange: (String) -> Unit,
    check: OnchainWithdrawCheck,
    requestLabel: String?,
    destination: WithdrawDestination?,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var qrScanning by remember { mutableStateOf(false) }
    val orange = MaterialTheme.colorScheme.bitcoinColor
    // The card stands in for the field only while nobody edits it: a focused field taken out of
    // composition reports its stale text as it goes, which threw a pasted or just-completed
    // address away.
    var fieldFocused by remember { mutableStateOf(false) }
    var focusFieldNext by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }

    SectionLabel(stringRes(Res.string.onchain_send_to))

    val error =
        when (check) {
            OnchainWithdrawCheck.InvalidAddress -> stringRes(Res.string.wallet_onchain_send_invalid_address)
            OnchainWithdrawCheck.OwnAddress -> stringRes(Res.string.wallet_onchain_send_own_address)
            OnchainWithdrawCheck.SilentPaymentUnsupported -> stringRes(Res.string.wallet_onchain_send_silent_payment_unsupported)
            else -> null
        }

    if (destination != null && !fieldFocused) {
        WithdrawDestinationCard(
            destination = destination,
            requestLabel = requestLabel,
            note =
                error ?: if (destination is WithdrawDestination.SilentPayment) {
                    stringRes(Res.string.wallet_onchain_send_silent_payment)
                } else {
                    null
                },
            isError = error != null,
            onClear = {
                onAddressChange("")
                focusFieldNext = true
            },
        )
    } else {
        if (focusFieldNext) {
            LaunchedEffect(Unit) {
                focusRequester.requestFocus()
                focusFieldNext = false
            }
        }
        OnchainTextField(
            value = addressInput,
            onValueChange = { onAddressChange(it.trim()) },
            placeholder = stringRes(Res.string.wallet_onchain_send_address_placeholder),
            error = error,
            trailingIcon = {
                Row {
                    IconButton(
                        onClick = {
                            scope.launch { clipboard.getText()?.let { onAddressChange(it.trim()) } }
                        },
                    ) {
                        Icon(
                            symbol = MaterialSymbols.ContentPaste,
                            contentDescription = stringRes(Res.string.paste_from_clipboard),
                            tint = orange,
                        )
                    }
                    IconButton(onClick = { qrScanning = true }) {
                        Icon(
                            painter = painterRes(Res.drawable.ic_qrcode, 3),
                            contentDescription = stringRes(Res.string.accessibility_scan_qr_code),
                            tint = orange,
                        )
                    }
                }
            },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .onFocusChanged { fieldFocused = it.isFocused },
        )
    }

    if (qrScanning) {
        SimpleQrCodeScanner {
            qrScanning = false
            if (!it.isNullOrBlank()) onAddressChange(it.trim())
        }
    }
}

@Composable
private fun AddressAmountSection(
    amountText: String,
    onAmountChange: (String) -> Unit,
    onMax: () -> Unit,
    sendMax: Boolean,
    maxSats: Long?,
    pendingSats: Long,
    check: OnchainWithdrawCheck,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringRes(Res.string.onchain_send_amount),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (maxSats != null) {
            Text(
                text = stringRes(Res.string.wallet_onchain_send_available, formatGrouped(maxSats)),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    Spacer(Modifier.height(6.dp))

    val error =
        when (check) {
            is OnchainWithdrawCheck.BelowDust -> {
                stringRes(Res.string.wallet_onchain_send_below_dust, formatGrouped(check.minSats))
            }

            is OnchainWithdrawCheck.InsufficientFunds -> {
                stringRes(Res.string.wallet_onchain_send_insufficient, formatGrouped(check.maxSats))
            }

            else -> {
                null
            }
        }

    OnchainTextField(
        value = amountText,
        onValueChange = { onAmountChange(it.filter(Char::isDigit).take(16)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        placeholder = "0",
        suffix = stringRes(Res.string.onchain_send_sats_suffix),
        textStyle = MaterialTheme.typography.titleMedium,
        trailingIcon = {
            TextButton(
                onClick = onMax,
                enabled = !sendMax && maxSats != null && maxSats > 0,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.bitcoinColor),
            ) {
                Text(stringRes(Res.string.wallet_onchain_send_max), fontWeight = FontWeight.SemiBold)
            }
        },
        error = error,
    )

    if (pendingSats > 0) {
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringRes(Res.string.wallet_onchain_send_pending, formatGrouped(pendingSats)),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun PaymentSummary(
    feeSats: Long,
    totalSats: Long,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SummaryRow(stringRes(Res.string.onchain_send_result_fee), stringRes(Res.string.onchain_send_sats_amount, formatGrouped(feeSats)))
            SummaryRow(
                stringRes(Res.string.wallet_onchain_send_total),
                stringRes(Res.string.onchain_send_sats_amount, formatGrouped(totalSats)),
                emphasize = true,
            )
        }
    }
}

@Composable
private fun SummaryRow(
    label: String,
    value: String,
    emphasize: Boolean = false,
) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (emphasize) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

/** Everything the address preview reads, so a change to any of it computes a new one. */
private data class AddressPreviewInput(
    val destination: String,
    val amountSats: Long?,
    val feeRate: Double?,
    val utxos: List<Utxo>?,
    val canPaySilentPayments: Boolean,
)

/**
 * Says the balance didn't load, so no fee can be shown, and offers to fetch it again. Without
 * it the send button just stays off: a failed first load is not retried for a minute.
 */
@Composable
internal fun BalanceUnavailableNotice(onRetry: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringRes(Res.string.wallet_onchain_send_balance_failed),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onRetry) { Text(stringRes(Res.string.try_again)) }
    }
}

/**
 * A payment preview worked out off the main thread: [value] is the latest one, kept on screen
 * while the next is computed, and [isCurrent] says whether it is for the inputs shown now. Only a
 * current preview may enable a send button, so a fast tap never pays on a stale one.
 */
internal class PaymentPreview<V>(
    val value: V?,
    val isCurrent: Boolean,
)

/**
 * Runs [compute] for [input] on [Dispatchers.Default] whenever [input] changes. A preview builds
 * the unsigned transaction (coin selection over every cached coin), which for a wallet that
 * received hundreds of small zaps is too slow to redo on the main thread on every keystroke.
 * [input] must hold everything [compute] reads.
 */
@Composable
internal fun <K, V> rememberPaymentPreview(
    input: K,
    compute: (K) -> V,
): PaymentPreview<V> {
    val latest by produceState<Pair<K, V>?>(initialValue = null, input) {
        val result = withContext(Dispatchers.Default) { compute(input) }
        value = input to result
    }
    val last = latest
    return PaymentPreview(last?.second, last != null && last.first == input)
}

/**
 * The chain backend's fee estimates, fetched once with a bounded retry: the backend is wired up
 * asynchronously at boot and the explorer can be flaky, and without a rate nothing can be sent.
 * [initial], when given, is used as is and nothing is fetched. It is read live: a caller still
 * fetching hands its estimates over when they arrive, and this stops fetching its own.
 */
@Composable
internal fun rememberOnchainFeeEstimates(initial: FeeEstimates? = null): FeeEstimates? {
    val given by rememberUpdatedState(initial)
    var fees by remember { mutableStateOf<FeeEstimates?>(null) }
    LaunchedEffect(Unit) {
        repeat(4) { attempt ->
            if (given != null || fees != null) return@LaunchedEffect
            val backend = LocalCache.onchainBackend
            if (backend != null) {
                val newFees = runCatchingCancellable { withContext(Dispatchers.IO) { backend.feeEstimates() } }.getOrNull()
                if (newFees != null) {
                    fees = newFees
                    return@LaunchedEffect
                }
            }
            if (attempt < 3) delay(1_000L * (attempt + 1))
        }
    }
    return given ?: fees
}
