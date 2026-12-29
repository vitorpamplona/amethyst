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
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.navigation.routeFor
import com.vitorpamplona.amethyst.commons.model.navigation.routes.routeFor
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
import com.vitorpamplona.amethyst.commons.resources.catallax_bids_more
import com.vitorpamplona.amethyst.commons.resources.catallax_conclusion_worker
import com.vitorpamplona.amethyst.commons.resources.login_with_a_private_key_to_be_able_to_sign_events
import com.vitorpamplona.amethyst.commons.resources.read_only_user
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.ClickableUserPicture
import com.vitorpamplona.amethyst.commons.ui.note.DateTimeStyle
import com.vitorpamplona.amethyst.commons.ui.note.LoadUser
import com.vitorpamplona.amethyst.commons.ui.note.UsernameDisplay
import com.vitorpamplona.amethyst.commons.ui.note.formatDateTime
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.goodStatusText
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.catallax.task.CatallaxTaskEvent
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxTaskStatus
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

    val isPatron = accountViewModel.isLoggedUser(task.pubKey)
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

/**
 * The moves the user's role allows, with the next step in front: the patron records funding, then
 * marks the work submitted; the arbiter concludes; anyone else bids. The rest sit beside it as
 * text buttons, so a card never shows a wall of equal buttons.
 */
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

    val actions = ArrayList<CatallaxAction>()
    if (isPatron && state.isOpen && state.uncitedFundingReceiptIds.isNotEmpty()) {
        actions.add(
            CatallaxAction(Res.string.catallax_action_record_funding, MaterialSymbols.Lock) {
                runAction(accountViewModel) { CatallaxTaskActions.recordFunding(accountViewModel.account, task, state.uncitedFundingReceiptIds) }
            },
        )
    }
    if (isPatron && state.status == CatallaxTaskStatus.IN_PROGRESS) {
        actions.add(
            CatallaxAction(Res.string.catallax_action_mark_submitted, MaterialSymbols.Done) {
                runAction(accountViewModel) { CatallaxTaskActions.markStatus(accountViewModel.account, task, CatallaxTaskStatus.SUBMITTED) }
            },
        )
    }
    if ((isArbiter || (isPatron && task.arbiter() == null)) && state.conclusion == null) {
        actions.add(CatallaxAction(Res.string.catallax_action_conclude, MaterialSymbols.Gavel) { guarded(accountViewModel) { nav.nav(Route.CatallaxConclude(address)) } })
    }
    if (!isPatron && !isArbiter && state.isOpen && task.worker() == null) {
        actions.add(CatallaxAction(Res.string.catallax_action_bid, MaterialSymbols.Work) { guarded(accountViewModel) { nav.nav(Route.CatallaxBid(address)) } })
    }
    if (isPatron) {
        actions.add(CatallaxAction(Res.string.catallax_action_edit, MaterialSymbols.Edit) { guarded(accountViewModel) { nav.nav(Route.EditCatallaxTask(address)) } })
        if (state.isOpen && task.worker() != null) {
            actions.add(
                CatallaxAction(Res.string.catallax_action_unassign, MaterialSymbols.PersonRemove) {
                    runAction(accountViewModel) { CatallaxTaskActions.unassignWorker(accountViewModel.account, task) }
                },
            )
        }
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
