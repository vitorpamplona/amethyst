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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.claudecode.ChatItem
import com.vitorpamplona.amethyst.commons.claudecode.ChatRow
import com.vitorpamplona.amethyst.commons.claudecode.NewSince
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.claude_code_new_since
import com.vitorpamplona.amethyst.commons.resources.claude_code_new_since_ago
import com.vitorpamplona.amethyst.commons.resources.claude_code_new_since_asked
import com.vitorpamplona.amethyst.commons.resources.claude_code_new_since_replies
import com.vitorpamplona.amethyst.commons.resources.claude_code_new_since_tool_calls
import com.vitorpamplona.amethyst.commons.ui.note.timeAgoNoDot
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import java.util.concurrent.ConcurrentHashMap

/**
 * Whether a chat's view follows its newest row: it does until the user scrolls up, and again
 * once they are back at the end. Kept per chat while the app runs, so a chat left at its end
 * comes back at its new end, and one left mid-read comes back where it was.
 */
@Stable
internal class ChatFollow {
    var following by mutableStateOf(true)

    companion object {
        private val byChat = ConcurrentHashMap<String, ChatFollow>()

        fun of(chatKey: String): ChatFollow = byChat.getOrPut(chatKey) { ChatFollow() }
    }
}

/** How many rows from the end a follow animates; past it, it jumps (a turn that landed while away). */
private const val ANIMATE_WITHIN = 3

/**
 * Past the last item's top, clamped to the list's end: a tall last row (an error banner, a long
 * reply) shows whole instead of stopping at its first line.
 */
internal const val TO_ITS_END = 100_000

/**
 * Keeps [listState] on the chat's newest row while [follow] says so. [contentKey] changes whenever
 * the end changes (a new row, a streaming reply growing, a turn's status leaving), [itemCount]
 * being the list's own count.
 *
 * Following is a mode, not a distance: the old check (within three rows of the end) let go of a
 * burst of rows, or of everything a turn added while the chat was off screen.
 */
@Composable
internal fun FollowChatEnd(
    listState: LazyListState,
    follow: ChatFollow,
    itemCount: Int,
    contentKey: Any?,
) {
    // The user decides the mode: scrolling up stops following, reaching the end starts it again.
    LaunchedEffect(listState, follow) {
        var previous = listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        snapshotFlow {
            ListPosition(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset, listState.canScrollForward, listState.isScrollInProgress)
        }.collect { now ->
            val position = now.index to now.offset
            when {
                !now.canScrollForward -> follow.following = true

                // Only a scroll moves the view up: rows leaving above it (a loading note) shift
                // its index without one, and a row growing at the end never moves it back.
                now.scrolling && position.isBefore(previous) -> follow.following = false
            }
            previous = position
        }
    }
    LaunchedEffect(itemCount, contentKey) {
        if (itemCount == 0 || !follow.following) return@LaunchedEffect
        val last = itemCount - 1
        val lastVisible =
            listState.layoutInfo.visibleItemsInfo
                .lastOrNull()
                ?.index
        if (lastVisible != null && lastVisible >= last - ANIMATE_WITHIN) {
            listState.animateScrollToItem(last, TO_ITS_END)
        } else {
            listState.scrollToItem(last, TO_ITS_END)
        }
    }
}

private class ListPosition(
    val index: Int,
    val offset: Int,
    val canScrollForward: Boolean,
    val scrolling: Boolean,
) {
    override fun equals(other: Any?) = other is ListPosition && index == other.index && offset == other.offset && canScrollForward == other.canScrollForward && scrolling == other.scrolling

    override fun hashCode() = ((index * 31 + offset) * 31 + canScrollForward.hashCode()) * 31 + scrolling.hashCode()
}

private fun Pair<Int, Int>.isBefore(other: Pair<Int, Int>) = first < other.first || (first == other.first && second < other.second)

/**
 * What arrived in a chat while the user was away ([NewSince]): the divider goes before row
 * [before] of the chat's rows, and says what came in and the question the user had asked.
 */
