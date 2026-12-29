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
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.catallax.state.CatallaxTaskState
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.navigation.routeFor
import com.vitorpamplona.amethyst.commons.model.navigation.routes.routeFor
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteEvent
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.bounty_label
import com.vitorpamplona.amethyst.commons.resources.catallax_conclusion_worker
import com.vitorpamplona.amethyst.commons.resources.catallax_contributions_accepted
import com.vitorpamplona.amethyst.commons.resources.catallax_contributions_rejected
import com.vitorpamplona.amethyst.commons.resources.catallax_paid_out
import com.vitorpamplona.amethyst.commons.resources.catallax_task_arbiter
import com.vitorpamplona.amethyst.commons.resources.catallax_task_rate
import com.vitorpamplona.amethyst.commons.resources.catallax_task_requirements
import com.vitorpamplona.amethyst.commons.ui.components.ClickableUrl
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.ClickableUserPicture
import com.vitorpamplona.amethyst.commons.ui.note.LoadAddressableNote
import com.vitorpamplona.amethyst.commons.ui.note.LoadNote
import com.vitorpamplona.amethyst.commons.ui.note.LoadUser
import com.vitorpamplona.amethyst.commons.ui.note.NoteCompose
import com.vitorpamplona.amethyst.commons.ui.note.UsernameDisplay
import com.vitorpamplona.amethyst.commons.ui.note.elements.DisplayUncitedHashtags
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.DoubleVertSpacer
import com.vitorpamplona.amethyst.commons.ui.theme.goodStatusText
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.ui.theme.replyModifier
import com.vitorpamplona.amethyst.commons.util.showAmount
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.catallax.conclusion.tags.CatallaxResolution
import com.vitorpamplona.quartz.catallax.task.CatallaxTaskEvent
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.nip75ZapGoals.ZapGoalEvent
import com.vitorpamplona.quartz.utils.BigDecimal

/**
 * A Catallax task proposal (kind 33401): what the work is, what it pays, where it stands and who
 * judges it. A task with a NIP-75 goal shows the goal's progress, except as a quote, where the goal
 * card that quotes it already shows it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RenderCatallaxTask(
    baseNote: Note,
    makeItShort: Boolean,
    quotesLeft: Int,
    backgroundColor: MutableState<Color>,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    if (baseNote.event !is CatallaxTaskEvent) return
    // The version that counts, whoever signed it, and everything hanging off the patron's note.
    val state = observeCatallaxTask(baseNote, accountViewModel) ?: return
    val event = state.task

    val title = remember(event) { event.title() ?: event.dTag() }
    val description = remember(event) { event.description() }
    val requirements = remember(event) { event.requirements() }
    val amount = remember(event) { event.amountInSats()?.takeIf { it > 0 } }
    val deadline = remember(event) { event.deadline() }
    // The arbiter is worth naming only when it is someone other than the patron who posted it.
    val arbiter = remember(event) { event.arbiter()?.pubKey?.takeIf { it != event.patronKey() } }
    val worker = remember(event) { event.worker()?.pubKey }
    val goalId = remember(event) { event.zapGoalId() }
    val rate = remember(event) { event.rateInSats()?.takeIf { it > 0 } }
    val targets = remember(event) { event.targets() }
    val url = remember(event) { event.url() }

    val status = state.status ?: event.status()
    val resolution = state.conclusion?.resolution()
    val isOpen = state.isOpen

    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when {
                resolution != null -> CatallaxPill(stringRes(resolution.label()), resolution.icon(), resolution.color())
                status != null -> CatallaxPill(stringRes(status.label()), status.icon(), status.color())
                else -> CatallaxPill(stringRes(Res.string.bounty_label), MaterialSymbols.Work, MaterialTheme.colorScheme.primary)
            }
        }

        Spacer(Modifier.height(8.dp))

        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )

        if (amount != null || deadline != null || rate != null) {
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                when {
                    amount != null -> CatallaxReward(amount)
                    rate != null -> CatallaxReward(rate)
                }
                Spacer(Modifier.weight(1f))
                deadline?.let { CatallaxDeadline(it, isOpen) }
            }
            if (rate != null) {
                Text(
                    text = stringRes(Res.string.catallax_task_rate, showAmount(BigDecimal(rate))),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.grayText,
                )
            }
        }

        if (!makeItShort && status != null && resolution == null) {
            Spacer(Modifier.height(10.dp))
            CatallaxStepper(status)
        }

        description?.let {
            Spacer(Modifier.height(8.dp))
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = if (makeItShort) 3 else 8,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (requirements != null && !makeItShort) {
            Spacer(Modifier.height(8.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f))
                    .padding(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(symbol = MaterialSymbols.Checklist, contentDescription = null, tint = MaterialTheme.colorScheme.grayText, modifier = Modifier.size(14.dp))
                    Text(
                        text = stringRes(Res.string.catallax_task_requirements),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.grayText,
                    )
                }
                Text(text = requirements, style = MaterialTheme.typography.bodyMedium, maxLines = 6, overflow = TextOverflow.Ellipsis)
            }
        }

        // One money bar: the zap goal's when the task has one, else the escrow the zaps filled.
        if (!makeItShort) {
            if (goalId != null) {
                LoadNote(ETag(goalId)) { goalNote ->
                    if (goalNote != null) CatallaxGoalProgress(goalNote, accountViewModel)
                }
            } else if (amount != null && isOpen && (state.fundedSats > 0 || event.zapsFundEscrow())) {
                Spacer(Modifier.height(10.dp))
                CatallaxEscrowBar(state.fundedSats, amount)
            }
        }

        val paidOut = state.payouts.sumOf { it.sats }
        if (paidOut > 0 || state.contributionRulings.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            CatallaxSettlement(paidOut, state)
        }

        if (arbiter != null || worker != null) {
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                arbiter?.let { CatallaxPersonRow(stringRes(Res.string.catallax_task_arbiter), MaterialSymbols.Gavel, it, accountViewModel, nav) }
                worker?.let { CatallaxPersonRow(stringRes(Res.string.catallax_conclusion_worker), MaterialSymbols.Person, it, accountViewModel, nav) }
            }
        }

        if (url != null && !makeItShort) {
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(symbol = MaterialSymbols.Link, contentDescription = null, tint = MaterialTheme.colorScheme.grayText, modifier = Modifier.size(16.dp))
                ClickableUrl(url = url, style = MaterialTheme.typography.bodySmall)
            }
        }

        if (!makeItShort && event.topics().isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            DisplayUncitedHashtags(event = event, accountViewModel = accountViewModel, nav = nav)
        }

        // What a curation campaign asks workers to add to: a Decentralized List or a Brainstorm tag.
        if (!makeItShort && quotesLeft > 0) {
            targets.forEach { CatallaxQuote(it.address, quotesLeft, backgroundColor, accountViewModel, nav) }
        }

        if (!makeItShort) {
            CatallaxBids(event, state, accountViewModel, nav)
            CatallaxTaskActionRow(state, accountViewModel, nav)
        }
    }
}

/**
 * What the escrow paid out, and on a curation campaign how its contributions were judged: the
 * rulings Canvasstr publishes one by one before the campaign closes.
 */
