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
package com.vitorpamplona.amethyst.commons.nip34Git.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.feeds.FeedState
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.navigation.NavBarItem
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.nip34Git.GitFeature
import com.vitorpamplona.amethyst.commons.nip34Git.GitFeeds
import com.vitorpamplona.amethyst.commons.notifications.composers.CodeNotificationComposer
import com.vitorpamplona.amethyst.commons.profile.gitrepos.dal.UserProfileGitReposFeedViewModel
import com.vitorpamplona.amethyst.commons.ui.components.GenericLoadable
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.features.AmethystUiFeature
import com.vitorpamplona.amethyst.commons.ui.features.FeatureProfileTab
import com.vitorpamplona.amethyst.commons.ui.features.FeatureThreadParts
import com.vitorpamplona.amethyst.commons.ui.features.NoteKindRenderers
import com.vitorpamplona.amethyst.commons.ui.features.noteCard
import com.vitorpamplona.amethyst.commons.ui.feeds.WatchLifecycleAndUpdateModel
import com.vitorpamplona.amethyst.commons.ui.navigation.host.ComposerSize
import com.vitorpamplona.amethyst.commons.ui.navigation.host.NavDestinations
import com.vitorpamplona.amethyst.commons.ui.navigation.host.NavFamily
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composableFromEnd
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composableFromEndArgs
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composer
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composerArgs
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.types.EditState
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderCiCoordinatorAdvertisement
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderCiJobResult
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderCiManualTrigger
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderCiRepositoryStatus
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderCiRequestReadinessList
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderCiServiceRequest
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderCiServiceStop
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderCiWorkflowProgress
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderCiWorkflowResult
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderGitCoverNoteEvent
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderGitIssueEvent
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderGitPatchEvent
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderGitPullRequestEvent
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderGitPullRequestUpdateEvent
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderGitRepositoryEvent
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderGitRepositoryState
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderGitReviewEvent
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderGitStatusEvent
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderPrivateKindCard
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderUserGraspList
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.gitRepo.GitNewIssueScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.gitRepo.GitNewPullRequestScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.gitRepo.GitRepositoryCodeScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.gitRepo.GitRepositoryIssuesScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.gitRepo.GitRepositoryPullsScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.gitRepo.GitRepositoryScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.gitRepositories.GitRepositoriesScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.gitRepositories.datasource.GitRepositoriesFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.gitRepositories.newRepository.NewGitRepositoryScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.gitrepos.TabGitRepos
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountFeedContentStates
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.features.git.resources.profile_tab_repos
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip34Git.ci.coordinatorAdvertisement.CiCoordinatorAdvertisementEvent
import com.vitorpamplona.quartz.nip34Git.ci.jobResult.CiJobResultEvent
import com.vitorpamplona.quartz.nip34Git.ci.manualTrigger.CiManualTriggerEvent
import com.vitorpamplona.quartz.nip34Git.ci.repositoryStatus.CiRepositoryStatusEvent
import com.vitorpamplona.quartz.nip34Git.ci.requestReadiness.CiRequestReadinessListEvent
import com.vitorpamplona.quartz.nip34Git.ci.secretUpdate.CiSecretUpdateEvent
import com.vitorpamplona.quartz.nip34Git.ci.serviceRequest.CiServiceRequestEvent
import com.vitorpamplona.quartz.nip34Git.ci.serviceStop.CiServiceStopEvent
import com.vitorpamplona.quartz.nip34Git.ci.workflowProgress.CiWorkflowProgressEvent
import com.vitorpamplona.quartz.nip34Git.ci.workflowResult.CiWorkflowResultEvent
import com.vitorpamplona.quartz.nip34Git.coverNote.GitCoverNoteEvent
import com.vitorpamplona.quartz.nip34Git.grasp.UserGraspListEvent
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestUpdateEvent
import com.vitorpamplona.quartz.nip34Git.reply.GitReplyEvent
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip34Git.review.GitReviewEvent
import com.vitorpamplona.quartz.nip34Git.review.isGitThreadResolution
import com.vitorpamplona.quartz.nip34Git.state.GitRepositoryStateEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusAppliedEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusClosedEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusDraftEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusOpenEvent
import com.vitorpamplona.amethyst.features.git.resources.Res as GitRes

/**
 * Git over Nostr (NIP-34) in the shared shell: the Git Repositories screen, a repository's pages
 * and composers, the git note cards, the repositories tab's bottom-bar preload, the thread
 * timeline, the profile's Repos tab and the code notifications.
 */
object GitUiFeature : AmethystUiFeature {
    override val headless = GitFeature

