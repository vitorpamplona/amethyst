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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.gitRepositories.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vitorpamplona.amethyst.commons.gitDashboard.GitDashboardRepository
import com.vitorpamplona.amethyst.commons.gitDashboard.GitDashboardState
import com.vitorpamplona.amethyst.commons.gitDashboard.GitDashboardViewModel
import com.vitorpamplona.amethyst.commons.gitDashboard.GitInboxAction
import com.vitorpamplona.amethyst.commons.gitDashboard.GitInboxEntry
import com.vitorpamplona.amethyst.commons.gitDashboard.GitInvolvement
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.nip34Git.ui.GitShape
import com.vitorpamplona.amethyst.commons.nip34Git.ui.GitStateIcon
import com.vitorpamplona.amethyst.commons.nip34Git.ui.agents.GitAgentMark
import com.vitorpamplona.amethyst.commons.nip34Git.ui.agents.GitAgentsPanel
import com.vitorpamplona.amethyst.commons.nip34Git.ui.gitCard
import com.vitorpamplona.amethyst.commons.nip34Git.ui.gitMetaStyle
import com.vitorpamplona.amethyst.commons.nip34Git.ui.gitRepositoryNameOf
import com.vitorpamplona.amethyst.commons.nip34Git.ui.gitStateSymbol
import com.vitorpamplona.amethyst.commons.nip34Git.ui.observeGitItemTitle
import com.vitorpamplona.amethyst.commons.nip34Git.ui.observeGitStatus
import com.vitorpamplona.amethyst.commons.nip34Git.ui.statusKind
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteEvent
import com.vitorpamplona.amethyst.commons.relayClient.gitDashboard.GitDashboardQueryState
import com.vitorpamplona.amethyst.commons.relayClient.gitRepo.LoadGitRepositoryAnnouncements
import com.vitorpamplona.amethyst.commons.relayClient.gitRepo.RepositoryFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.LifecycleAwareKeyDataSourceSubscription
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.git_explore_repositories
import com.vitorpamplona.amethyst.commons.resources.git_filter_repositories
import com.vitorpamplona.amethyst.commons.resources.git_followed_repositories
import com.vitorpamplona.amethyst.commons.resources.git_followed_repositories_empty
import com.vitorpamplona.amethyst.commons.resources.git_inbox
import com.vitorpamplona.amethyst.commons.resources.git_inbox_action_closed
import com.vitorpamplona.amethyst.commons.resources.git_inbox_action_commented
import com.vitorpamplona.amethyst.commons.resources.git_inbox_action_drafted
import com.vitorpamplona.amethyst.commons.resources.git_inbox_action_edited
import com.vitorpamplona.amethyst.commons.resources.git_inbox_action_merged
import com.vitorpamplona.amethyst.commons.resources.git_inbox_action_opened
import com.vitorpamplona.amethyst.commons.resources.git_inbox_action_pushed
import com.vitorpamplona.amethyst.commons.resources.git_inbox_action_reopened
import com.vitorpamplona.amethyst.commons.resources.git_inbox_action_resolved
import com.vitorpamplona.amethyst.commons.resources.git_inbox_action_retitled
import com.vitorpamplona.amethyst.commons.resources.git_inbox_all
import com.vitorpamplona.amethyst.commons.resources.git_inbox_all_read
import com.vitorpamplona.amethyst.commons.resources.git_inbox_author
import com.vitorpamplona.amethyst.commons.resources.git_inbox_earlier
import com.vitorpamplona.amethyst.commons.resources.git_inbox_empty
import com.vitorpamplona.amethyst.commons.resources.git_inbox_mark_all_read
import com.vitorpamplona.amethyst.commons.resources.git_inbox_mark_read
import com.vitorpamplona.amethyst.commons.resources.git_inbox_mentioned
import com.vitorpamplona.amethyst.commons.resources.git_inbox_needs_you
import com.vitorpamplona.amethyst.commons.resources.git_inbox_new_count
import com.vitorpamplona.amethyst.commons.resources.git_inbox_nothing_waiting
import com.vitorpamplona.amethyst.commons.resources.git_inbox_see_all
import com.vitorpamplona.amethyst.commons.resources.git_inbox_this_week
import com.vitorpamplona.amethyst.commons.resources.git_inbox_today
import com.vitorpamplona.amethyst.commons.resources.git_inbox_unread
import com.vitorpamplona.amethyst.commons.resources.git_new_issue_button
import com.vitorpamplona.amethyst.commons.resources.git_repo_open_issues
import com.vitorpamplona.amethyst.commons.resources.git_repo_open_pulls
import com.vitorpamplona.amethyst.commons.resources.git_repo_updated
import com.vitorpamplona.amethyst.commons.resources.git_show_less
import com.vitorpamplona.amethyst.commons.resources.git_show_more
import com.vitorpamplona.amethyst.commons.resources.git_untitled
import com.vitorpamplona.amethyst.commons.resources.git_your_repositories
import com.vitorpamplona.amethyst.commons.resources.git_your_repositories_empty
import com.vitorpamplona.amethyst.commons.resources.loading_feed
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.layouts.LocalDisappearingScaffoldPadding
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.ClearTextIcon
import com.vitorpamplona.amethyst.commons.ui.note.NoteUsernameDisplay
import com.vitorpamplona.amethyst.commons.ui.note.StatusKind
import com.vitorpamplona.amethyst.commons.ui.note.UserPicture
import com.vitorpamplona.amethyst.commons.ui.note.timeAgo
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.gitRepositories.grasp.ObserveGraspListAndDisplayIfNotFound
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.DividerThickness
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.ui.theme.subtleBorder
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import org.jetbrains.compose.resources.StringResource

