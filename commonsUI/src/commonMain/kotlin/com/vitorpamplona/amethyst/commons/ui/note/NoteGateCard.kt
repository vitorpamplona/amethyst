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
package com.vitorpamplona.amethyst.commons.ui.note

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.NoteHiddenReason
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.nip56Reports.ui.reportTypeLabel
import com.vitorpamplona.amethyst.commons.nip56Reports.ui.reportTypeSymbol
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.close
import com.vitorpamplona.amethyst.commons.resources.content_warning
import com.vitorpamplona.amethyst.commons.resources.looking_for_event_title
import com.vitorpamplona.amethyst.commons.resources.note_gate_deleting
import com.vitorpamplona.amethyst.commons.resources.note_gate_hidden
import com.vitorpamplona.amethyst.commons.resources.note_gate_hidden_hashtag
import com.vitorpamplona.amethyst.commons.resources.note_gate_hidden_word
import com.vitorpamplona.amethyst.commons.resources.note_gate_likely_bot
import com.vitorpamplona.amethyst.commons.resources.note_gate_muted_thread
import com.vitorpamplona.amethyst.commons.resources.note_gate_muted_user
import com.vitorpamplona.amethyst.commons.resources.note_gate_not_found
import com.vitorpamplona.amethyst.commons.resources.note_gate_reported
import com.vitorpamplona.amethyst.commons.resources.note_reported_previews_off
import com.vitorpamplona.amethyst.commons.resources.show_anyway
import com.vitorpamplona.amethyst.commons.resources.spam
import com.vitorpamplona.amethyst.commons.ui.components.ShimmerPlaceholder
import com.vitorpamplona.amethyst.commons.ui.components.visual.GlyphDisc
import com.vitorpamplona.amethyst.commons.ui.components.visual.GlyphLabel
import com.vitorpamplona.amethyst.commons.ui.components.visual.VisualTone
import com.vitorpamplona.amethyst.commons.ui.components.visual.color
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip56Reports.ReportEvent
import com.vitorpamplona.quartz.nip56Reports.ReportType
import kotlinx.coroutines.delay

private val GateShape = RoundedCornerShape(12.dp)
private val ChipShape = RoundedCornerShape(8.dp)

/** How long a note may be missing before its placeholder stops shimmering and says it can't be found. */
private const val NOT_FOUND_AFTER_MS = 6_000L

/**
 * One placeholder for every reason a note is held back: a glyph for the reason, a word or two, the
 * evidence (who reported it, the matched word, the list, the content-warning reasons) and the way
 * past it. Replaces the grey sentences each reason had.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NoteGateCard(
    symbol: MaterialSymbol,
    title: String,
    modifier: Modifier = Modifier,
    tone: VisualTone = VisualTone.NEUTRAL,
    onShow: (() -> Unit)? = null,
    evidence: (@Composable () -> Unit)? = null,
) {
    Box(modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(GateShape)
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f))
                    .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GlyphDisc(symbol = symbol, tone = tone, contentDescription = null, size = 32.dp, solid = false)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = tone.color(),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                evidence?.invoke()
            }
            if (onShow != null) {
                TextButton(onClick = onShow) { Text(stringRes(Res.string.show_anyway), maxLines = 1) }
            }
        }
    }
}

/**
 * A piece of evidence on a [NoteGateCard]: a glyph and the word, list, reason or count that hid the
 * note, cut to [maxLines] (a matched word is often a long spam link, and stays plain text).
 */
