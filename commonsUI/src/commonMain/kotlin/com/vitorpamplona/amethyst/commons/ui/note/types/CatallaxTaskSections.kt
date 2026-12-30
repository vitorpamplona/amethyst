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
package com.vitorpamplona.amethyst.commons.ui.note.types

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.catallax.actions.CatallaxTaskActions
import com.vitorpamplona.amethyst.commons.catallax.state.CatallaxBidOnTask
import com.vitorpamplona.amethyst.commons.catallax.state.CatallaxTaskState
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.navigation.routeFor
import com.vitorpamplona.amethyst.commons.model.navigation.routes.routeFor
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.bounty_label
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.catallax_action_assign
import com.vitorpamplona.amethyst.commons.resources.catallax_action_bid
import com.vitorpamplona.amethyst.commons.resources.catallax_action_cancel
import com.vitorpamplona.amethyst.commons.resources.catallax_action_conclude
import com.vitorpamplona.amethyst.commons.resources.catallax_action_contribute
import com.vitorpamplona.amethyst.commons.resources.catallax_action_edit
import com.vitorpamplona.amethyst.commons.resources.catallax_action_failed
import com.vitorpamplona.amethyst.commons.resources.catallax_action_fund
import com.vitorpamplona.amethyst.commons.resources.catallax_action_mark_submitted
import com.vitorpamplona.amethyst.commons.resources.catallax_action_pay_worker
import com.vitorpamplona.amethyst.commons.resources.catallax_action_record_funding
import com.vitorpamplona.amethyst.commons.resources.catallax_action_refund
import com.vitorpamplona.amethyst.commons.resources.catallax_action_unassign
import com.vitorpamplona.amethyst.commons.resources.catallax_bid_eta_line
import com.vitorpamplona.amethyst.commons.resources.catallax_bids_count
import com.vitorpamplona.amethyst.commons.resources.catallax_bids_more
import com.vitorpamplona.amethyst.commons.resources.catallax_cancel_body
import com.vitorpamplona.amethyst.commons.resources.catallax_cancel_title
import com.vitorpamplona.amethyst.commons.resources.catallax_conclusion_worker
import com.vitorpamplona.amethyst.commons.resources.catallax_pay_body
import com.vitorpamplona.amethyst.commons.resources.catallax_pay_title
import com.vitorpamplona.amethyst.commons.resources.confirm
import com.vitorpamplona.amethyst.commons.resources.error_dialog_zap_error
import com.vitorpamplona.amethyst.commons.resources.login_with_a_private_key_to_be_able_to_sign_events
import com.vitorpamplona.amethyst.commons.resources.no_wallet_found
import com.vitorpamplona.amethyst.commons.resources.read_only_user
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.ClickableUserPicture
import com.vitorpamplona.amethyst.commons.ui.note.DateTimeStyle
import com.vitorpamplona.amethyst.commons.ui.note.LoadUser
import com.vitorpamplona.amethyst.commons.ui.note.UsernameDisplay
import com.vitorpamplona.amethyst.commons.ui.note.ZapCustomDialog
import com.vitorpamplona.amethyst.commons.ui.note.formatDateTime
import com.vitorpamplona.amethyst.commons.ui.note.payViaIntentOrManualSplit
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.goodStatusText
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.ui.wallet.rememberWalletAppLauncher
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.catallax.arbiter.CatallaxArbiterEvent
import com.vitorpamplona.quartz.catallax.task.CatallaxTaskEvent
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxFundingType
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxTaskStatus
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import org.jetbrains.compose.resources.StringResource

/** How many bids a card lists before it folds the rest into a count. */
private const val BIDS_SHOWN = 3

/**
 * The bids, cheapest first: what a patron compares. Each shows the bidder, their price against the
 * reward, when they deliver and their pitch, with Assign for the patron.
 */