    override fun NavDestinations.destinations(accountViewModel: AccountViewModel) {
        // The dashboard sizes its own columns; Explore caps its feed to the reading width itself.
        composableFromEnd<Route.GitRepositories>(capWidth = false) { GitRepositoriesScreen(accountViewModel, nav) }
        composer<Route.NewGitRepository>(ComposerSize.FORM, NavFamily.END) { NewGitRepositoryScreen(accountViewModel, nav) }
        composableFromEndArgs<Route.GitRepository> { GitRepositoryScreen(Address(it.kind, it.pubKeyHex, it.dTag), accountViewModel, nav) }
        composableFromEndArgs<Route.GitRepositoryCode> { GitRepositoryCodeScreen(Address(it.kind, it.pubKeyHex, it.dTag), accountViewModel, nav) }
        composableFromEndArgs<Route.GitRepositoryIssues> { GitRepositoryIssuesScreen(Address(it.kind, it.pubKeyHex, it.dTag), accountViewModel, nav) }
        composableFromEndArgs<Route.GitRepositoryPulls> { GitRepositoryPullsScreen(Address(it.kind, it.pubKeyHex, it.dTag), accountViewModel, nav) }
        composerArgs<Route.GitRepositoryNewIssue>(ComposerSize.FORM, NavFamily.END) { GitNewIssueScreen(Address(it.kind, it.pubKeyHex, it.dTag), accountViewModel, nav) }
        composerArgs<Route.GitRepositoryNewPullRequest>(ComposerSize.FORM, NavFamily.END) { GitNewPullRequestScreen(Address(it.kind, it.pubKeyHex, it.dTag), accountViewModel, nav) }
    }

