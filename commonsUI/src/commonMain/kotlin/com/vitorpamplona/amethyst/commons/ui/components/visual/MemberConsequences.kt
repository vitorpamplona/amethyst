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
package com.vitorpamplona.amethyst.commons.ui.components.visual

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.concord_role_editor_title
import com.vitorpamplona.amethyst.commons.resources.visual_consequence_asked_to_leave
import com.vitorpamplona.amethyst.commons.resources.visual_consequence_can_post
import com.vitorpamplona.amethyst.commons.resources.visual_consequence_can_rejoin
import com.vitorpamplona.amethyst.commons.resources.visual_consequence_cannot_undo
import com.vitorpamplona.amethyst.commons.resources.visual_consequence_keeps_history
import com.vitorpamplona.amethyst.commons.resources.visual_consequence_keys_rotate
import com.vitorpamplona.amethyst.commons.resources.visual_consequence_keys_unchanged
import com.vitorpamplona.amethyst.commons.resources.visual_consequence_messages_hidden
import com.vitorpamplona.amethyst.commons.resources.visual_consequence_needs_invite
import com.vitorpamplona.amethyst.commons.resources.visual_consequence_reads_new
import com.vitorpamplona.amethyst.commons.resources.visual_consequence_reversible
import com.vitorpamplona.amethyst.commons.ui.stringRes

/**
 * The effects of acting on a member (kick, ban, remove), one chip each, worded the same in every
 * group kind: Concord, cordn, Marmot, NIP-29 and audio rooms. Struck chips are what the member loses.
 */
object MemberConsequences {
    @Composable
    fun cannotPost() = Consequence(MaterialSymbols.AutoMirrored.Send, stringRes(Res.string.visual_consequence_can_post), VisualTone.BAD, struck = true)

    @Composable
    fun stillReadsNew() = Consequence(MaterialSymbols.Visibility, stringRes(Res.string.visual_consequence_reads_new), VisualTone.WARN)

    @Composable
    fun cannotReadNew() = Consequence(MaterialSymbols.VisibilityOff, stringRes(Res.string.visual_consequence_reads_new), VisualTone.GOOD, struck = true)

    @Composable
    fun keysRotate() = Consequence(MaterialSymbols.Key, stringRes(Res.string.visual_consequence_keys_rotate), VisualTone.ACCENT)

    @Composable
    fun keysUnchanged() = Consequence(MaterialSymbols.Key, stringRes(Res.string.visual_consequence_keys_unchanged), VisualTone.NEUTRAL)

    @Composable
    fun canRejoin() = Consequence(MaterialSymbols.Replay, stringRes(Res.string.visual_consequence_can_rejoin), VisualTone.NEUTRAL)

    @Composable
    fun needsNewInvite() = Consequence(MaterialSymbols.Link, stringRes(Res.string.visual_consequence_needs_invite), VisualTone.NEUTRAL)

    @Composable
    fun messagesHidden() = Consequence(MaterialSymbols.HideSource, stringRes(Res.string.visual_consequence_messages_hidden), VisualTone.WARN)

    @Composable
    fun rolesRemoved() = Consequence(MaterialSymbols.Shield, stringRes(Res.string.concord_role_editor_title), VisualTone.WARN, struck = true)

    @Composable
    fun askedToLeave() = Consequence(MaterialSymbols.AutoMirrored.ExitToApp, stringRes(Res.string.visual_consequence_asked_to_leave), VisualTone.NEUTRAL)

    @Composable
    fun keepsHistory() = Consequence(MaterialSymbols.History, stringRes(Res.string.visual_consequence_keeps_history), VisualTone.NEUTRAL)

    @Composable
    fun reversible() = Consequence(MaterialSymbols.AutoMirrored.Undo, stringRes(Res.string.visual_consequence_reversible), VisualTone.GOOD)

    @Composable
    fun irreversible() = Consequence(MaterialSymbols.Dangerous, stringRes(Res.string.visual_consequence_cannot_undo), VisualTone.BAD)
}

/**
 * The same consequences as bare glyphs, for a menu item's second line: each glyph in its tone,
 * struck through with a line when it is something taken away, and named for screen readers.
 */
@Composable
fun ConsequenceGlyphs(
    items: List<Consequence>,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { item ->
            val color = item.tone.color()
            Icon(
                symbol = item.symbol,
                contentDescription = item.label,
                tint = color,
                modifier =
                    Modifier
                        .size(14.dp)
                        .then(
                            if (item.struck) {
                                Modifier.drawWithContent {
                                    drawContent()
                                    drawLine(color, Offset(0f, size.height), Offset(size.width, 0f), strokeWidth = 1.5.dp.toPx())
                                }
                            } else {
                                Modifier
                            },
                        ),
            )
        }
    }
}

/** Who a member action acts on, for a [ConsequenceDialog]'s subject: their face and name on one line. */
@Composable
fun MemberSubject(
    name: String,
    picture: @Composable () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        picture()
        Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * A confirm dialog that shows what an action does as a [ConsequenceRow] instead of a paragraph.
 * [note] is for the one sentence that must stay a sentence (a privacy or recovery fact); [subject]
 * shows who or what it acts on (a member's face and name).
 */
@Composable
fun ConsequenceDialog(
    title: String,
    consequences: List<Consequence>,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    note: String? = null,
    destructive: Boolean = true,
    subject: (@Composable () -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                subject?.invoke()
                ConsequenceRow(consequences)
                note?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmLabel, color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringRes(Res.string.cancel)) }
        },
    )
}
