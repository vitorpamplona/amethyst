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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.notifications

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.vitorpamplona.amethyst.commons.chats.ui.CHAT_UNREAD_CAP
import com.vitorpamplona.amethyst.commons.feeds.Card
import com.vitorpamplona.amethyst.commons.feeds.CardFeedState
import com.vitorpamplona.amethyst.commons.icons.NotificationsBellIcon
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.notifications.CardFeedContentState
import com.vitorpamplona.amethyst.commons.notifications.NotificationSummaryState
import com.vitorpamplona.amethyst.commons.notifications.NotificationTypeFilter
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.collapse
import com.vitorpamplona.amethyst.commons.resources.refresh
import com.vitorpamplona.amethyst.commons.resources.route_notifications
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.feeds.ScrollStateKeys
import com.vitorpamplona.amethyst.commons.ui.layouts.NotificationPanelWidth
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.state.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.DividerThickness
import com.vitorpamplona.amethyst.commons.ui.theme.Size12dp
import com.vitorpamplona.amethyst.commons.ui.theme.Size16dp
import com.vitorpamplona.amethyst.commons.ui.theme.Size20Modifier
import com.vitorpamplona.amethyst.commons.ui.theme.Size22Modifier
import com.vitorpamplona.amethyst.commons.ui.theme.Size24Modifier
import com.vitorpamplona.amethyst.commons.ui.theme.StdHorzSpacer
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/**
 * The docked notification feed shown on very wide windows, to the right of the center pane.
 * It renders the same card feed body as the Notifications screen (same last-read marking —
 * cards mark themselves read as they become visible here, exactly as they would on the
 * screen, so the new-item dot only lights for items the panel hasn't displayed). When the
 * user has split notifications enabled, the panel shows the Following feed to match the
 * screen's default tab. Under the header it shows today's counts, which expand into the
 * 7-day chart when tapped. Tapping the header opens the full screen, which adds the
 * Following/Everyone tabs; its refresh button reloads and regroups the cards.
 *
 * The fold rides the window's width, not the platform: wherever the panel docks, the shell hands
 * [onCollapse] down and the header carries the fold button beside the refresh one.
 */
@Composable
fun NotificationSidePanel(
    accountViewModel: AccountViewModel,
    nav: INav,
    modifier: Modifier = Modifier,
    onCollapse: (() -> Unit)? = null,
    showHeader: Boolean = true,
) {
    val notifFeedContentState = panelFeed(accountViewModel)
    val scrollStateKey =
        if (notifFeedContentState === accountViewModel.feedStates.notificationsFollowing) {
            ScrollStateKeys.NOTIFICATION_SIDE_PANEL_FOLLOWING
        } else {
            ScrollStateKeys.NOTIFICATION_SIDE_PANEL
        }
    var typeFilter by rememberSaveable { mutableStateOf(NotificationTypeFilter.ALL) }

    WatchAccountForNotifications(notifFeedContentState, accountViewModel)

    // The Surface provides the Material container color + onBackground as LocalContentColor;
    // in a bare Row the default text color falls back to Color.Black and is invisible on the
    // dark theme (same reason DisappearingScaffold roots itself in a Surface).
    // The shell paints the theme background under the panel (AppShellLayout), so a fill here
    // would paint the same pixels twice a frame; the Surface stays for its content color.
    Surface(
        modifier = modifier.width(NotificationPanelWidth).fillMaxHeight(),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        Column(
            Modifier.windowInsetsPadding(
                WindowInsets.systemBars.only(
                    WindowInsetsSides.Top + WindowInsetsSides.Bottom + WindowInsetsSides.End,
                ),
            ),
        ) {
            if (showHeader) {
                NotificationPanelHeader(nav, notifFeedContentState, accountViewModel.feedStates.notificationSummary, onCollapse)
            }

            // Activity counts: tapping the chart button on the left toggles the 7-day chart;
            // tapping an activity pill filters the column by that type.
            SummaryBar(
                state = accountViewModel.feedStates.notificationSummary,
                typeFilter = typeFilter,
                onTypeFilterChange = { typeFilter = it },
            )

            HorizontalDivider(thickness = DividerThickness)

            Box(Modifier.weight(1f).fillMaxWidth()) {
                SingleNotificationsBody(
                    notifFeedContentState = notifFeedContentState,
                    notifPolls = accountViewModel.feedStates.notificationsOpenPolls,
                    scrollToEventId = null,
                    accountViewModel = accountViewModel,
                    nav = nav,
                    scrollStateKey = scrollStateKey,
                    typeFilter = typeFilter,
                    onClearTypeFilter = { typeFilter = NotificationTypeFilter.ALL },
                )
            }
        }
    }
}

