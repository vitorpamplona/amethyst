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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.catallax.actions.CatallaxTaskActions
import com.vitorpamplona.amethyst.commons.catallax.state.CatallaxBidOnTask
import com.vitorpamplona.amethyst.commons.catallax.state.CatallaxTaskState
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.bounty_label
import com.vitorpamplona.amethyst.commons.resources.catallax_action_assign
import com.vitorpamplona.amethyst.commons.resources.catallax_action_bid
import com.vitorpamplona.amethyst.commons.resources.catallax_action_conclude
import com.vitorpamplona.amethyst.commons.resources.catallax_action_edit
import com.vitorpamplona.amethyst.commons.resources.catallax_action_failed
import com.vitorpamplona.amethyst.commons.resources.catallax_action_mark_submitted
import com.vitorpamplona.amethyst.commons.resources.catallax_action_record_funding
import com.vitorpamplona.amethyst.commons.resources.catallax_action_unassign
import com.vitorpamplona.amethyst.commons.resources.catallax_bid_eta_line
import com.vitorpamplona.amethyst.commons.resources.catallax_bids_count
import com.vitorpamplona.amethyst.commons.resources.catallax_conclusion_worker
import com.vitorpamplona.amethyst.commons.resources.catallax_escrow_funded
import com.vitorpamplona.amethyst.commons.resources.catallax_escrow_hint
import com.vitorpamplona.amethyst.commons.resources.kind_card_sats
import com.vitorpamplona.amethyst.commons.resources.login_with_a_private_key_to_be_able_to_sign_events
import com.vitorpamplona.amethyst.commons.resources.read_only_user
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.DateTimeStyle
import com.vitorpamplona.amethyst.commons.ui.note.formatDateTime
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.BitcoinOrange
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.util.showAmount
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.catallax.task.CatallaxTaskEvent
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxTaskStatus
import com.vitorpamplona.quartz.utils.BigDecimal
import org.jetbrains.compose.resources.StringResource

/** What the replies and zaps say about the task: the escrow, the worker and the bids. */
@Composable
internal fun CatallaxTaskProgress(
    task: CatallaxTaskEvent,
    state: CatallaxTaskState,
    makeItShort: Boolean,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    if (state.fundedSats > 0) {
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(symbol = MaterialSymbols.Lock, contentDescription = null, tint = BitcoinOrange, modifier = Modifier.size(16.dp))
            Text(
                text = stringRes(Res.string.catallax_escrow_funded, showAmount(BigDecimal(state.fundedSats))),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
    } else if (state.isOpen && task.zapsFundEscrow() && !makeItShort) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringRes(Res.string.catallax_escrow_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.grayText,
        )
    }

    task.worker()?.let {
        Spacer(Modifier.height(4.dp))
        CatallaxPersonRow(stringRes(Res.string.catallax_conclusion_worker), MaterialSymbols.Person, it.pubKey, accountViewModel, nav)
    }

    if (makeItShort || state.bids.isEmpty()) return

    val isPatron = accountViewModel.isLoggedUser(task.pubKey)
    val canAssign = isPatron && state.isOpen && state.status != CatallaxTaskStatus.SUBMITTED
    Spacer(Modifier.height(10.dp))
    Text(
        text = pluralStringRes(Res.plurals.catallax_bids_count, state.bids.size, state.bids.size),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.grayText,
    )
    state.bids.forEach { bid ->
        CatallaxBidRow(task, bid, canAssign && task.worker()?.pubKey != bid.bidder, accountViewModel, nav)
    }
}

@Composable
private fun CatallaxBidRow(
    task: CatallaxTaskEvent,
    bid: CatallaxBidOnTask,
    canAssign: Boolean,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                CatallaxPersonRow("", MaterialSymbols.Work, bid.bidder, accountViewModel, nav)
                val sats = bid.bid.amountInSats()
                val eta = bid.bid.eta
                val parts =
                    listOfNotNull(
                        sats?.let { stringRes(Res.string.kind_card_sats, showAmount(BigDecimal(it))) },
                        eta?.let { stringRes(Res.string.catallax_bid_eta_line, formatDateTime(it * 1000, DateTimeStyle.MEDIUM, DateTimeStyle.NONE)) },
                    )
                if (parts.isNotEmpty()) {
                    Text(text = parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                }
            }
            if (canAssign) {
                CatallaxActionButton(Res.string.catallax_action_assign, MaterialSymbols.PersonAdd) {
                    runAction(accountViewModel) { CatallaxTaskActions.assignWorker(accountViewModel.account, task, bid.bidder) }
                }
            }
        }
        if (bid.message.isNotBlank()) {
            Text(text = bid.message, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The moves the user's role allows: the patron edits and moves the task, the arbiter concludes, anyone else bids. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CatallaxTaskActionRow(
    task: CatallaxTaskEvent,
    state: CatallaxTaskState,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val me = accountViewModel.account.signer.pubKey
    val isPatron = me == task.pubKey
    val isArbiter = me == task.arbiter()?.pubKey
    val address = task.address()

    val buttons = ArrayList<@Composable () -> Unit>()
    if (isPatron) {
        buttons.add { CatallaxActionButton(Res.string.catallax_action_edit, MaterialSymbols.Edit) { guarded(accountViewModel) { nav.nav(Route.EditCatallaxTask(address)) } } }
        if (state.isOpen && state.uncitedFundingReceiptIds.isNotEmpty()) {
            buttons.add {
                CatallaxActionButton(Res.string.catallax_action_record_funding, MaterialSymbols.Lock) {
                    runAction(accountViewModel) { CatallaxTaskActions.recordFunding(accountViewModel.account, task, state.uncitedFundingReceiptIds) }
                }
            }
        }
        if (state.status == CatallaxTaskStatus.IN_PROGRESS) {
            buttons.add {
                CatallaxActionButton(Res.string.catallax_action_mark_submitted, MaterialSymbols.Done) {
                    runAction(accountViewModel) { CatallaxTaskActions.markStatus(accountViewModel.account, task, CatallaxTaskStatus.SUBMITTED) }
                }
            }
        }
        if (state.isOpen && task.worker() != null) {
            buttons.add {
                CatallaxActionButton(Res.string.catallax_action_unassign, MaterialSymbols.PersonRemove) {
                    runAction(accountViewModel) { CatallaxTaskActions.unassignWorker(accountViewModel.account, task) }
                }
            }
        }
    }
    if ((isArbiter || (isPatron && task.arbiter() == null)) && state.conclusion == null) {
        buttons.add { CatallaxActionButton(Res.string.catallax_action_conclude, MaterialSymbols.Gavel) { guarded(accountViewModel) { nav.nav(Route.CatallaxConclude(address)) } } }
    }
    if (!isPatron && !isArbiter && state.isOpen && task.worker() == null) {
        buttons.add { CatallaxActionButton(Res.string.catallax_action_bid, MaterialSymbols.Work) { guarded(accountViewModel) { nav.nav(Route.CatallaxBid(address)) } } }
    }
    if (buttons.isEmpty()) return

    Spacer(Modifier.height(10.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        buttons.forEach { it() }
    }
}

@Composable
internal fun CatallaxActionButton(
    label: StringResource,
    icon: MaterialSymbol,
    onClick: () -> Unit,
) {
    OutlinedButton(onClick = onClick) {
        Icon(symbol = icon, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.size(6.dp))
        Text(stringRes(label), style = MaterialTheme.typography.labelLarge)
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