/** From this width the dashboard puts the repository panels beside the inbox. */
internal val TwoColumnWidth = 840.dp

/** The dashboard's own cap: past this a row of text gets too long to read. */
internal val DashboardMaxWidth = 1200.dp

/** The dashboard's side margin, which the screen's tab row lines up with. */
internal val DashboardHorizontalPadding = 16.dp

/** The repository column beside the inbox on a wide window. */
private val SideColumnWidth = 320.dp

private const val DAY = 24 * 60 * 60L

/** Inbox rows before "Show more": a wide window has the height for more. */
private const val INBOX_ROWS = 8
private const val INBOX_ROWS_WIDE = 15
private const val FILTER_AT = 3

/** At most this many repositories keep a live subscription for their issues and PRs. */
private const val WATCHED_SUBSCRIPTIONS = 20

/** How long an empty panel says "Loading" before it says it is empty: relays answer in seconds. */
private const val SETTLE_MS = 4000L

/** The inbox's three views; what waits on the reader comes first. */
private enum class InboxFilter { NEEDS_YOU, UNREAD, ALL }

/**
 * The git dashboard: the inbox of issues and PRs that need the reader, first at every width, and
 * their own and followed repositories, beside it on a wide window and under it on a phone.
 */
@Composable
fun GitDashboard(
    accountViewModel: AccountViewModel,
    nav: INav,
    onExplore: () -> Unit,
) {
    val viewModel: GitDashboardViewModel =
        viewModel(
            key = "GitDashboard" + accountViewModel.account.signer.pubKey,
            factory = GitDashboardViewModel.Factory(accountViewModel.account),
        )
    // Back from an item's thread: its read marker moved.
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose { }
    }

    GitDashboardSubscriptions(accountViewModel)

    val state by viewModel.state.collectAsStateWithLifecycle()
    val current = state
    current?.let { WatchRepositories(it, accountViewModel) }

    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(SETTLE_MS)
        settled = true
    }

    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val wide = maxWidth >= TwoColumnWidth
        Column(
            modifier =
                Modifier
                    .widthIn(max = DashboardMaxWidth)
                    .fillMaxSize()
                    .keyboardVerticalScroll(rememberScrollState())
                    .padding(LocalDisappearingScaffoldPadding.current)
                    .padding(horizontal = DashboardHorizontalPadding, vertical = 16.dp),
        ) {
            // No kind 10317 yet: ngit's defaults are being asked, so offer to save the user's own.
            ObserveGraspListAndDisplayIfNotFound(accountViewModel, nav, Modifier.padding(bottom = 24.dp))
            if (current == null) {
                Text(stringRes(Res.string.loading_feed), style = gitMetaStyle(), modifier = Modifier.padding(24.dp))
                return@Column
            }
            if (wide) {
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column(Modifier.weight(1f)) {
                        InboxPanel(current, viewModel, settled, INBOX_ROWS_WIDE, accountViewModel, nav)
                    }
                    Column(Modifier.width(SideColumnWidth), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                        GitAgentsPanel(nav, rows = 6)
                        RepositoriesPanel(current.myRepositories, own = true, rows = 8, settled, accountViewModel, nav, onExplore)
                        RepositoriesPanel(current.followedRepositories, own = false, rows = 8, settled, accountViewModel, nav, onExplore)
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                    InboxPanel(current, viewModel, settled, INBOX_ROWS, accountViewModel, nav)
                    GitAgentsPanel(nav, rows = 3)
                    RepositoriesPanel(current.myRepositories, own = true, rows = 3, settled, accountViewModel, nav, onExplore)
                    RepositoriesPanel(current.followedRepositories, own = false, rows = 3, settled, accountViewModel, nav, onExplore)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun GitDashboardSubscriptions(accountViewModel: AccountViewModel) {
    val state =
        remember(accountViewModel.account) {
            val account = accountViewModel.account
            GitDashboardQueryState(account, account.outboxRelays.flow, account.notificationRelays.flow, account.graspRelayList.flow)
        }
    val dataSource = accountViewModel.dataSources().gitDashboard
    LifecycleAwareKeyDataSourceSubscription(state, dataSource)
    // A GRASP list saved from the setup card, or edited elsewhere, re-plans the REQ at once.
    LaunchedEffect(state) {
        state.graspRelays.drop(1).collect { dataSource.invalidateFilters() }
    }
}

/** Each listed repository's announcements, and its issues and PRs, as its own screen loads them. */
@Composable
private fun WatchRepositories(
    state: GitDashboardState,
    accountViewModel: AccountViewModel,
) {
    val repositories = (state.myRepositories + state.followedRepositories).take(WATCHED_SUBSCRIPTIONS)
    LoadGitRepositoryAnnouncements(remember(repositories) { repositories.map { it.note.address } })
    repositories.forEach { repository ->
        key(repository.note.idHex) {
            val event by observeNoteEvent<GitRepositoryEvent>(repository.note, accountViewModel)
            event?.let { RepositoryFilterAssemblerSubscription(repository.note, it, accountViewModel.dataSources().gitRepository) }
        }
    }
}

// ---------------------------------------------------------------------------
// Inbox
// ---------------------------------------------------------------------------

@Composable
private fun InboxPanel(
    state: GitDashboardState,
    viewModel: GitDashboardViewModel,
    settled: Boolean,
    rows: Int,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    var filter by rememberSaveable { mutableStateOf(InboxFilter.NEEDS_YOU) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val entries =
        when (filter) {
            InboxFilter.NEEDS_YOU -> state.inbox.filter { it.needsYou }
            InboxFilter.UNREAD -> state.inbox.filter { it.unread > 0 }
            InboxFilter.ALL -> state.inbox
        }
    val shown = if (expanded) entries.take(50) else entries.take(rows)

    Column {
        PanelHeader(MaterialSymbols.Notifications, stringRes(Res.string.git_inbox), count = 0) {
            if (state.unreadCount > 0) {
                TextAction(stringRes(Res.string.git_inbox_mark_all_read), MaterialSymbols.DoneAll, onClick = viewModel::markAllRead)
            }
        }
        Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterPill(stringRes(Res.string.git_inbox_needs_you), filter == InboxFilter.NEEDS_YOU, count = state.needsYouCount) { filter = InboxFilter.NEEDS_YOU }
            FilterPill(stringRes(Res.string.git_inbox_unread), filter == InboxFilter.UNREAD, count = state.unreadCount) { filter = InboxFilter.UNREAD }
            FilterPill(stringRes(Res.string.git_inbox_all), filter == InboxFilter.ALL) { filter = InboxFilter.ALL }
        }
        when {
            state.inbox.isEmpty() && !settled -> {
                EmptyPanel(stringRes(Res.string.loading_feed))
            }

            state.inbox.isEmpty() -> {
                EmptyPanel(stringRes(Res.string.git_inbox_empty))
            }

            entries.isEmpty() && filter == InboxFilter.NEEDS_YOU -> {
                EmptyPanel(stringRes(Res.string.git_inbox_nothing_waiting))
                TextAction(stringRes(Res.string.git_inbox_see_all), MaterialSymbols.AutoMirrored.ArrowForward) { filter = InboxFilter.ALL }
            }

            entries.isEmpty() -> {
                EmptyPanel(stringRes(Res.string.git_inbox_all_read))
            }

            else -> {
                val groups = remember(shown) { groupByAge(shown, TimeUtils.now()) }
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    groups.forEach { (age, section) ->
                        Column {
                            Text(
                                text = stringRes(age.label),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.grayText,
                                modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
                            )
                            Column(Modifier.fillMaxWidth().gitCard()) {
                                section.forEachIndexed { index, entry ->
                                    if (index > 0) HorizontalDivider(thickness = DividerThickness, color = MaterialTheme.colorScheme.subtleBorder)
                                    key(entry.item.idHex) {
                                        InboxRow(entry, onMarkRead = { viewModel.markRead(entry.item) }, accountViewModel, nav)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (entries.size > rows) ShowMore(expanded) { expanded = !expanded }
    }
}

/** How long ago an inbox row last moved: the inbox's section headers. */
private enum class InboxAge(
    val label: StringResource,
) {
    TODAY(Res.string.git_inbox_today),
    THIS_WEEK(Res.string.git_inbox_this_week),
    EARLIER(Res.string.git_inbox_earlier),
}

/** Splits [entries], newest first, into consecutive age sections, keeping their order. */
private fun groupByAge(
    entries: List<GitInboxEntry>,
    now: Long,
): List<Pair<InboxAge, List<GitInboxEntry>>> =
    entries
        .groupBy {
            when {
                it.lastActivity >= now - DAY -> InboxAge.TODAY
                it.lastActivity >= now - 7 * DAY -> InboxAge.THIS_WEEK
                else -> InboxAge.EARLIER
            }
        }.toList()

/**
 * One issue or PR, as an inbox lists a thread: an unread dot, its state and title, then its
 * repository, the face and name of who did the last thing to it and what
 * ("ngit · greenart7c3 commented"), and when. A read
 * row steps back to regular weight. Hovering an unread row offers to mark it read in place;
 * tapping it opens the thread, which marks it read too.
 */
@Composable
private fun InboxRow(
    entry: GitInboxEntry,
    onMarkRead: () -> Unit,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val item = entry.item
    val event = item.event ?: return
    val kind = observeGitStatus(item)?.statusKind() ?: StatusKind.OPEN
    val title = observeGitItemTitle(item)
    val repository = remember(event) { gitRepositoryNameOf(event) }
    val unread = entry.unread > 0
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .hoverable(interaction)
                .clickable { nav.nav(Route.Note(item.idHex)) }
                .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier
                .padding(top = 6.dp)
                .size(8.dp)
                .clip(CircleShape)
                .background(if (unread) MaterialTheme.colorScheme.primary else Color.Transparent),
        )
        GitStateIcon(kind = kind, forIssue = event is GitIssueEvent, contentDescription = null, modifier = Modifier.padding(top = 1.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = title ?: stringRes(Res.string.git_untitled),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
                color = if (unread) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                // The project first, on every row: scanning the inbox is scanning by repository.
                repository?.let {
                    Text(
                        text = it,
                        style = gitMetaStyle(),
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 160.dp),
                    )
                    Text(text = "·", style = gitMetaStyle())
                }
                entry.latest.author?.let { UserPicture(user = it, size = 16.dp, accountViewModel = accountViewModel, nav = nav) }
                ProvideTextStyle(gitMetaStyle()) {
                    NoteUsernameDisplay(entry.latest, Modifier.weight(1f, fill = false).widthIn(max = 180.dp), textColor = MaterialTheme.colorScheme.grayText, accountViewModel = accountViewModel)
                }
                val involvement =
                    when (entry.involvement) {
                        GitInvolvement.AUTHOR -> stringRes(Res.string.git_inbox_author)
                        GitInvolvement.MENTIONED -> stringRes(Res.string.git_inbox_mentioned)
                        else -> null
                    }
                Text(
                    text = stringRes(actionLabel(entry.latestAction)) + listOfNotNull(involvement).joinToString("") { " · $it" },
                    style = gitMetaStyle(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                GitAgentMark(entry.item.idHex)
            }
        }
        Box(Modifier.widthIn(min = 56.dp).height(36.dp), contentAlignment = Alignment.TopEnd) {
            if (hovered && unread) {
                IconButton(onClick = onMarkRead, modifier = Modifier.size(30.dp)) {
                    Icon(
                        symbol = MaterialSymbols.Done,
                        contentDescription = stringRes(Res.string.git_inbox_mark_read),
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.grayText,
                    )
                }
            } else {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(text = timeAgo(entry.lastActivity, prefix = ""), style = gitMetaStyle(), maxLines = 1)
                    // The dot and the weight already say "unread"; a count only adds news past one.
                    if (entry.unread > 1) {
                        Text(
                            text = pluralStringRes(Res.plurals.git_inbox_new_count, entry.unread, entry.unread),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            modifier =
                                Modifier
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                                    .padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun actionLabel(action: GitInboxAction) =
    when (action) {
        GitInboxAction.OPENED -> Res.string.git_inbox_action_opened
        GitInboxAction.COMMENTED -> Res.string.git_inbox_action_commented
        GitInboxAction.REOPENED -> Res.string.git_inbox_action_reopened
        GitInboxAction.MERGED -> Res.string.git_inbox_action_merged
        GitInboxAction.RESOLVED -> Res.string.git_inbox_action_resolved
        GitInboxAction.CLOSED -> Res.string.git_inbox_action_closed
        GitInboxAction.DRAFTED -> Res.string.git_inbox_action_drafted
        GitInboxAction.PUSHED -> Res.string.git_inbox_action_pushed
        GitInboxAction.EDITED -> Res.string.git_inbox_action_edited
        GitInboxAction.RETITLED -> Res.string.git_inbox_action_retitled
    }

// ---------------------------------------------------------------------------
// Repositories
// ---------------------------------------------------------------------------

@Composable
private fun RepositoriesPanel(
    repositories: List<GitDashboardRepository>,
    own: Boolean,
    rows: Int,
    settled: Boolean,
    accountViewModel: AccountViewModel,
    nav: INav,
    onExplore: () -> Unit,
) {
    var query by rememberSaveable(own) { mutableStateOf("") }
    var searching by rememberSaveable(own) { mutableStateOf(false) }
    var expanded by rememberSaveable(own) { mutableStateOf(false) }
    val filtered =
        remember(repositories, query) {
            if (query.isBlank()) {
                repositories
            } else {
                repositories.filter { repo ->
                    val event = repo.note.event as? GitRepositoryEvent
                    (event?.name() ?: repo.note.address.dTag).contains(query, ignoreCase = true) ||
                        event?.description()?.contains(query, ignoreCase = true) == true
                }
            }
        }
    val shown = if (expanded || query.isNotBlank()) filtered else filtered.take(rows)

    Column {
        PanelHeader(
            symbol = if (own) MaterialSymbols.Code else MaterialSymbols.Visibility,
            title = stringRes(if (own) Res.string.git_your_repositories else Res.string.git_followed_repositories),
            count = 0,
        ) {
            if (repositories.size > FILTER_AT) {
                IconButton(
                    onClick = {
                        searching = !searching
                        if (!searching) query = ""
                    },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(MaterialSymbols.Search, contentDescription = stringRes(Res.string.git_filter_repositories), modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.grayText)
                }
            }
            if (own) {
                TextAction(stringRes(Res.string.git_new_issue_button), MaterialSymbols.Add) { nav.nav(Route.NewGitRepository) }
            }
        }
        if (searching) {
            // Opened from the search icon: take the keyboard at once.
            val focusRequester = remember { FocusRequester() }
            LaunchedEffect(Unit) { focusRequester.requestFocus() }
            FormTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = stringRes(Res.string.git_filter_repositories),
                leadingIcon = MaterialSymbols.Search,
                trailingIcon =
                    if (query.isNotEmpty()) {
                        { IconButton(onClick = { query = "" }) { ClearTextIcon() } }
                    } else {
                        null
                    },
                textStyle = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(bottom = 8.dp).focusRequester(focusRequester),
            )
        }
        when {
            repositories.isEmpty() && !settled -> {
                EmptyPanel(stringRes(Res.string.loading_feed))
            }

            repositories.isEmpty() && own -> {
                EmptyPanel(stringRes(Res.string.git_your_repositories_empty))
            }

            repositories.isEmpty() -> {
                EmptyPanel(stringRes(Res.string.git_followed_repositories_empty))
                TextAction(stringRes(Res.string.git_explore_repositories), MaterialSymbols.AutoMirrored.ArrowForward, onClick = onExplore)
            }

            else -> {
                Column(Modifier.fillMaxWidth().gitCard()) {
                    shown.forEachIndexed { index, repo ->
                        if (index > 0) HorizontalDivider(thickness = DividerThickness, color = MaterialTheme.colorScheme.subtleBorder)
                        RepositoryRow(repo, showOwner = !own, accountViewModel, nav)
                    }
                }
                if (filtered.size > rows && query.isBlank()) ShowMore(expanded) { expanded = !expanded }
            }
        }
    }
}

/**
 * A repository: its name over its description (or when it last moved, when it has none), and the
 * open issues and PRs in it as counts lined up on the right, where a column of them reads at a glance.
 */
@Composable
private fun RepositoryRow(
    repository: GitDashboardRepository,
    showOwner: Boolean,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val note = repository.note
    val event by observeNoteEvent<GitRepositoryEvent>(note, accountViewModel)
    val owner = note.author
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable { nav.nav(Route.GitRepository(note.address)) }
                .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (showOwner && owner != null) {
            UserPicture(user = owner, size = 22.dp, accountViewModel = accountViewModel, nav = nav)
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = event?.name() ?: note.address.dTag,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle =
                event?.description()?.trim()?.takeIf { it.isNotEmpty() }
                    ?: if (repository.lastActivity > 0) stringRes(Res.string.git_repo_updated, timeAgo(repository.lastActivity, prefix = "")) else null
            subtitle?.let { Text(text = it, style = gitMetaStyle(), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        if (repository.openIssues > 0) {
            OpenCount(gitStateSymbol(StatusKind.OPEN, forIssue = true), repository.openIssues, pluralStringRes(Res.plurals.git_repo_open_issues, repository.openIssues, repository.openIssues))
        }
        if (repository.openPulls > 0) {
            OpenCount(gitStateSymbol(StatusKind.OPEN, forIssue = false), repository.openPulls, pluralStringRes(Res.plurals.git_repo_open_pulls, repository.openPulls, repository.openPulls))
        }
    }
}

/** An icon and a number, "◉ 7", read out as [description] ("7 issues"). */
@Composable
private fun OpenCount(
    symbol: MaterialSymbol,
    count: Int,
    description: String,
) {
    Row(
        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(symbol = symbol, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.grayText)
        Text(text = count.toString(), style = gitMetaStyle(), maxLines = 1)
    }
}

// ---------------------------------------------------------------------------
// Shared pieces
// ---------------------------------------------------------------------------

@Composable
private fun PanelHeader(
    symbol: MaterialSymbol,
    title: String,
    count: Int,
    actions: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(symbol = symbol, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.grayText)
        Text(text = title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
        if (count > 0) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primary).padding(horizontal = 7.dp, vertical = 1.dp),
            )
        }
        Spacer(Modifier.weight(1f))
        actions()
    }
}

/** One of the inbox's views, as a pill: filled when it is the one shown, with an optional count. */
@Composable
private fun FilterPill(
    label: String,
    selected: Boolean,
    count: Int = 0,
    onClick: () -> Unit,
) {
    val shape = CircleShape
    Row(
        modifier =
            Modifier
                .clip(shape)
                .let {
                    if (selected) {
                        it.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                    } else {
                        it.border(1.dp, MaterialTheme.colorScheme.subtleBorder, shape)
                    }
                }.clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
        if (count > 0) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primary).padding(horizontal = 6.dp),
            )
        }
    }
}

@Composable
private fun TextAction(
    label: String,
    symbol: MaterialSymbol? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.clip(GitShape).clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        symbol?.let { Icon(symbol = it, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary) }
        Text(text = label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, maxLines = 1)
    }
}

@Composable
private fun EmptyPanel(
    text: String,
    onClick: (() -> Unit)? = null,
) {
    Text(
        text = text,
        style = gitMetaStyle(),
        modifier =
            Modifier
                .fillMaxWidth()
                .gitCard()
                .let { if (onClick != null) it.clickable(onClick = onClick) else it }
                .padding(PaddingValues(horizontal = 14.dp, vertical = 16.dp)),
    )
}

@Composable
private fun ShowMore(
    expanded: Boolean,
    onClick: () -> Unit,
) {
    Text(
        text = stringRes(if (expanded) Res.string.git_show_less else Res.string.git_show_more),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.clip(GitShape).clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 8.dp),
    )
}
