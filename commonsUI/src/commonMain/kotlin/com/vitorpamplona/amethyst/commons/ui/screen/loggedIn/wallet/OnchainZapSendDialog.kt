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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.DEFAULT_ONCHAIN_ZAP_SATS
import com.vitorpamplona.amethyst.commons.model.MIN_ONCHAIN_ZAP_SATS
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.nipBCOnchainZaps.OnchainBalanceStatus
import com.vitorpamplona.amethyst.commons.onchain.DustRecipientException
import com.vitorpamplona.amethyst.commons.onchain.OnchainWithdrawPlanner
import com.vitorpamplona.amethyst.commons.onchain.OnchainZapCheck
import com.vitorpamplona.amethyst.commons.onchain.OnchainZapPlanner
import com.vitorpamplona.amethyst.commons.onchain.OnchainZapSendError
import com.vitorpamplona.amethyst.commons.onchain.OnchainZapSendResult
import com.vitorpamplona.amethyst.commons.onchain.OnchainZapSendStage
import com.vitorpamplona.amethyst.commons.onchain.OnchainZapShare
import com.vitorpamplona.amethyst.commons.onchain.OnchainZapSplitter
import com.vitorpamplona.amethyst.commons.onchain.ui.labelRes
import com.vitorpamplona.amethyst.commons.onchain.ui.technicalDetail
import com.vitorpamplona.amethyst.commons.onchain.ui.userMessageText
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.accessibility_scan_qr_code
import com.vitorpamplona.amethyst.commons.resources.ic_qrcode
import com.vitorpamplona.amethyst.commons.resources.onchain_send_amount
import com.vitorpamplona.amethyst.commons.resources.onchain_send_broadcast_no_receipt
import com.vitorpamplona.amethyst.commons.resources.onchain_send_button_amount
import com.vitorpamplona.amethyst.commons.resources.onchain_send_button_amount_split
import com.vitorpamplona.amethyst.commons.resources.onchain_send_cannot_build
import com.vitorpamplona.amethyst.commons.resources.onchain_send_cannot_zap_self
import com.vitorpamplona.amethyst.commons.resources.onchain_send_change_recipient
import com.vitorpamplona.amethyst.commons.resources.onchain_send_close
import com.vitorpamplona.amethyst.commons.resources.onchain_send_comment_label
import com.vitorpamplona.amethyst.commons.resources.onchain_send_done
import com.vitorpamplona.amethyst.commons.resources.onchain_send_dont_split
import com.vitorpamplona.amethyst.commons.resources.onchain_send_failed_at
import com.vitorpamplona.amethyst.commons.resources.onchain_send_fee_eta_fast
import com.vitorpamplona.amethyst.commons.resources.onchain_send_fee_eta_normal
import com.vitorpamplona.amethyst.commons.resources.onchain_send_fee_eta_slow
import com.vitorpamplona.amethyst.commons.resources.onchain_send_fee_fast
import com.vitorpamplona.amethyst.commons.resources.onchain_send_fee_normal
import com.vitorpamplona.amethyst.commons.resources.onchain_send_fee_rate
import com.vitorpamplona.amethyst.commons.resources.onchain_send_fee_slow
import com.vitorpamplona.amethyst.commons.resources.onchain_send_loading_fees
import com.vitorpamplona.amethyst.commons.resources.onchain_send_min_warning
import com.vitorpamplona.amethyst.commons.resources.onchain_send_post_author
import com.vitorpamplona.amethyst.commons.resources.onchain_send_priority
import com.vitorpamplona.amethyst.commons.resources.onchain_send_recipient_placeholder
import com.vitorpamplona.amethyst.commons.resources.onchain_send_result_change
import com.vitorpamplona.amethyst.commons.resources.onchain_send_result_fee
import com.vitorpamplona.amethyst.commons.resources.onchain_send_result_transaction
import com.vitorpamplona.amethyst.commons.resources.onchain_send_sats_amount
import com.vitorpamplona.amethyst.commons.resources.onchain_send_sats_suffix
import com.vitorpamplona.amethyst.commons.resources.onchain_send_sending
import com.vitorpamplona.amethyst.commons.resources.onchain_send_splits_label
import com.vitorpamplona.amethyst.commons.resources.onchain_send_splits_skipped
import com.vitorpamplona.amethyst.commons.resources.onchain_send_success
import com.vitorpamplona.amethyst.commons.resources.onchain_send_title
import com.vitorpamplona.amethyst.commons.resources.onchain_send_to
import com.vitorpamplona.amethyst.commons.resources.onchain_send_use_note_split
import com.vitorpamplona.amethyst.commons.resources.reload_mint_sats_amount
import com.vitorpamplona.amethyst.commons.resources.send
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_send_available
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_send_insufficient
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_send_max
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_send_pending
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_send_title
import com.vitorpamplona.amethyst.commons.ui.components.AdaptiveModal
import com.vitorpamplona.amethyst.commons.ui.components.FormFieldShape
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.SpellCheckedOutlinedTextField
import com.vitorpamplona.amethyst.commons.ui.components.formFieldColors
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.components.namecoin.NamecoinResolutionRow
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.layouts.LocalScreenLayout
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.EmptyNav
import com.vitorpamplona.amethyst.commons.ui.note.UserPicture
import com.vitorpamplona.amethyst.commons.ui.note.creators.userSuggestions.ShowUserSuggestionList
import com.vitorpamplona.amethyst.commons.ui.note.creators.userSuggestions.UserSuggestionState
import com.vitorpamplona.amethyst.commons.ui.painterRes
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.qrcode.SimpleQrCodeScanner
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.wallet.sats
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.bitcoinColor
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.util.formatGrouped
import com.vitorpamplona.amethyst.commons.util.showAmount
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull
import com.vitorpamplona.quartz.nip57Zaps.splits.ZapSplitSetup
import com.vitorpamplona.quartz.nip57Zaps.splits.ZapSplitSetupLnAddress
import com.vitorpamplona.quartz.nip57Zaps.splits.zapSplitSetup
import com.vitorpamplona.quartz.nipBCOnchainZaps.builder.OnchainZapBuilder
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.FeeEstimates
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.Utxo
import com.vitorpamplona.quartz.utils.BigDecimal
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource

/** Shared with the profile Send Payment screen's on-chain rail. */
enum class FeeTier(
    val labelRes: StringResource,
    val etaLabelRes: StringResource,
) {
    SLOW(Res.string.onchain_send_fee_slow, Res.string.onchain_send_fee_eta_slow),
    NORMAL(Res.string.onchain_send_fee_normal, Res.string.onchain_send_fee_eta_normal),
    FAST(Res.string.onchain_send_fee_fast, Res.string.onchain_send_fee_eta_fast),
}

fun FeeEstimates.rateFor(tier: FeeTier): Double =
    when (tier) {
        FeeTier.SLOW -> slowSatPerVbyte
        FeeTier.NORMAL -> normalSatPerVbyte
        FeeTier.FAST -> fastSatPerVbyte
    }

/**
 * Modal that drives a NIP-BC onchain zap: a bottom sheet on a phone, a centered dialog on a
 * wide window ([AdaptiveModal]).
 *
 * Layout (top to bottom):
 *   - Title row with close button
 *   - Recipient picker — search field with inline dropdown, or selected-user chip
 *   - Amount section — quick-pick chips (reuses [AccountViewModel.zapAmountChoices])
 *     and a big sats text field
 *   - Optional comment
 *   - Fee priority — three equal segments with name, ETA and rate
 *   - Sticky bottom send button
 *
 * When [recipientPubKey] is null the user picks a recipient. When provided
 * (e.g. from a note's zap menu) the recipient is fixed and [zappedEvent]
 * attributes the zap to that event.
 *
 * A plain Bitcoin address (`bc1…`, `1…`, `3…`, `sp1…` or a `bitcoin:` link) typed, pasted or
 * scanned into the recipient field has no Nostr user to zap, so the modal swaps its content to
 * [OnchainAddressSendForm] for it, carrying the amount over: a plain send without a receipt.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnchainZapSendDialog(
    accountViewModel: AccountViewModel,
    onDismiss: () -> Unit,
    recipientPubKey: HexKey? = null,
    zappedEvent: EventHintBundle<out Event>? = null,
    prefillAmountSats: Long? = null,
    prefillComment: String = "",
) {
    // Fetched here, above both forms, so swapping between them doesn't fetch again.
    val fees = rememberOnchainFeeEstimates()
    // A Bitcoin address in the recipient field: the modal swaps to the address form. Saved, so a
    // rotation or a window resize keeps the address form, whose own fields are saved too.
    var payAddress by rememberSaveable { mutableStateOf<String?>(null) }
    // What the user typed, carried from one form to the other.
    var amount by rememberSaveable { mutableStateOf(prefillAmountSats?.toString().orEmpty()) }
    var sendMax by rememberSaveable { mutableStateOf(false) }
    var comment by rememberSaveable { mutableStateOf(prefillComment) }
    // Back from a cleared address: the recipient field takes the focus, for the next one.
    var focusRecipient by remember { mutableStateOf(false) }
    // A payment going out in either form: the modal stays up until it is done.
    var sending by remember { mutableStateOf(false) }

    // One modal for both forms: closing this one to open the address sheet as its own modal
    // made the sheet (or the desktop dialog) slide out and back in, a blink.
    AdaptiveModal(
        onDismissRequest = { if (!sending) onDismiss() },
        dismissible = !sending,
    ) {
        val destination = payAddress
        if (destination != null) {
            OnchainAddressSendForm(
                accountViewModel = accountViewModel,
                onDismiss = onDismiss,
                onSendingChange = { sending = it },
                initialDestination = destination,
                initialAmountSats = if (sendMax) null else amount.trim().toLongOrNull(),
                initialSendMax = sendMax,
                initialFees = fees,
                onAddressCleared = { typedAmount, typedMax ->
                    amount = typedAmount
                    sendMax = typedMax
                    focusRecipient = true
                    payAddress = null
                },
            )
        } else {
            OnchainZapSendForm(
                accountViewModel = accountViewModel,
                onDismiss = onDismiss,
                onSendingChange = { sending = it },
                fees = fees,
                recipientPubKey = recipientPubKey,
                zappedEvent = zappedEvent,
                initialAmount = amount,
                initialSendMax = sendMax,
                initialComment = comment,
                focusRecipient = focusRecipient,
                onAddress = { address, typedAmount, typedMax, typedComment ->
                    amount = typedAmount
                    sendMax = typedMax
                    comment = typedComment
                    payAddress = address
                },
            )
        }
    }
}

/**
 * The zap form inside [OnchainZapSendDialog]'s modal. Its state (recipient search, zap splits,
 * the zap preview) lives only while it is shown, so none of it runs behind the address form.
 * [onAddress] hands over a Bitcoin address typed into the recipient field, with the amount, Max
 * and comment typed so far.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OnchainZapSendForm(
    accountViewModel: AccountViewModel,
    onDismiss: () -> Unit,
    onSendingChange: (Boolean) -> Unit,
    fees: FeeEstimates?,
    recipientPubKey: HexKey?,
    zappedEvent: EventHintBundle<out Event>?,
    initialAmount: String,
    initialSendMax: Boolean,
    initialComment: String,
    focusRecipient: Boolean,
    onAddress: (address: String, amount: String, sendMax: Boolean, comment: String) -> Unit,
) {
    val scope = rememberCoroutineScope()

    val userSuggestions =
        remember {
            UserSuggestionState(accountViewModel.account, accountViewModel.nip05ClientBuilder())
        }
    DisposableEffect(Unit) {
        onDispose { userSuggestions.reset() }
    }

    var searchInput by remember { mutableStateOf("") }
    var selectedUser by remember { mutableStateOf<User?>(null) }
    var amountInput by remember { mutableStateOf(initialAmount) }
    var comment by remember { mutableStateOf(initialComment) }
    var feeTier by remember { mutableStateOf(FeeTier.NORMAL) }
    // The balance, for the available amount, Max, and the fee and total before sending. The
    // preview needs the UTXO set; refresh skips a snapshot that is still fresh.
    val wallet = accountViewModel.account.onchainWalletState
    val funds by wallet.funds.collectAsStateWithLifecycle()
    val balanceStatus by wallet.status.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { wallet.refresh() }
    // While on, the amount follows the maximum as the fee tier or the balance changes.
    var sendMax by remember { mutableStateOf(initialSendMax) }

    var sending by remember { mutableStateOf(false) }
    // The modal around this form reads it too, so a send under way can't be swiped away.
    val setSending: (Boolean) -> Unit = {
        sending = it
        onSendingChange(it)
    }
    var result by remember { mutableStateOf<OnchainZapSendResult?>(null) }

    // Pull pubkey-based zap splits off the zapped event. Lightning-address-only
    // splits are dropped because we can't derive a Taproot output from an
    // lnAddress — they appear in [skippedLnSplits] so the UI can warn the user
    // that those recipients won't be paid on-chain. The sender's own pubkey is
    // also dropped (zapping your own post is common; the on-chain builder
    // refuses self-pays) and duplicate pubkeys are merged.
    val senderPubKey = accountViewModel.account.signer.pubKey
    val zappedEventId = zappedEvent?.event?.id
    val rawSplits =
        remember(zappedEventId) {
            zappedEvent?.event?.zapSplitSetup().orEmpty()
        }
    val onchainSplits =
        remember(zappedEventId, senderPubKey) {
            val raw = rawSplits.filterIsInstance<ZapSplitSetup>().map { it.pubKeyHex to it.weight }
            OnchainZapSplitter.prepare(raw, senderPubKey)
        }
    val skippedLnSplits =
        remember(zappedEventId) {
            rawSplits.filterIsInstance<ZapSplitSetupLnAddress>()
        }
    var useSplits by remember(zappedEventId) { mutableStateOf(onchainSplits.isNotEmpty()) }
    val splitMode = useSplits && onchainSplits.isNotEmpty()

    // On-chain shares the single zap-amount list now; show only the entries
    // that clear the on-chain minimum as quick presets.
    val zapAmountChoices by accountViewModel.account.settings.syncedSettings.zaps.zapAmountChoices
        .collectAsStateWithLifecycle()
    // Presets that clear the on-chain minimum. If the user's unified list has
    // none (e.g. only small Lightning amounts), fall back to a sensible default
    // so the dialog still offers a quick-pick chip instead of an empty row.
    val presetAmounts =
        remember(zapAmountChoices) {
            zapAmountChoices.filter { it >= MIN_ONCHAIN_ZAP_SATS }.ifEmpty { listOf(DEFAULT_ONCHAIN_ZAP_SATS) }
        }

    // Mirror the dropdown's NIP-05 / Namecoin (.bit) resolution so Send can
    // enable as soon as the typed name resolves, without forcing the user to
    // tap the suggestion. Reuses the exact same path as the dropdown, so
    // bare .bit names (e.g. testls.bit) and m@testls.bit both work.
    val nip05Resolved by userSuggestions.nip05ResolutionFlow.collectAsStateWithLifecycle(initialValue = null)

    val resolvedRecipient: HexKey? =
        recipientPubKey
            ?: selectedUser?.pubkeyHex
            ?: searchInput.trim().takeIf { it.isNotEmpty() }?.let { decodePublicKeyAsHexOrNull(it) }
            ?: nip05Resolved?.pubkeyHex
    val feeRate = fees?.rateFor(feeTier)
    val recipientCount = if (splitMode) onchainSplits.size else 1
    val maxSats =
        remember(funds, feeRate, recipientCount) {
            val f = funds
            if (f != null && feeRate != null) OnchainZapPlanner.maxSendableSats(f.utxos, feeRate, recipientCount) else null
        }
    val amountSats = if (sendMax) maxSats else amountInput.trim().toLongOrNull()

    // Preview the per-recipient share allocation. Always compute the full
    // list (even when some shares would land below dust) so the UI can show
    // every recipient's amount; below-dust offenders are flagged separately
    // and gate the Send button so the user can't tap into a guaranteed
    // BUILDING-stage failure.
    val previewShares =
        remember(splitMode, onchainSplits, amountSats) {
            if (!splitMode || amountSats == null || amountSats <= 0) {
                null
            } else {
                runCatching {
                    OnchainZapSplitter.distributeUnchecked(amountSats, onchainSplits)
                }.getOrNull()
            }
        }
    val belowDustShares =
        remember(previewShares) {
            previewShares.orEmpty().filter { it.sats < OnchainZapBuilder.DUST_THRESHOLD_SATS }
        }

    val belowMinimum = amountSats != null && amountSats > 0 && amountSats < MIN_ONCHAIN_ZAP_SATS

    // Whether the wallet can pay it, and the fee, on the coin selection the send path runs.
    val previewRecipients =
        remember(splitMode, previewShares, resolvedRecipient, amountSats) {
            when {
                splitMode -> previewShares.orEmpty().map { it.recipientPubKey to it.sats }
                resolvedRecipient != null && amountSats != null -> listOf(resolvedRecipient to amountSats)
                else -> emptyList()
            }
        }
    val preview =
        rememberPaymentPreview(ZapPreviewInput(previewRecipients, feeRate, funds?.utxos)) {
            OnchainZapPlanner.check(senderPubKey, it.recipients, it.feeRate, it.utxos)
        }
    // Shown while the next preview is worked out; only a current one may enable Send.
    val check = preview.value ?: OnchainZapCheck.Incomplete
    val ready = (check as? OnchainZapCheck.Ready)?.takeIf { preview.isCurrent }
    // A failed balance load is not retried for a minute. A zap could always go out without the
    // preview (the send path loads the coins itself), so it still can, with no fee shown.
    val balanceFailed = funds == null && balanceStatus == OnchainBalanceStatus.ERROR
    val isSelfZap = !splitMode && resolvedRecipient == senderPubKey

    val canSend =
        !sending &&
            result == null &&
            (splitMode || (resolvedRecipient != null && resolvedRecipient != senderPubKey)) &&
            amountSats != null &&
            amountSats >= MIN_ONCHAIN_ZAP_SATS &&
            fees != null &&
            (ready != null || (balanceFailed && preview.isCurrent && check == OnchainZapCheck.WaitingForBalance)) &&
            (!splitMode || (previewShares != null && belowDustShares.isEmpty()))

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
            // From the wallet card it pays a Nostr user or any address; from a note, a zap.
            title = stringRes(if (recipientPubKey == null && zappedEvent == null) Res.string.wallet_onchain_send_title else Res.string.onchain_send_title),
            onClose = { if (!sending) onDismiss() },
        )

        when (val r = result) {
            is OnchainZapSendResult.Success -> {
                Column(
                    modifier =
                        Modifier
                            .weight(1f, fill = false)
                            .keyboardVerticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    SuccessBody(r)
                }
                DoneButton(label = stringRes(Res.string.onchain_send_done), onClick = onDismiss)
            }

            is OnchainZapSendResult.Failure -> {
                Column(
                    modifier =
                        Modifier
                            .weight(1f, fill = false)
                            .keyboardVerticalScroll(rememberScrollState())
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
                                .weight(1f, fill = false)
                                .keyboardVerticalScroll(rememberScrollState())
                                .padding(horizontal = 20.dp),
                    ) {
                        if (splitMode) {
                            SplitsRecipientSection(
                                splits = onchainSplits,
                                previewShares = previewShares,
                                skippedLnSplits = skippedLnSplits,
                                onDisable = { useSplits = false },
                                accountViewModel = accountViewModel,
                            )
                        } else {
                            RecipientSection(
                                accountViewModel = accountViewModel,
                                recipientPubKey = recipientPubKey,
                                userSuggestions = userSuggestions,
                                selectedUser = selectedUser,
                                onSelectUser = {
                                    selectedUser = it
                                    searchInput = ""
                                    userSuggestions.reset()
                                },
                                onClearUser = {
                                    selectedUser = null
                                    searchInput = ""
                                    userSuggestions.reset()
                                },
                                searchInput = searchInput,
                                onSearchChange = { newValue ->
                                    if (OnchainWithdrawPlanner.parseDestination(newValue.trim()) != null) {
                                        userSuggestions.reset()
                                        onAddress(newValue.trim(), if (sendMax) "" else amountInput, sendMax, comment)
                                        return@RecipientSection
                                    }
                                    searchInput = newValue
                                    if (newValue.length > 2) {
                                        userSuggestions.processCurrentWord(newValue)
                                    } else {
                                        userSuggestions.reset()
                                    }
                                },
                                focusOnStart = focusRecipient,
                            )
                            if (onchainSplits.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                TextButton(
                                    onClick = { useSplits = true },
                                ) {
                                    Text(pluralStringRes(Res.plurals.onchain_send_use_note_split, onchainSplits.size, onchainSplits.size))
                                }
                            }
                        }

                        SectionSpacer()

                        AmountSection(
                            amountInput = if (sendMax) maxSats?.toString().orEmpty() else amountInput,
                            onAmountChange = {
                                sendMax = false
                                amountInput = it
                            },
                            presetAmounts = presetAmounts,
                            belowMinimum = belowMinimum,
                            availableSats = maxSats,
                            sendMax = sendMax,
                            onMax = { sendMax = true },
                            pendingSats = funds?.unconfirmedSats ?: 0L,
                            insufficientMaxSats = (check as? OnchainZapCheck.InsufficientFunds)?.maxSats,
                        )

                        SectionSpacer()

                        SectionLabel(stringRes(Res.string.onchain_send_comment_label))
                        SpellCheckedOutlinedTextField(
                            value = comment,
                            onValueChange = { comment = it },
                            maxLines = 3,
                            textStyle = MaterialTheme.typography.bodyLarge,
                            shape = FormFieldShape,
                            colors = onchainFormFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        SectionSpacer()

                        FeeSection(
                            feeTier = feeTier,
                            onFeeTierChange = { feeTier = it },
                            fees = fees,
                        )

                        (check as? OnchainZapCheck.Ready)?.let { ready ->
                            SectionSpacer()
                            PaymentSummary(feeSats = ready.feeSats, totalSats = ready.totalSats)
                        }

                        if (check == OnchainZapCheck.WaitingForBalance && balanceFailed) {
                            SectionSpacer()
                            BalanceUnavailableNotice(onRetry = { wallet.refresh(force = true) })
                        }

                        // Refusals with no message of their own elsewhere in the sheet. A split's
                        // below-dust shares have theirs in the recipients list.
                        val refusal =
                            when {
                                isSelfZap -> stringRes(Res.string.onchain_send_cannot_zap_self)
                                check is OnchainZapCheck.Invalid && belowDustShares.isEmpty() -> stringRes(Res.string.onchain_send_cannot_build)
                                else -> null
                            }
                        if (refusal != null) {
                            SectionSpacer()
                            Text(
                                text = refusal,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }

                        Spacer(Modifier.height(20.dp))
                    }

                    SendButton(
                        enabled = canSend,
                        amountSats = amountSats,
                        splitWays = if (splitMode) onchainSplits.size else 0,
                        onClick = {
                            // A second tap (or a held Enter key) before the sheet recomposes must not pay twice.
                            if (sending) return@SendButton
                            val amount = amountSats ?: return@SendButton
                            val feeRate = fees?.rateFor(feeTier) ?: return@SendButton
                            // The fee on screen is the most this send may pay; null when the
                            // balance didn't load and no fee was shown.
                            val maxFeeSats = ready?.feeSats
                            setSending(true)
                            scope.launch {
                                // Released however the send ends, or the modal would never close.
                                try {
                                    val r =
                                        if (splitMode) {
                                            val shares =
                                                try {
                                                    OnchainZapSplitter.distribute(
                                                        totalSats = amount,
                                                        splits = onchainSplits,
                                                        dustThresholdSats = OnchainZapBuilder.DUST_THRESHOLD_SATS,
                                                    )
                                                } catch (e: DustRecipientException) {
                                                    result =
                                                        OnchainZapSendResult.Failure(
                                                            stage = OnchainZapSendStage.BUILDING,
                                                            error = OnchainZapSendError.RECIPIENT_BELOW_DUST,
                                                            message = e.message ?: "A recipient share is below dust",
                                                            cause = e,
                                                        )
                                                    return@launch
                                                }
                                            accountViewModel.account.zaps.sendOnchainZapWithSplits(
                                                recipients = shares,
                                                feeRateSatPerVByte = feeRate,
                                                comment = comment.trim(),
                                                zappedEvent = zappedEvent,
                                                maxFeeSats = maxFeeSats,
                                            )
                                        } else {
                                            val recipient = resolvedRecipient ?: return@launch
                                            accountViewModel.account.zaps.sendOnchainZap(
                                                recipientPubKey = recipient,
                                                amountSats = amount,
                                                feeRateSatPerVByte = feeRate,
                                                comment = comment.trim(),
                                                zappedEvent = zappedEvent,
                                                maxFeeSats = maxFeeSats,
                                            )
                                        }
                                    result = r
                                } finally {
                                    setSending(false)
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
internal fun SectionSpacer() {
    Spacer(Modifier.height(16.dp))
}

@Composable
internal fun OnchainSheetHeader(
    title: String,
    onClose: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(28.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                symbol = MaterialSymbols.CurrencyBitcoin,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.bitcoinColor,
                modifier = Modifier.size(22.dp),
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier =
                Modifier
                    .weight(1f)
                    .padding(start = 8.dp),
        )
        IconButton(onClick = onClose) {
            Icon(
                symbol = MaterialSymbols.Close,
                contentDescription = stringRes(Res.string.onchain_send_close),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RecipientSection(
    accountViewModel: AccountViewModel,
    recipientPubKey: HexKey?,
    userSuggestions: UserSuggestionState,
    selectedUser: User?,
    onSelectUser: (User) -> Unit,
    onClearUser: () -> Unit,
    searchInput: String,
    onSearchChange: (String) -> Unit,
    focusOnStart: Boolean = false,
) {
    SectionLabel(stringRes(Res.string.onchain_send_to))

    if (recipientPubKey != null) {
        // In the field's shape and fill, so the fixed recipient reads as the field's answer.
        Surface(
            shape = FormFieldShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                UserPicture(
                    userHex = recipientPubKey,
                    size = 32.dp,
                    accountViewModel = accountViewModel,
                    nav = EmptyNav(),
                )
                Text(
                    text = stringRes(Res.string.onchain_send_post_author),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
        }
        return
    }

    if (selectedUser != null) {
        SelectedRecipientChip(selectedUser, accountViewModel, onClearUser)
        return
    }

    var qrScanning by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    if (focusOnStart) {
        LaunchedEffect(Unit) { focusRequester.requestFocus() }
    }

    // Tight column: no extra parent spacing between the field and its
    // suggestion dropdown — the dropdown sits flush under the field.
    // The section label above says "To", so the field carries a search icon instead of a label.
    OnchainTextField(
        value = searchInput,
        onValueChange = onSearchChange,
        modifier = Modifier.focusRequester(focusRequester),
        placeholder = stringRes(Res.string.onchain_send_recipient_placeholder),
        leadingIcon = MaterialSymbols.Search,
        isError =
            searchInput.isNotBlank() &&
                searchInput.length > 50 &&
                !looksLikeBitcoinAddressStart(searchInput) &&
                decodePublicKeyAsHexOrNull(searchInput.trim()) == null,
        trailingIcon = {
            IconButton(onClick = { qrScanning = true }) {
                Icon(
                    painter = painterRes(Res.drawable.ic_qrcode, 3),
                    contentDescription = stringRes(id = Res.string.accessibility_scan_qr_code),
                    tint = MaterialTheme.colorScheme.bitcoinColor,
                )
            }
        },
    )

    if (qrScanning) {
        SimpleQrCodeScanner {
            qrScanning = false
            if (!it.isNullOrEmpty()) {
                // Profile QRs usually carry the nostr: URI prefix; the
                // resolver wants the bare npub / NIP-05.
                onSearchChange(it.removePrefix("nostr:"))
            }
        }
    }

    // Inline Namecoin lookup feedback. Local-cache suggestions can race
    // ahead of the on-chain resolution (especially when the user has
    // resolved a sibling `user@<host>.bit` earlier in the session and the
    // current query is the bare host), so we surface the in-flight state +
    // the eventual on-chain match in its own row, distinct from the
    // generic dropdown. Failures are surfaced here too.
    NamecoinResolutionRow(
        searchInput = searchInput,
        accountViewModel = accountViewModel,
        onUserResolved = onSelectUser,
    )

    if (searchInput.length > 2) {
        ShowUserSuggestionList(
            userSuggestions = userSuggestions,
            onSelect = onSelectUser,
            accountViewModel = accountViewModel,
            modifier = Modifier.heightIn(0.dp, 220.dp),
        )
    }
}

/** Everything the zap preview reads, so a change to any of it computes a new one. */
private data class ZapPreviewInput(
    val recipients: List<Pair<HexKey, Long>>,
    val feeRate: Double?,
    val utxos: List<Utxo>?,
)