@Composable
internal fun CatallaxBids(
    task: CatallaxTaskEvent,
    state: CatallaxTaskState,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    if (state.bids.isEmpty()) return

    val isPatron = accountViewModel.isLoggedUser(task.patronKey())
    val canAssign = isPatron && state.isOpen && state.status != CatallaxTaskStatus.SUBMITTED
    val sorted = remember(state.bids) { state.bids.sortedBy { it.bid.amountInSats() ?: Long.MAX_VALUE } }
    val reward = task.amountInSats()

    Spacer(Modifier.height(10.dp))
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = pluralStringRes(Res.plurals.catallax_bids_count, state.bids.size, state.bids.size),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
        sorted.take(BIDS_SHOWN).forEach { bid ->
            CatallaxBidRow(task, bid, reward, canAssign && task.worker()?.pubKey != bid.bidder, task.worker()?.pubKey == bid.bidder, accountViewModel, nav)
        }
        if (sorted.size > BIDS_SHOWN) {
            val more = sorted.size - BIDS_SHOWN
            Text(
                text = pluralStringRes(Res.plurals.catallax_bids_more, more, more),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun CatallaxBidRow(
    task: CatallaxTaskEvent,
    bid: CatallaxBidOnTask,
    reward: Long?,
    canAssign: Boolean,
    isWorker: Boolean,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LoadUser(bid.bidder) { user ->
            if (user != null) {
                ClickableUserPicture(baseUser = user, size = 32.dp, accountViewModel = accountViewModel, onClick = { nav.nav(routeFor(it)) })
            }
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LoadUser(bid.bidder) { user -> if (user != null) UsernameDisplay(baseUser = user, accountViewModel = accountViewModel) }
                if (isWorker) CatallaxPill(stringRes(Res.string.catallax_conclusion_worker), MaterialSymbols.Person, MaterialTheme.colorScheme.tertiary)
            }
            val sats = bid.bid.amountInSats()
            val eta = bid.bid.eta
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                sats?.let {
                    // Under the reward is worth seeing at a glance: it is what a patron compares.
                    val under = reward != null && it < reward
                    Text(
                        text = satsText(it),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (under) MaterialTheme.colorScheme.goodStatusText else MaterialTheme.colorScheme.onSurface,
                    )
                }
                eta?.let {
                    Text(
                        text = stringRes(Res.string.catallax_bid_eta_line, formatDateTime(it * 1000, DateTimeStyle.MEDIUM, DateTimeStyle.NONE)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.grayText,
                    )
                }
            }
            if (bid.message.isNotBlank()) {
                Text(text = bid.message, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (canAssign) {
            FilledTonalButton(onClick = { runAction(accountViewModel) { CatallaxTaskActions.assignWorker(accountViewModel.account, task, bid.bidder) } }) {
                Text(stringRes(Res.string.catallax_action_assign), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

private class CatallaxAction(
    val label: StringResource,
    val icon: MaterialSymbol,
    val onClick: () -> Unit,
)

/** A payment the user confirms before it leaves their wallet: [sats] to [to], as a zap on the task. */
private class CatallaxPayment(
    val sats: Long,
    val to: HexKey,
)

/**
 * The moves the user's role allows, with the next step in front, as the Catallax apps split them:
 * the patron funds the escrow, assigns a bidder and can cancel a task nobody works on; the worker
 * marks the work submitted; the arbiter records the funding, pays the worker or refunds the patron
 * from the escrow, and concludes. Anyone else bids, or chips in on a crowdfunded task. The rest
 * sit beside the first as text buttons, so a card never shows a wall of equal buttons.
 *
 * Payments are zaps on the task that pay someone other than its zap split (`payTo`), so every
 * receipt names the task, and the conclusion form finds them without pasting.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CatallaxTaskActionRow(
    state: CatallaxTaskState,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val task = state.task
    val me = accountViewModel.account.signer.pubKey
    val role = CatallaxTaskActions.roleOf(me, task)
    val address = task.patronAddress()
    val arbiter = task.arbiter()?.pubKey
    val worker = task.worker()?.pubKey
    val amount = task.amountInSats()?.takeIf { it > 0 }
    // The patron judges a task without an arbiter, and pays its worker straight.
    val judges = role == CatallaxTaskActions.Role.ARBITER || (role == CatallaxTaskActions.Role.PATRON && (arbiter == null || arbiter == me))
    val crowdfunded = task.fundingType() == CatallaxFundingType.CROWDFUNDING || task.zapGoalId() != null
    val early = state.status == null || state.status == CatallaxTaskStatus.PROPOSED || state.status == CatallaxTaskStatus.OPEN
    val service = remember(task.arbiterService()) { task.arbiterService()?.let { LocalCache.getAddressableNoteIfExists(Address(it.kind, it.pubKeyHex, it.dTag))?.event as? CatallaxArbiterEvent } }
    val payout = amount?.let { sats -> sats - (service?.feeInSats(sats) ?: 0) }

    var confirmPayment by remember { mutableStateOf<CatallaxPayment?>(null) }
    var confirmCancel by remember { mutableStateOf(false) }
    var contribute by remember { mutableStateOf(false) }

    val actions = ArrayList<CatallaxAction>()
    if (state.isOpen) {
        // Funding: the patron pays the arbiter what is left to escrow, or anyone chips in on a goal.
        if (crowdfunded && role != CatallaxTaskActions.Role.ARBITER) {
            actions.add(CatallaxAction(Res.string.catallax_action_contribute, MaterialSymbols.Bolt) { guarded(accountViewModel) { contribute = true } })
        } else if (role == CatallaxTaskActions.Role.PATRON && arbiter != null && arbiter != me && amount != null && early && state.fundedSats < amount) {
            actions.add(CatallaxAction(Res.string.catallax_action_fund, MaterialSymbols.Bolt) { guarded(accountViewModel) { confirmPayment = CatallaxPayment(amount - state.fundedSats, arbiter) } })
        }
        if ((role == CatallaxTaskActions.Role.PATRON || role == CatallaxTaskActions.Role.ARBITER) && state.uncitedFundingReceiptIds.isNotEmpty()) {
            actions.add(
                CatallaxAction(Res.string.catallax_action_record_funding, MaterialSymbols.Lock) {
                    runAction(accountViewModel) { CatallaxTaskActions.recordFunding(accountViewModel.account, task, state.uncitedFundingReceiptIds) }
                },
            )
        }
        if (role == CatallaxTaskActions.Role.WORKER && state.status == CatallaxTaskStatus.IN_PROGRESS) {
            actions.add(
                CatallaxAction(Res.string.catallax_action_mark_submitted, MaterialSymbols.Done) {
                    runAction(accountViewModel) { CatallaxTaskActions.markStatus(accountViewModel.account, task, CatallaxTaskStatus.SUBMITTED) }
                },
            )
        }
        // The judge pays out from the escrow before concluding; the conclusion cites the receipt.
        if (judges && worker != null && payout != null && state.payouts.none { it.to == worker }) {
            actions.add(CatallaxAction(Res.string.catallax_action_pay_worker, MaterialSymbols.AccountBalanceWallet) { guarded(accountViewModel) { confirmPayment = CatallaxPayment(payout, worker) } })
        }
        if (judges) {
            actions.add(CatallaxAction(Res.string.catallax_action_conclude, MaterialSymbols.Gavel) { guarded(accountViewModel) { nav.nav(Route.CatallaxConclude(address)) } })
        }
        if (role == CatallaxTaskActions.Role.ARBITER && payout != null && state.fundedSats > 0 && state.payouts.none { it.to == task.patronKey() }) {
            val patron = task.patronKey()
            actions.add(CatallaxAction(Res.string.catallax_action_refund, MaterialSymbols.AccountBalanceWallet) { guarded(accountViewModel) { confirmPayment = CatallaxPayment(minOf(payout, state.fundedSats), patron) } })
        }
        if (role == CatallaxTaskActions.Role.NONE && worker == null) {
            actions.add(CatallaxAction(Res.string.catallax_action_bid, MaterialSymbols.Work) { guarded(accountViewModel) { nav.nav(Route.CatallaxBid(address)) } })
        }
    }
    if (role == CatallaxTaskActions.Role.PATRON) {
        actions.add(CatallaxAction(Res.string.catallax_action_edit, MaterialSymbols.Edit) { guarded(accountViewModel) { nav.nav(Route.EditCatallaxTask(address)) } })
        if (state.isOpen && worker == null && early) {
            actions.add(CatallaxAction(Res.string.catallax_action_cancel, MaterialSymbols.Close) { guarded(accountViewModel) { confirmCancel = true } })
        }
    }
    if ((role == CatallaxTaskActions.Role.PATRON || role == CatallaxTaskActions.Role.ARBITER) && state.isOpen && worker != null) {
        actions.add(
            CatallaxAction(Res.string.catallax_action_unassign, MaterialSymbols.PersonRemove) {
                runAction(accountViewModel) { CatallaxTaskActions.unassignWorker(accountViewModel.account, task) }
            },
        )
    }

    confirmPayment?.let { payment ->
        CatallaxPaymentDialog(payment, state, accountViewModel, nav, onDismiss = { confirmPayment = null })
    }
    if (confirmCancel) {
        AlertDialog(
            onDismissRequest = { confirmCancel = false },
            title = { Text(stringRes(Res.string.catallax_cancel_title)) },
            text = { Text(stringRes(Res.string.catallax_cancel_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmCancel = false
                    runAction(accountViewModel) { CatallaxTaskActions.cancel(accountViewModel.account, task) }
                }) { Text(stringRes(Res.string.catallax_action_cancel)) }
            },
            dismissButton = { TextButton(onClick = { confirmCancel = false }) { Text(stringRes(Res.string.cancel)) } },
        )
    }
    if (contribute) {
        val goalId = task.zapGoalId()
        val goalNote = remember(goalId) { goalId?.let { LocalCache.getOrCreateNote(it) } }
        val walletLauncher = rememberWalletAppLauncher()
        val noWallet = stringRes(Res.string.no_wallet_found)
        ZapCustomDialog(
            onZapStarts = {},
            onClose = { contribute = false },
            onError = { _, message, user -> accountViewModel.toastManager.toast(Res.string.error_dialog_zap_error, message, user) },
            onProgress = {},
            onPayViaIntent = { payViaIntentOrManualSplit(it, walletLauncher, noWallet, accountViewModel, nav, onPaymentError = {}) },
            accountViewModel = accountViewModel,
            // The goal's zaps count toward it and go to the arbiter; a task without a goal funds itself.
            baseNote = goalNote ?: state.home,
        )
    }

    if (actions.isEmpty()) return

    Spacer(Modifier.height(10.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        actions.forEachIndexed { index, action ->
            if (index == 0) {
                Button(onClick = action.onClick) { ActionContent(action) }
            } else {
                TextButton(onClick = action.onClick) { ActionContent(action) }
            }
        }
    }
}

/** Asks before [payment] leaves the wallet, then zaps the task paying its recipient. */
@Composable
private fun CatallaxPaymentDialog(
    payment: CatallaxPayment,
    state: CatallaxTaskState,
    accountViewModel: AccountViewModel,
    nav: INav,
    onDismiss: () -> Unit,
) {
    val walletLauncher = rememberWalletAppLauncher()
    val noWallet = stringRes(Res.string.no_wallet_found)
    val recipient = remember(payment.to) { LocalCache.getOrCreateUser(payment.to) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringRes(Res.string.catallax_pay_title, satsText(payment.sats))) },
        text = { Text(stringRes(Res.string.catallax_pay_body, recipient.toBestDisplayName())) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                accountViewModel.zap(
                    note = state.home,
                    amountInMillisats = payment.sats * 1000,
                    pollOption = null,
                    message = "",
                    onError = { _, message, user -> accountViewModel.toastManager.toast(Res.string.error_dialog_zap_error, message, user) },
                    onProgress = {},
                    onPayViaIntent = { payViaIntentOrManualSplit(it, walletLauncher, noWallet, accountViewModel, nav, onPaymentError = {}) },
                    payTo = recipient,
                )
            }) { Text(stringRes(Res.string.confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringRes(Res.string.cancel)) } },
    )
}

@Composable
private fun ActionContent(action: CatallaxAction) {
    Icon(symbol = action.icon, contentDescription = null, modifier = Modifier.size(16.dp))
    Spacer(Modifier.size(6.dp))
    Text(stringRes(action.label), style = MaterialTheme.typography.labelLarge)
}

/** A secondary action on a Catallax card. */
@Composable
internal fun CatallaxActionButton(
    label: StringResource,
    icon: MaterialSymbol,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    val action = CatallaxAction(label, icon, onClick)
    if (primary) {
        Button(onClick = onClick) { ActionContent(action) }
    } else {
        TextButton(onClick = onClick) { ActionContent(action) }
    }
}

internal fun guarded(
    accountViewModel: AccountViewModel,
    action: () -> Unit,
) {
    if (!accountViewModel.isWriteable()) {
        accountViewModel.toastManager.toast(Res.string.read_only_user, Res.string.login_with_a_private_key_to_be_able_to_sign_events)
    } else {
        action()
    }
}

private fun runAction(
    accountViewModel: AccountViewModel,
    action: suspend () -> Boolean,
) = guarded(accountViewModel) {
    accountViewModel.launchSigner {
        if (!action()) accountViewModel.toastManager.toast(Res.string.bounty_label, Res.string.catallax_action_failed)
    }
}