    // Exact classes: NoteKindRenderers matches the event's own class, so each status kind is listed.
    override fun NoteKindRenderers.noteCards() {
        noteCard<GitRepositoryEvent> { RenderGitRepositoryEvent(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<GitPatchEvent> { RenderGitPatchEvent(it.baseNote, it.makeItShort, it.canPreview, it.quotesLeft, it.backgroundColor, it.editState, it.accountViewModel, it.nav) }
        noteCard<GitIssueEvent> { RenderGitIssueEvent(it.baseNote, it.makeItShort, it.canPreview, it.quotesLeft, it.backgroundColor, it.editState, it.accountViewModel, it.nav) }
        noteCard<GitPullRequestEvent> { RenderGitPullRequestEvent(it.baseNote, it.makeItShort, it.canPreview, it.quotesLeft, it.backgroundColor, it.editState, it.accountViewModel, it.nav) }
        noteCard<GitPullRequestUpdateEvent> { RenderGitPullRequestUpdateEvent(it.baseNote, it.makeItShort, it.canPreview, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<GitStatusOpenEvent> { RenderGitStatusEvent(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<GitStatusAppliedEvent> { RenderGitStatusEvent(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<GitStatusClosedEvent> { RenderGitStatusEvent(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<GitStatusDraftEvent> { RenderGitStatusEvent(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<GitReviewEvent> { RenderGitReviewEvent(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<GitCoverNoteEvent> { RenderGitCoverNoteEvent(it.baseNote, it.makeItShort, it.canPreview, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }

        // CI, repository state and grasp servers.
        noteCard<CiWorkflowProgressEvent> { RenderCiWorkflowProgress(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<CiWorkflowResultEvent> { RenderCiWorkflowResult(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<CiJobResultEvent> { RenderCiJobResult(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<CiManualTriggerEvent> { RenderCiManualTrigger(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
        noteCard<CiServiceRequestEvent> { RenderCiServiceRequest(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<CiServiceStopEvent> { RenderCiServiceStop(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<CiCoordinatorAdvertisementEvent> { RenderCiCoordinatorAdvertisement(it.baseNote) }
        noteCard<CiRequestReadinessListEvent> { RenderCiRequestReadinessList(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<CiRepositoryStatusEvent> { RenderCiRepositoryStatus(it.baseNote) }
        noteCard<CiSecretUpdateEvent> { RenderPrivateKindCard(it.baseNote, MaterialSymbols.Key) }
        noteCard<GitRepositoryStateEvent> { RenderGitRepositoryState(it.baseNote) }
        noteCard<UserGraspListEvent> { RenderUserGraspList(it.baseNote) }
    }

    override fun ownsNavBarItem(item: NavBarItem) = item == NavBarItem.GIT_REPOSITORIES

    @Composable
    override fun Preload(
        item: NavBarItem,
        accountViewModel: AccountViewModel,
    ) {
        GitRepositoriesFilterAssemblerSubscription(accountViewModel)
    }

    override fun feedsShownBy(
        item: NavBarItem,
        states: AccountFeedContentStates,
    ): List<FeedContentState> = listOf(states.feature<GitFeeds>().repositories)

    // A git issue, patch or PR is edited by cover notes, presented as kind-1 edits are.
    private val summaryEdits: @Composable (Note) -> State<GenericLoadable<EditState>> = { observeGitSummaryEdits(it) }

    override fun editsObserverFor(event: Event) = if (event is GitIssueEvent || event is GitPullRequestEvent || event is GitPatchEvent) summaryEdits else null

    override val threadParts = GitThreadParts

    @Composable
    override fun rememberProfileTabs(
        baseUser: User,
        accountViewModel: AccountViewModel,
    ): List<FeatureProfileTab> {
        val feedViewModel: UserProfileGitReposFeedViewModel =
            rememberViewModel(
                key = baseUser.pubkeyHex + "UserProfileGitReposFeedViewModel",
                factory = UserProfileGitReposFeedViewModel.Factory(baseUser, accountViewModel.account),
            )
        return remember(feedViewModel) { listOf(GitReposProfileTab(feedViewModel)) }
    }

    // GitReplyEvent (kind 1622) is deprecated in favour of NIP-22 comments, but events already
    // on relays still arrive and still notify.
    @Suppress("DEPRECATION")
    override suspend fun composeNotification(
        account: Account,
        event: Event,
    ) = when (event) {
        is GitIssueEvent -> CodeNotificationComposer.compose(account, event)
        is GitPatchEvent -> CodeNotificationComposer.compose(account, event)
        is GitPullRequestEvent -> CodeNotificationComposer.compose(account, event)
        is GitPullRequestUpdateEvent -> CodeNotificationComposer.compose(account, event)
        is GitReplyEvent -> CodeNotificationComposer.compose(account, event)
        is GitStatusOpenEvent -> CodeNotificationComposer.compose(account, event)
        is GitStatusAppliedEvent -> CodeNotificationComposer.compose(account, event)
        is GitStatusClosedEvent -> CodeNotificationComposer.compose(account, event)
        is GitStatusDraftEvent -> CodeNotificationComposer.compose(account, event)
        else -> null
    }

    // A legacy NIP-34 reply (kind 1622) names the issue or patch it is in and its repository.
    @Suppress("DEPRECATION")
    override fun replyContextFor(event: Event): (@Composable (Note?, AccountViewModel, INav) -> Unit)? =
        if (event is GitReplyEvent) {
            { shownParent, accountViewModel, nav -> GitReplyContext(event, shownParent, accountViewModel, nav) }
        } else {
            null
        }
}

/**
 * A git issue's, patch's or PR's thread: statuses, PR updates, the rest of a series, renames and
 * review verdicts draw as timeline rows; cover notes leave it; resolved review threads start folded.
 */
object GitThreadParts : FeatureThreadParts {
    override fun isTimelineEvent(event: Event?) = isGitTimelineEvent(event)

    override fun isHiddenInThread(event: Event?) = isHiddenInGitThread(event)

    // A review thread an authorised member marked resolved (NIP-22 reply with `["l","resolved"]`),
    // as gitworkshop folds it.
    @Composable
    override fun collapsedByDefault(thread: List<Note>): Set<HexKey> {
        val rootEvent = thread.firstOrNull()?.event
        val gitAnnouncements = observeGitRepositoryAnnouncements(rootEvent)
        return remember(thread, rootEvent, gitAnnouncements) {
            if (rootEvent !is GitIssueEvent && rootEvent !is GitPatchEvent && rootEvent !is GitPullRequestEvent) {
                emptySet()
            } else {
                thread.mapNotNullTo(HashSet()) { note ->
                    val event = note.event as? CommentEvent
                    if (event != null && event.isGitThreadResolution() && LocalCache.gitAuthority.isMemberAt(event.pubKey, rootEvent, event.createdAt)) note.replyTo?.lastOrNull()?.idHex else null
                }
            }
        }
    }

    @Composable
    override fun TimelineRow(
        baseNote: Note,
        modifier: Modifier,
        background: Color,
        accountViewModel: AccountViewModel,
        nav: INav,
    ) = GitThreadTimelineRow(baseNote, modifier, background, accountViewModel, nav)
}

/** The profile's Repos tab: the owner's repository announcements, shown once any exist. */
private class GitReposProfileTab(
    val feedViewModel: UserProfileGitReposFeedViewModel,
) : FeatureProfileTab {
    override val key = "GitRepos"

    override val feeds = listOf(feedViewModel.feedState)

    @Composable
    override fun Watch() = WatchLifecycleAndUpdateModel(feedViewModel)

    // Most profiles have no repos: the tab only appears once the feed confirms any exist.
    @Composable
    override fun isVisible(): Boolean {
        val feedState by feedViewModel.feedState.feedContent.collectAsStateWithLifecycle()
        val loaded = (feedState as? FeedState.Loaded)?.feed?.collectAsStateWithLifecycle()?.value
        return !loaded?.list.isNullOrEmpty()
    }

    @Composable
    override fun Title() = Text(text = stringRes(GitRes.string.profile_tab_repos))

    @Composable
    override fun Page(
        accountViewModel: AccountViewModel,
        nav: INav,
    ) = TabGitRepos(feedViewModel, accountViewModel, nav)
}
