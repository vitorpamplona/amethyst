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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.feed.types

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.currentMarmotAgentVersion
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.marmot_agent_state_cancelled
import com.vitorpamplona.amethyst.commons.resources.marmot_agent_state_declined
import com.vitorpamplona.amethyst.commons.resources.marmot_agent_state_done
import com.vitorpamplona.amethyst.commons.resources.marmot_agent_state_failed
import com.vitorpamplona.amethyst.commons.resources.marmot_agent_state_running
import com.vitorpamplona.amethyst.commons.resources.marmot_agent_state_waiting
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.marmot.foundation.appEvents.MarmotAgentItem
import com.vitorpamplona.marmot.foundation.appEvents.MarmotAgentVersions
import com.vitorpamplona.marmot.foundation.appEvents.MarmotAppEvent
import org.jetbrains.compose.resources.StringResource

/**
 * A Marmot agent item (kind 1201, `agents-in-chats.md`): its title and state over its plain
 * rendering, from its current version. A version replaces the item in place and is never shown
 * as an edit. An unreadable item (an older shape) shows only its first event's content.
 */
@Composable
fun RenderMarmotAgentItem(
    note: Note,
    canPreview: Boolean,
    innerQuote: Boolean,
    bgColor: MutableState<Color>,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    // Keyed by the note, as observeChatMessageEdit is, so a reused row never shows another item's state.
    val version = remember(note) { mutableStateOf(note.currentMarmotAgentVersion()) }
    LaunchedEffect(note) {
        note
            .flow()
            .edits.stateFlow
            .collect { version.value = note.currentMarmotAgentVersion() }
    }
    val shown = version.value ?: note
    val item =
        remember(shown.event) {
            shown.event?.let {
                if (it.kind == MarmotAppEvent.KIND_EDIT) MarmotAgentVersions.versionItem(it) else MarmotAgentItem.fromFirstEvent(it)
            }
        }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (item != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (item.title.isNotBlank()) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                Text(
                    text = stringRes(item.state.label()),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (item.alerts()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (shown.event?.content?.isNotBlank() == true) {
            RenderRegularTextNote(shown, canPreview, innerQuote, bgColor, accountViewModel, nav)
        }
    }
}

private fun MarmotAgentItem.State.label(): StringResource =
    when (this) {
        MarmotAgentItem.State.RUNNING -> Res.string.marmot_agent_state_running
        MarmotAgentItem.State.WAITING -> Res.string.marmot_agent_state_waiting
        MarmotAgentItem.State.DONE -> Res.string.marmot_agent_state_done
        MarmotAgentItem.State.FAILED -> Res.string.marmot_agent_state_failed
        MarmotAgentItem.State.DECLINED -> Res.string.marmot_agent_state_declined
        MarmotAgentItem.State.CANCELLED -> Res.string.marmot_agent_state_cancelled
    }