@Composable
private fun CatallaxSettlement(
    paidOutSats: Long,
    state: CatallaxTaskState,
) {
    val accepted = state.contributionRulings.count { it.resolution() == CatallaxResolution.SUCCESSFUL }
    val rejected = state.contributionRulings.size - accepted
    val parts =
        listOfNotNull(
            paidOutSats.takeIf { it > 0 }?.let { stringRes(Res.string.catallax_paid_out, satsText(it)) },
            accepted.takeIf { it > 0 }?.let { pluralStringRes(Res.plurals.catallax_contributions_accepted, it, it) },
            rejected.takeIf { it > 0 }?.let { pluralStringRes(Res.plurals.catallax_contributions_rejected, it, it) },
        )
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(symbol = MaterialSymbols.AccountBalanceWallet, contentDescription = null, tint = MaterialTheme.colorScheme.goodStatusText, modifier = Modifier.size(16.dp))
        Text(text = parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.goodStatusText)
    }
}

/** A person the Catallax event names in a role, with their picture and name. */
@Composable
internal fun CatallaxPersonRow(
    label: String,
    icon: MaterialSymbol,
    pubKeyHex: HexKey,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(symbol = icon, contentDescription = null, tint = MaterialTheme.colorScheme.grayText, modifier = Modifier.size(16.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.grayText,
        )
        LoadUser(pubKeyHex) { user ->
            if (user != null) {
                ClickableUserPicture(baseUser = user, size = 20.dp, accountViewModel = accountViewModel, onClick = { nav.nav(routeFor(it)) })
                UsernameDisplay(baseUser = user, accountViewModel = accountViewModel)
            }
        }
    }
}

/** An event a Catallax event points at by address, quoted under its card. */
@Composable
internal fun CatallaxQuote(
    address: Address,
    quotesLeft: Int,
    backgroundColor: MutableState<Color>,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    LoadAddressableNote(address) { quoted ->
        if (quoted != null) {
            Spacer(modifier = DoubleVertSpacer)
            NoteCompose(
                baseNote = quoted,
                modifier = MaterialTheme.colorScheme.replyModifier,
                isQuotedNote = true,
                unPackReply = ReplyRenderType.NONE,
                makeItShort = true,
                quotesLeft = quotesLeft - 1,
                parentBackgroundColor = backgroundColor,
                accountViewModel = accountViewModel,
                nav = nav,
            )
        }
    }
}

@Composable
private fun CatallaxGoalProgress(
    goalNote: Note,
    accountViewModel: AccountViewModel,
) {
    val goal by observeNoteEvent<ZapGoalEvent>(goalNote, accountViewModel)
    val goalSats = goal?.amount()?.div(1000)?.takeIf { it > 0 } ?: return
    Spacer(Modifier.height(10.dp))
    GoalProgressBar(note = goalNote, goalAmountSats = goalSats, accountViewModel = accountViewModel)
}

@Composable
internal fun CatallaxChip(
    label: String,
    icon: MaterialSymbol,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier =
            Modifier
                .clip(CircleShape)
                .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f), CircleShape)
                .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Icon(symbol = icon, contentDescription = null, tint = MaterialTheme.colorScheme.grayText, modifier = Modifier.size(14.dp))
        Text(text = label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}