/** The feed the panel shows: Following when the user splits notifications, as the screen's first tab. */
@Composable
private fun panelFeed(accountViewModel: AccountViewModel): CardFeedContentState {
    val split by accountViewModel.account.settings.splitNotificationsEnabled
        .collectAsStateWithLifecycle()
    return if (split) accountViewModel.feedStates.notificationsFollowing else accountViewModel.feedStates.notifications
}

/**
 * Reloads and regroups the panel's cards, back at the top: what tapping Notifications in the bottom
 * bar does on a phone that is already there. The dock puts it in the panel's header.
 */
@Composable
fun NotificationPanelRefreshButton(accountViewModel: AccountViewModel) {
    val feed = panelFeed(accountViewModel)
    IconButton(
        onClick = { feed.invalidateDataAndSendToTop(true) },
        modifier = Size24Modifier,
    ) {
        Icon(
            symbol = MaterialSymbols.Refresh,
            contentDescription = stringRes(Res.string.refresh),
            modifier = Size20Modifier,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun NotificationPanelHeader(
    nav: INav,
    notifFeedContentState: CardFeedContentState,
    summaryState: NotificationSummaryState,
    onCollapse: (() -> Unit)?,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable { nav.nav(Route.Notification()) }
                .padding(horizontal = Size16dp, vertical = Size12dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = NotificationsBellIcon,
            contentDescription = null,
            modifier = Size22Modifier,
            tint = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(modifier = StdHorzSpacer)
        Text(
            text = stringRes(Res.string.route_notifications),
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(modifier = StdHorzSpacer)
        NotificationSummaryPeriodToggle(summaryState)
        Spacer(modifier = Modifier.weight(1f))
        // What tapping Notifications in the bottom bar does on a phone that is already
        // there: reload and regroup the cards, back at the top.
        IconButton(
            onClick = { notifFeedContentState.invalidateDataAndSendToTop(true) },
            modifier = Size24Modifier,
        ) {
            Icon(
                symbol = MaterialSymbols.Refresh,
                contentDescription = stringRes(Res.string.refresh),
                modifier = Size20Modifier,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // The panel docks wherever the window has the width, so the fold button is
        // always there beside the refresh one.
        if (onCollapse != null) {
            IconButton(
                onClick = onCollapse,
                modifier = Size24Modifier,
            ) {
                Icon(
                    symbol = MaterialSymbols.AutoMirrored.KeyboardArrowRight,
                    contentDescription = stringRes(Res.string.collapse),
                    modifier = Size20Modifier,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * How many notification cards landed since [sinceSeconds] (the panel's fold; null reads as zero):
 * the dock strip's badge on the folded panel's bell. The feed the panel would show is watched here
 * too, so the count ticks as cards arrive while it is folded.
 */
@Composable
fun rememberMissedNotifications(
    accountViewModel: AccountViewModel,
    sinceSeconds: Long?,
): Int {
    val notifFeedContentState = panelFeed(accountViewModel)
    WatchAccountForNotifications(notifFeedContentState, accountViewModel)
    val feedState by notifFeedContentState.feedContent.collectAsStateWithLifecycle()
    val loadedFeed = (feedState as? CardFeedState.Loaded)?.feed?.collectAsStateWithLifecycle()?.value
    return countNewerThan(loadedFeed?.list, sinceSeconds)
}

/** The cards newer than [sinceSeconds]; null — no fold yet or no feed yet — reads as nothing missed. */
internal fun countNewerThan(
    cards: List<Card>?,
    sinceSeconds: Long?,
): Int = if (cards == null || sinceSeconds == null) 0 else cards.count { it.createdAt() > sinceSeconds }

/** The collapsed bell's badge text, capped at [CHAT_UNREAD_CAP]+ like every other unread pill. */
internal fun missedBadgeLabel(missed: Int): String = if (missed > CHAT_UNREAD_CAP) "$CHAT_UNREAD_CAP+" else missed.toString()
