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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.rooms.feed

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.archived_chats_tab
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.delete_stranger_chats
import com.vitorpamplona.amethyst.commons.resources.delete_stranger_chats_text
import com.vitorpamplona.amethyst.commons.resources.delete_stranger_chats_title
import com.vitorpamplona.amethyst.commons.resources.known
import com.vitorpamplona.amethyst.commons.resources.mark_all_as_read
import com.vitorpamplona.amethyst.commons.resources.mark_all_known_as_read
import com.vitorpamplona.amethyst.commons.resources.mark_all_new_as_read
import com.vitorpamplona.amethyst.commons.resources.mark_as_read_dialog_title
import com.vitorpamplona.amethyst.commons.resources.more_options
import com.vitorpamplona.amethyst.commons.resources.new_requests
import com.vitorpamplona.amethyst.commons.resources.quick_action_delete
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionDialog
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionRow
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionSection
import com.vitorpamplona.amethyst.commons.ui.components.keyboardTabs
import com.vitorpamplona.amethyst.commons.ui.feeds.ScrollStateKeys
import com.vitorpamplona.amethyst.commons.ui.feeds.WatchLifecycleAndUpdateModel
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.zonedDrawerSwipeIfModal
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.rooms.feed.ChatroomListFeedView
import com.vitorpamplona.amethyst.commons.ui.state.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.Size40dp
import com.vitorpamplona.amethyst.commons.ui.theme.TabRowHeight
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource

@Immutable
class MessagesTabItem(
    val resource: StringResource,
    val scrollStateKey: String,
    val feedContentState: FeedContentState,
)

/**
 * Known, New Requests and, while any Marmot chat is archived, Archived. The archived feed is kept
 * current only while its tab is there.
 */
@Composable
fun rememberMessagesTabs(
    knownFeedContentState: FeedContentState,
    newFeedContentState: FeedContentState,
    accountViewModel: AccountViewModel,
): ImmutableList<MessagesTabItem> {
    val settings by accountViewModel.marmotChatSettingsFlow().collectAsStateWithLifecycle()
    val hasArchived = settings.archived.isNotEmpty()
    val archivedFeed = accountViewModel.feedStates.dmArchived
    if (hasArchived) WatchLifecycleAndUpdateModel(archivedFeed)
    return remember(knownFeedContentState, newFeedContentState, hasArchived) {
        val base =
            persistentListOf(
                MessagesTabItem(Res.string.known, ScrollStateKeys.MESSAGES_KNOWN, knownFeedContentState),
                MessagesTabItem(Res.string.new_requests, ScrollStateKeys.MESSAGES_NEW, newFeedContentState),
            )
        if (hasArchived) base.adding(MessagesTabItem(Res.string.archived_chats_tab, ScrollStateKeys.MESSAGES_ARCHIVED, archivedFeed)) else base
    }
}