@Composable
fun GateEvidenceChip(
    symbol: MaterialSymbol,
    text: String,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
) {
    val color = MaterialTheme.colorScheme.grayText
    Row(
        modifier =
            modifier
                .clip(ChipShape)
                .background(color.copy(alpha = 0.12f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(symbol = symbol, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Up to [max] faces, overlapping, then "+N": who reported or hid the note. */
@Composable
fun GateFaces(
    notes: List<Note>,
    accountViewModel: AccountViewModel,
    nav: INav,
    me: User? = null,
    max: Int = 5,
) {
    val total = notes.size + if (me != null) 1 else 0
    if (total == 0) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((-6).dp)) {
        if (me != null) UserPicture(user = me, size = 22.dp, accountViewModel = accountViewModel, nav = nav)
        notes.take(if (me != null) max - 1 else max).forEach {
            NoteAuthorPicture(baseNote = it, size = 22.dp, accountViewModel = accountViewModel, nav = nav)
        }
        if (total > max) {
            Text(
                text = "+${total - max}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.grayText,
                modifier = Modifier.padding(start = 10.dp),
            )
        }
    }
}

/** The reasons [reports] give for [note], in the order first given, from the reporters' NIP-56 tags. */
fun reportTypesFor(
    note: Note,
    reports: Collection<Note>,
): List<ReportType> {
    val types = LinkedHashSet<ReportType>()
    reports.forEach { report ->
        val event = report.event as? ReportEvent ?: return@forEach
        val onPost = event.reportedPost().filter { it.eventId == note.idHex }
        if (onPost.isNotEmpty()) {
            onPost.forEach { types.add(it.type ?: ReportType.OTHER) }
        } else {
            event.reportedAuthor().forEach { types.add(it.type ?: ReportType.OTHER) }
        }
    }
    return types.toList()
}

/** The reason chips of a report: a glyph and the reason's name for each. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReportReasonChips(
    types: List<ReportType>,
    modifier: Modifier = Modifier,
) {
    if (types.isEmpty()) return
    FlowRow(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        types.forEach { GateEvidenceChip(reportTypeSymbol(it), reportTypeLabel(it)) }
    }
}

/** The glyph of a reason the account hides a note. */
fun NoteHiddenReason?.gateSymbol(): MaterialSymbol =
    when (this) {
        NoteHiddenReason.DELETING -> MaterialSymbols.Delete
        NoteHiddenReason.HIDDEN_AUTHOR -> MaterialSymbols.PersonOff
        NoteHiddenReason.SPAMMER -> MaterialSymbols.Campaign
        NoteHiddenReason.MUTED_THREAD -> MaterialSymbols.NotificationsOff
        NoteHiddenReason.SENSITIVE -> MaterialSymbols.VisibilityOff
        NoteHiddenReason.HIDDEN_HASHTAG -> MaterialSymbols.Tag
        NoteHiddenReason.HIDDEN_WORD -> MaterialSymbols.Block
        NoteHiddenReason.TOO_FAST -> MaterialSymbols.SmartToy
        null -> MaterialSymbols.VisibilityOff
    }

/** The one or two words of a reason the account hides a note. */
@Composable
fun NoteHiddenReason?.gateTitle(): String =
    when (this) {
        NoteHiddenReason.DELETING -> stringRes(Res.string.note_gate_deleting)
        NoteHiddenReason.HIDDEN_AUTHOR -> stringRes(Res.string.note_gate_muted_user)
        NoteHiddenReason.SPAMMER -> stringRes(Res.string.spam)
        NoteHiddenReason.MUTED_THREAD -> stringRes(Res.string.note_gate_muted_thread)
        NoteHiddenReason.SENSITIVE -> stringRes(Res.string.content_warning)
        NoteHiddenReason.HIDDEN_HASHTAG -> stringRes(Res.string.note_gate_hidden_hashtag)
        NoteHiddenReason.HIDDEN_WORD -> stringRes(Res.string.note_gate_hidden_word)
        NoteHiddenReason.TOO_FAST -> stringRes(Res.string.note_gate_likely_bot)
        null -> stringRes(Res.string.note_gate_hidden)
    }

/**
 * A note whose event has not arrived: a compact shimmer while relays are asked, then, after a few
 * seconds with nothing, a cloud that is off and "Not found". The two states used to share one
 * sentence. [shortPreview] keeps it to the glyph alone, for previews a line high.
 */
@Composable
fun MissingNotePlaceholder(
    modifier: Modifier = Modifier,
    shortPreview: Boolean = false,
) {
    var timedOut by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(NOT_FOUND_AFTER_MS)
        timedOut = true
    }
    if (shortPreview) {
        Icon(
            symbol = if (timedOut) MaterialSymbols.CloudOff else MaterialSymbols.CloudSync,
            contentDescription = stringRes(if (timedOut) Res.string.note_gate_not_found else Res.string.looking_for_event_title),
            tint = MaterialTheme.colorScheme.grayText,
            modifier = modifier.padding(8.dp).size(20.dp),
        )
    } else if (timedOut) {
        NoteGateCard(symbol = MaterialSymbols.CloudOff, title = stringRes(Res.string.note_gate_not_found), modifier = modifier)
    } else {
        CompactNoteSkeleton(modifier)
    }
}

/** A note loading: an avatar and two lines of shimmer, about the height of a short note, no media block. */
@Composable
fun CompactNoteSkeleton(modifier: Modifier = Modifier) {
    val loading = stringRes(Res.string.looking_for_event_title)
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp).semantics { contentDescription = loading },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ShimmerPlaceholder(Modifier.size(32.dp).clip(CircleShape))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ShimmerPlaceholder(Modifier.width(120.dp).height(12.dp))
            ShimmerPlaceholder(Modifier.fillMaxWidth().height(12.dp))
            ShimmerPlaceholder(Modifier.fillMaxWidth(0.6f).height(12.dp))
        }
    }
}

/**
 * The flag in the header of a note that was reported but is still shown, with how many reported it.
 * Its link previews are off; a tap shows the reasons, the reporters and that.
 */
@Composable
fun ReportedHeaderMark(
    baseNote: Note,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val mark = LocalReportedMark.current ?: return
    if (mark.noteId != baseNote.idHex) return
    var open by remember { mutableStateOf(false) }
    val title = stringRes(Res.string.note_gate_reported)
    HeaderPill(
        symbol = MaterialSymbols.Flag,
        text = mark.reports.size.toString(),
        contentDescription = title,
        iconTint = VisualTone.WARN.color(),
        onClick = { open = true },
    )
    if (open) {
        val types = remember(baseNote, mark) { reportTypesFor(baseNote, mark.reports) }
        AlertDialog(
            onDismissRequest = { open = false },
            icon = { GlyphDisc(MaterialSymbols.Flag, VisualTone.WARN, contentDescription = null, size = 40.dp, solid = false) },
            title = { Text(title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ReportReasonChips(types)
                    GateFaces(mark.reports.toList(), accountViewModel, nav, max = 8)
                    GlyphLabel(MaterialSymbols.LinkOff, stringRes(Res.string.note_reported_previews_off))
                }
            },
            confirmButton = { TextButton(onClick = { open = false }) { Text(stringRes(Res.string.close)) } },
        )
    }
}
