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
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteReplies
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteZaps
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.bounty_label
import com.vitorpamplona.amethyst.commons.resources.catallax_task_arbiter
import com.vitorpamplona.amethyst.commons.resources.catallax_task_due
import com.vitorpamplona.amethyst.commons.resources.catallax_task_rate
import com.vitorpamplona.amethyst.commons.resources.catallax_task_requirements
import com.vitorpamplona.amethyst.commons.resources.catallax_task_status_concluded
import com.vitorpamplona.amethyst.commons.resources.catallax_task_status_funded
import com.vitorpamplona.amethyst.commons.resources.catallax_task_status_in_progress
import com.vitorpamplona.amethyst.commons.resources.catallax_task_status_open
import com.vitorpamplona.amethyst.commons.resources.catallax_task_status_proposed
import com.vitorpamplona.amethyst.commons.resources.catallax_task_status_submitted
import com.vitorpamplona.amethyst.commons.resources.kind_card_sats
import com.vitorpamplona.amethyst.commons.ui.components.ClickableUrl
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.ClickableUserPicture
import com.vitorpamplona.amethyst.commons.ui.note.DateTimeStyle
import com.vitorpamplona.amethyst.commons.ui.note.LoadAddressableNote
import com.vitorpamplona.amethyst.commons.ui.note.LoadNote
import com.vitorpamplona.amethyst.commons.ui.note.LoadUser
import com.vitorpamplona.amethyst.commons.ui.note.NoteCompose
import com.vitorpamplona.amethyst.commons.ui.note.UsernameDisplay
import com.vitorpamplona.amethyst.commons.ui.note.elements.DisplayUncitedHashtags
import com.vitorpamplona.amethyst.commons.ui.note.formatDateTime
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.BitcoinOrange
import com.vitorpamplona.amethyst.commons.ui.theme.DoubleVertSpacer
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.ui.theme.replyModifier
import com.vitorpamplona.amethyst.commons.util.showAmount
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.catallax.task.CatallaxTaskEvent
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxTaskStatus
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.nip75ZapGoals.ZapGoalEvent
import com.vitorpamplona.quartz.utils.BigDecimal
import org.jetbrains.compose.resources.StringResource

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
    val event = baseNote.event as? CatallaxTaskEvent ?: return

    val title = remember(event) { event.title() ?: event.dTag() }
    val description = remember(event) { event.description() }
    val requirements = remember(event) { event.requirements() }
    val amount = remember(event) { event.amountInSats()?.takeIf { it > 0 } }
    val deadline = remember(event) { event.deadline() }
    val status = remember(event) { event.status() }
    // The arbiter is worth naming only when it is someone other than the patron who posted it.
    val arbiter = remember(event) { event.arbiter()?.pubKey?.takeIf { it != event.pubKey } }
    val goalId = remember(event) { event.zapGoalId() }
    val rate = remember(event) { event.rateInSats()?.takeIf { it > 0 } }
    val targets = remember(event) { event.targets() }
    val url = remember(event) { event.url() }

    // Bids, the conclusion and the zaps that fund the escrow arrive as replies and zaps of the task.
    val replies by observeNoteReplies(baseNote, accountViewModel)
    val zaps by observeNoteZaps(baseNote, accountViewModel)
    val state = remember(event, replies, zaps) { CatallaxTaskState.of(baseNote) }
    val effectiveStatus = state?.status ?: status
    val resolution = state?.conclusion?.resolution()

    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CatallaxChip(stringRes(Res.string.bounty_label), MaterialSymbols.Work)
            if (resolution != null) {
                CatallaxChip(stringRes(resolution.label()), resolution.icon())
            } else {
                effectiveStatus?.let { CatallaxChip(stringRes(it.label()), MaterialSymbols.Flag) }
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

        description?.let {
            Spacer(Modifier.height(4.dp))
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = if (makeItShort) 4 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (requirements != null && !makeItShort) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringRes(Res.string.catallax_task_requirements),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.grayText,
            )
            Text(text = requirements, style = MaterialTheme.typography.bodyMedium)
        }

        if (amount != null || deadline != null) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                amount?.let {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(symbol = MaterialSymbols.Bolt, contentDescription = null, tint = BitcoinOrange, modifier = Modifier.size(18.dp))
                        Text(
                            text = stringRes(Res.string.kind_card_sats, showAmount(BigDecimal(it))),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                deadline?.let {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(symbol = MaterialSymbols.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.grayText, modifier = Modifier.size(16.dp))
                        Text(
                            text = stringRes(Res.string.catallax_task_due, formatDateTime(it * 1000, DateTimeStyle.MEDIUM, DateTimeStyle.NONE)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.grayText,
                        )
                    }
                }
            }
        }

        arbiter?.let {
            Spacer(Modifier.height(8.dp))
            CatallaxPersonRow(stringRes(Res.string.catallax_task_arbiter), MaterialSymbols.Gavel, it, accountViewModel, nav)
        }

        rate?.let {
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringRes(Res.string.catallax_task_rate, showAmount(BigDecimal(it))),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.grayText,
            )
        }

        if (state != null) {
            CatallaxTaskProgress(event, state, makeItShort, accountViewModel, nav)
        }

        if (url != null && !makeItShort) {
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(symbol = MaterialSymbols.Link, contentDescription = null, tint = MaterialTheme.colorScheme.grayText, modifier = Modifier.size(16.dp))
                ClickableUrl(url = url, style = MaterialTheme.typography.bodySmall)
            }
        }

        if (goalId != null && !makeItShort) {
            LoadNote(ETag(goalId)) { goalNote ->
                if (goalNote != null) {
                    CatallaxGoalProgress(goalNote, accountViewModel)
                }
            }
        }

        if (!makeItShort && event.topics().isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            DisplayUncitedHashtags(event = event, accountViewModel = accountViewModel, nav = nav)
        }

        // What a curation campaign asks workers to add to: a Decentralized List or a Brainstorm tag.
        if (!makeItShort && quotesLeft > 0) {
            targets.forEach { CatallaxQuote(it.address, quotesLeft, backgroundColor, accountViewModel, nav) }
        }

        if (!makeItShort && state != null) {
            CatallaxTaskActionRow(event, state, accountViewModel, nav)
        }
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

private fun CatallaxTaskStatus.label(): StringResource =
    when (this) {
        CatallaxTaskStatus.PROPOSED -> Res.string.catallax_task_status_proposed
        CatallaxTaskStatus.FUNDED -> Res.string.catallax_task_status_funded
        CatallaxTaskStatus.IN_PROGRESS -> Res.string.catallax_task_status_in_progress
        CatallaxTaskStatus.SUBMITTED -> Res.string.catallax_task_status_submitted
        CatallaxTaskStatus.CONCLUDED -> Res.string.catallax_task_status_concluded
        CatallaxTaskStatus.OPEN -> Res.string.catallax_task_status_open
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