@Immutable
internal class NewRows(
    val divider: Boolean,
    val before: Int,
    val replies: Int,
    val toolCalls: Int,
    /** The first line of the user's last message before they left. */
    val asked: String?,
    /** That message's row, to go back to it. */
    val askedRow: Int?,
) {
    companion object {
        val NONE = NewRows(false, 0, 0, 0, null, null)

        fun of(
            rows: List<ChatRow>,
            items: List<ChatItem>,
            newSince: NewSince?,
        ): NewRows {
            newSince ?: return NONE
            val before = rows.indexOfFirst { it.newestId > newSince.afterId }
            if (before < 0) return NONE
            var replies = 0
            var toolCalls = 0
            items.forEach { item ->
                if (item.id > newSince.afterId) {
                    if (item is ChatItem.AssistantText) {
                        replies++
                    } else if (item is ChatItem.ToolCall) {
                        toolCalls++
                    }
                }
            }
            val askedRow = (before - 1 downTo 0).firstOrNull { ((rows[it] as? ChatRow.Single)?.item as? ChatItem.UserText)?.text?.isNotBlank() == true }
            val asked =
                askedRow
                    ?.let { ((rows[it] as ChatRow.Single).item as ChatItem.UserText).text }
                    ?.lineSequence()
                    ?.firstOrNull { it.isNotBlank() }
                    ?.trim()
            return NewRows(true, before, replies, toolCalls, asked, askedRow)
        }

        /** The newest item a row shows: a run of calls is new once any call in it is. */
        private val ChatRow.newestId: Long
            get() =
                when (this) {
                    is ChatRow.Single -> item.id
                    is ChatRow.Published -> call.id
                    is ChatRow.ToolGroup -> calls.maxOf { it.id }
                }
    }
}

/**
 * Where the user left the chat: a line across with "New since you left 14m ago" on it, and
 * below, the question they had asked (a link back to it) and what came in since.
 */
@Composable
internal fun NewSinceDivider(
    newSince: NewSince,
    rows: NewRows,
    onAsked: (() -> Unit)?,
) {
    val accent = MaterialTheme.colorScheme.primary
    val away = System.currentTimeMillis() - newSince.leftAt
    val label =
        if (away < 60_000) {
            stringRes(Res.string.claude_code_new_since)
        } else {
            stringRes(Res.string.claude_code_new_since_ago, timeAgoNoDot(newSince.leftAt / 1000))
        }
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HorizontalDivider(Modifier.weight(1f), color = accent.copy(alpha = 0.45f))
            Surface(shape = CircleShape, color = accent.copy(alpha = 0.12f), contentColor = accent) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(MaterialSymbols.Schedule, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                }
            }
            HorizontalDivider(Modifier.weight(1f), color = accent.copy(alpha = 0.45f))
        }
        val counts =
            listOfNotNull(
                rows.replies.takeIf { it > 0 }?.let { pluralStringRes(Res.plurals.claude_code_new_since_replies, it, it) },
                rows.toolCalls.takeIf { it > 0 }?.let { pluralStringRes(Res.plurals.claude_code_new_since_tool_calls, it, it) },
            ).joinToString(" · ")
        if (rows.asked != null || counts.isNotEmpty()) {
            Row(
                Modifier.padding(top = 6.dp, start = 16.dp, end = 16.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val style = MaterialTheme.typography.bodySmall
                val gray = MaterialTheme.colorScheme.grayText
                rows.asked?.let { asked ->
                    Text(
                        stringRes(Res.string.claude_code_new_since_asked, asked),
                        style = style,
                        color = gray,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).then(if (onAsked != null) Modifier.clickable(onClick = onAsked) else Modifier),
                    )
                }
                if (counts.isNotEmpty()) Text((if (rows.asked != null) " · " else "") + counts, style = style, color = gray, maxLines = 1)
            }
        }
    }
}

/** A small floating button over the chat: back to where the user left off, or down to the latest. */
@Composable
internal fun ScrollPill(
    icon: MaterialSymbol,
    label: String,
    highlight: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (highlight) colors.primary else colors.surfaceContainerHighest,
        contentColor = if (highlight) colors.onPrimary else colors.onSurface,
        shadowElevation = 4.dp,
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}