@Composable
fun MessagesTabHeader(
    pagerState: PagerState,
    tabs: ImmutableList<MessagesTabItem>,
    onMarkKnownAsRead: () -> Unit,
    onMarkNewAsRead: () -> Unit,
    accountViewModel: AccountViewModel,
) {
    var moreActionsExpanded by remember { mutableStateOf(false) }
    var confirmDeleteStrangers by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()
    // The Archived tab goes away when the last chat is unarchived, maybe while it is the one shown.
    val lastTab = tabs.size - 1
    LaunchedEffect(lastTab) {
        if (pagerState.currentPage > lastTab) pagerState.scrollToPage(lastTab)
    }

    Box(Modifier.fillMaxWidth()) {
        // A primary row draws its indicator under the label only, not across the whole half of the
        // screen, and the unselected tab steps back to the placeholder gray so the selection reads
        // from the text itself instead of from a wide accent bar.
        PrimaryTabRow(
            containerColor = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
            selectedTabIndex = pagerState.currentPage.coerceAtMost(lastTab),
            // A third tab reaches the menu button at the end: keep its label clear of it.
            modifier = if (tabs.size > 2) TabRowHeight.padding(end = Size40dp) else TabRowHeight,
        ) {
            tabs.forEachIndexed { index, tab ->
                Tab(
                    selected = pagerState.currentPage == index,
                    text = { Text(text = stringRes(tab.resource)) },
                    selectedContentColor = MaterialTheme.colorScheme.onBackground,
                    unselectedContentColor = MaterialTheme.colorScheme.placeholderText,
                    onClick = { coroutineScope.launch { pagerState.animateScrollToPage(index) } },
                )
            }
        }

        IconButton(
            modifier =
                Modifier
                    .size(Size40dp)
                    .align(Alignment.CenterEnd),
            onClick = { moreActionsExpanded = true },
        ) {
            Icon(
                symbol = MaterialSymbols.MoreVert,
                contentDescription = stringRes(id = Res.string.more_options),
                tint = MaterialTheme.colorScheme.placeholderText,
            )
        }

        if (moreActionsExpanded) {
            // Read when the menu opens: the rooms change as messages arrive, and only then is it shown.
            val canDeleteStrangers = remember { accountViewModel.deletableStrangerChatroomCount() > 0 }
            MessagesMarkAsReadDialog(
                onDismiss = { moreActionsExpanded = false },
                onMarkKnownAsRead = onMarkKnownAsRead,
                onMarkNewAsRead = onMarkNewAsRead,
                onDeleteStrangers = if (canDeleteStrangers) ({ confirmDeleteStrangers = true }) else null,
            )
        }

        if (confirmDeleteStrangers) {
            ConfirmDeleteChatsDialog(
                title = stringRes(Res.string.delete_stranger_chats_title),
                text = stringRes(Res.string.delete_stranger_chats_text),
                onConfirm = { accountViewModel.deleteAllStrangerChatrooms() },
                onDismiss = { confirmDeleteStrangers = false },
            )
        }
    }
}

@Composable
fun MessagesPager(
    pagerState: PagerState,
    tabs: List<MessagesTabItem>,
    accountViewModel: AccountViewModel,
    nav: INav,
    modifier: Modifier = Modifier,
) {
    HorizontalPager(
        state = pagerState,
        userScrollEnabled = true,
        modifier = modifier.zonedDrawerSwipeIfModal(pagerState, nav).keyboardTabs(pagerState),
    ) { page ->
        val tab = tabs.getOrNull(page) ?: return@HorizontalPager
        ChatroomListFeedView(
            feedContentState = tab.feedContentState,
            scrollStateKey = tab.scrollStateKey,
            accountViewModel = accountViewModel,
            nav = nav,
        )
    }
}

@Composable
fun MessagesMarkAsReadDialog(
    onDismiss: () -> Unit,
    onMarkKnownAsRead: () -> Unit,
    onMarkNewAsRead: () -> Unit,
    onDeleteStrangers: (() -> Unit)? = null,
) {
    M3ActionDialog(
        title = stringRes(Res.string.mark_as_read_dialog_title),
        onDismiss = onDismiss,
    ) {
        M3ActionSection {
            M3ActionRow(
                icon = MaterialSymbols.Groups,
                text = stringRes(Res.string.mark_all_known_as_read),
            ) {
                onMarkKnownAsRead()
                onDismiss()
            }
            M3ActionRow(
                icon = MaterialSymbols.MoveToInbox,
                text = stringRes(Res.string.mark_all_new_as_read),
            ) {
                onMarkNewAsRead()
                onDismiss()
            }
            M3ActionRow(
                icon = MaterialSymbols.DoneAll,
                text = stringRes(Res.string.mark_all_as_read),
            ) {
                onMarkKnownAsRead()
                onMarkNewAsRead()
                onDismiss()
            }
        }
        if (onDeleteStrangers != null) {
            M3ActionSection {
                M3ActionRow(
                    icon = MaterialSymbols.DeleteSweep,
                    text = stringRes(Res.string.delete_stranger_chats),
                    isDestructive = true,
                ) {
                    onDeleteStrangers()
                    onDismiss()
                }
            }
        }
    }
}

/** Asks before deleting received chats from the relays, which can't be taken back. */
@Composable
fun ConfirmDeleteChatsDialog(
    title: String,
    text: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm()
                    onDismiss()
                },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
                Text(stringRes(Res.string.quick_action_delete))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringRes(Res.string.cancel)) }
        },
    )
}