/**
 * True for the start of a long Bitcoin destination (bech32 `bc1`/`tb1`, silent payment `sp1`/`tsp1`,
 * or a `bitcoin:` link) that isn't complete yet. A complete one moves the sheet to Withdraw, so this
 * only keeps the field from turning red while one is typed. Legacy addresses never pass the 50
 * characters the error waits for.
 */
private fun looksLikeBitcoinAddressStart(input: String): Boolean {
    val trimmed = input.trim()
    return BITCOIN_DESTINATION_PREFIXES.any { trimmed.startsWith(it, ignoreCase = true) }
}

private val BITCOIN_DESTINATION_PREFIXES = listOf("bc1", "tb1", "sp1", "tsp1", "bitcoin:")

@Composable
private fun SelectedRecipientChip(
    user: User,
    accountViewModel: AccountViewModel,
    onClear: () -> Unit,
) {
    Surface(
        shape = FormFieldShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UserPicture(
                userHex = user.pubkeyHex,
                size = 36.dp,
                accountViewModel = accountViewModel,
                nav = EmptyNav(),
            )
            Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                Text(
                    text = user.toBestDisplayName(),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = user.pubkeyDisplayHex(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onClear) {
                Icon(
                    symbol = MaterialSymbols.Close,
                    contentDescription = stringRes(Res.string.onchain_send_change_recipient),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AmountSection(
    amountInput: String,
    onAmountChange: (String) -> Unit,
    presetAmounts: List<Long>,
    belowMinimum: Boolean,
    availableSats: Long?,
    sendMax: Boolean,
    onMax: () -> Unit,
    pendingSats: Long,
    insufficientMaxSats: Long?,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) { SectionLabel(stringRes(Res.string.onchain_send_amount)) }
        if (availableSats != null) {
            Text(
                text = stringRes(Res.string.wallet_onchain_send_available, formatGrouped(availableSats)),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
    }

    if (presetAmounts.isNotEmpty()) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            presetAmounts.forEach { amount ->
                SuggestionChip(
                    onClick = { onAmountChange(amount.toString()) },
                    label = { Text("⚡ ${showAmount(BigDecimal(amount))}") },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
    }

    val error =
        when {
            belowMinimum -> stringRes(Res.string.onchain_send_min_warning, formatGrouped(MIN_ONCHAIN_ZAP_SATS))
            insufficientMaxSats != null -> stringRes(Res.string.wallet_onchain_send_insufficient, formatGrouped(insufficientMaxSats))
            else -> null
        }

    OnchainTextField(
        value = amountInput,
        onValueChange = { onAmountChange(it.filter(Char::isDigit).take(16)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        placeholder = "0",
        suffix = stringRes(Res.string.onchain_send_sats_suffix),
        textStyle = MaterialTheme.typography.titleMedium,
        trailingIcon = {
            TextButton(
                onClick = onMax,
                enabled = !sendMax && availableSats != null && availableSats > 0,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FeeSection(
    feeTier: FeeTier,
    onFeeTierChange: (FeeTier) -> Unit,
    fees: FeeEstimates?,
) {
    SectionLabel(stringRes(Res.string.onchain_send_priority))

    // Three equal segments on one row, at every width: a wrapping row of chips left "Fast" alone
    // on a second line on a phone. Name, time and rate each get their own line so they fit a third.
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FeeTier.entries.forEach { tier ->
            FeeTierSegment(
                tier = tier,
                rate = fees?.rateFor(tier),
                selected = feeTier == tier,
                onClick = { onFeeTierChange(tier) },
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
    }

    if (fees == null) {
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringRes(Res.string.onchain_send_loading_fees),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FeeTierSegment(
    tier: FeeTier,
    rate: Double?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val orange = MaterialTheme.colorScheme.bitcoinColor
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) orange.copy(alpha = 0.14f) else Color.Transparent,
        border =
            BorderStroke(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) orange else MaterialTheme.colorScheme.outlineVariant,
            ),
        modifier =
            modifier
                .clip(RoundedCornerShape(12.dp))
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = stringRes(tier.labelRes),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) orange else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            Text(
                text = stringRes(tier.etaLabelRes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Text(
                text = if (rate != null) stringRes(Res.string.onchain_send_fee_rate, formatRate(rate)) else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 6.dp),
    )
}

/** The form kit's tonal field colors with the on-chain rail's orange focus ring and cursor. */
@Composable
internal fun onchainFormFieldColors(): TextFieldColors {
    val orange = MaterialTheme.colorScheme.bitcoinColor
    return formFieldColors().copy(
        focusedIndicatorColor = orange,
        cursorColor = orange,
        focusedLeadingIconColor = orange,
    )
}

/**
 * A single-line field of the on-chain sheets: the form kit's look ([FormFieldShape], tonal fill,
 * no border until focus) with the rail's orange ring. [error] shows under it as a red line.
 */
@Composable
internal fun OnchainTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    leadingIcon: MaterialSymbol? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    suffix: String? = null,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    error: String? = null,
    isError: Boolean = error != null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        placeholder = placeholder?.let { { Text(it, style = textStyle) } },
        leadingIcon = leadingIcon?.let { { Icon(it, contentDescription = null, modifier = Modifier.size(20.dp)) } },
        trailingIcon = trailingIcon,
        suffix = suffix?.let { { Text(it, style = textStyle, color = MaterialTheme.colorScheme.grayText) } },
        supportingText = error?.let { message -> { Text(message) } },
        textStyle = textStyle,
        isError = isError,
        singleLine = true,
        shape = FormFieldShape,
        colors = onchainFormFieldColors(),
        keyboardOptions = keyboardOptions,
    )
}

@Composable
private fun SendButton(
    enabled: Boolean,
    amountSats: Long?,
    splitWays: Int,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Icon(
            symbol = MaterialSymbols.CurrencyBitcoin,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.size(8.dp))
        val sats = if (amountSats != null && amountSats > 0) formatGrouped(amountSats) else null
        Text(
            text =
                when {
                    sats != null && splitWays > 1 -> {
                        pluralStringRes(Res.plurals.onchain_send_button_amount_split, splitWays, sats, splitWays)
                    }

                    sats != null -> {
                        stringRes(Res.string.onchain_send_button_amount, sats)
                    }

                    else -> {
                        stringRes(Res.string.send)
                    }
                },
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun SplitsRecipientSection(
    splits: List<Pair<HexKey, Double>>,
    previewShares: List<OnchainZapShare>?,
    skippedLnSplits: List<ZapSplitSetupLnAddress>,
    onDisable: () -> Unit,
    accountViewModel: AccountViewModel,
) {
    SectionLabel(pluralStringRes(Res.plurals.onchain_send_splits_label, splits.size, splits.size))

    val totalWeight = splits.sumOf { it.second }
    // Index the preview by pubkey once — the splits list scan would otherwise
    // be O(N²) for the per-row sat amount lookup.
    val previewByPubKey =
        remember(previewShares) {
            previewShares?.associateBy { it.recipientPubKey }
        }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            splits.forEach { (pubKey, weight) ->
                val share = previewByPubKey?.get(pubKey)
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    UserPicture(
                        userHex = pubKey,
                        size = 28.dp,
                        accountViewModel = accountViewModel,
                        nav = EmptyNav(),
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        text = formatWeight(weight, totalWeight),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (share != null) {
                        val belowDust = share.sats < OnchainZapBuilder.DUST_THRESHOLD_SATS
                        Text(
                            text = stringRes(Res.string.reload_mint_sats_amount, formatGrouped(share.sats)),
                            style = MaterialTheme.typography.bodySmall,
                            color =
                                if (belowDust) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }

    if (skippedLnSplits.isNotEmpty()) {
        Spacer(Modifier.height(6.dp))
        val skipped = skippedLnSplits.size
        Text(
            text = pluralStringRes(Res.plurals.onchain_send_splits_skipped, skipped, skipped),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    Spacer(Modifier.height(4.dp))
    TextButton(onClick = onDisable) {
        Text(stringRes(Res.string.onchain_send_dont_split))
    }
}

private fun formatWeight(
    weight: Double,
    totalWeight: Double,
): String {
    val pct = (weight / totalWeight) * 100.0
    return if (pct >= 99.95) {
        "100%"
    } else {
        // Round to a tenth of a percent. Drop the trailing ".0" so whole
        // percentages render as "50%" instead of "50.0%".
        val tenths = (pct * 10).toLong()
        if (tenths % 10 == 0L) "${tenths / 10}%" else "${tenths / 10}.${tenths % 10}%"
    }
}

@Composable
internal fun DoneButton(
    label: String,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Text(label, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun SendingState() {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(36.dp),
            color = MaterialTheme.colorScheme.bitcoinColor,
        )
        Text(
            text = stringRes(Res.string.onchain_send_sending),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun SuccessBody(
    result: OnchainZapSendResult.Success,
    title: String = stringRes(Res.string.onchain_send_success),
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                symbol = MaterialSymbols.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.bitcoinColor,
                modifier = Modifier.size(28.dp),
            )
            Spacer(Modifier.size(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        ResultRow(stringRes(Res.string.onchain_send_result_transaction), result.txid)
        ResultRow(
            stringRes(Res.string.onchain_send_result_fee),
            stringRes(Res.string.onchain_send_sats_amount, formatGrouped(result.feeSats)),
        )
        if (result.changeSats > 0) {
            ResultRow(
                stringRes(Res.string.onchain_send_result_change),
                stringRes(Res.string.onchain_send_sats_amount, formatGrouped(result.changeSats)),
            )
        }
    }
}

@Composable
internal fun FailureBody(result: OnchainZapSendResult.Failure) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = result.userMessageText(),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.error,
        )
        result.technicalDetail()?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        result.broadcastTxid?.let {
            Text(
                text = stringRes(Res.string.onchain_send_broadcast_no_receipt, it),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = stringRes(Res.string.onchain_send_failed_at, stringRes(result.stage.labelRes())),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun ResultRow(
    label: String,
    value: String,
) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal fun formatRate(rate: Double): String = if (rate == rate.toLong().toDouble()) rate.toLong().toString() else ((rate * 10).toLong() / 10.0).toString()
