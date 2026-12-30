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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.feeds.FeedState
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.profile.apps.dal.UserProfileAppsFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.bookmarks.dal.UserProfileBookmarksFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.conversations.dal.UserProfileConversationsFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.followers.dal.UserProfileFollowersUserFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.follows.dal.UserProfileFollowsUserFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.gallery.dal.UserProfileGalleryFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.gitrepos.dal.UserProfileGitReposFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.header.apps.UserAppRecommendationsFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.lists.dal.UserProfileListsFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.mutual.dal.UserProfileMutualFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.newthreads.dal.UserProfileNewThreadsFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.pinnedNotes.dal.UserProfilePinnedNotesFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.reports.dal.UserProfileReportFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.ui.RelaysTabHeader
import com.vitorpamplona.amethyst.commons.profile.zaps.dal.UserProfileZapsViewModel
import com.vitorpamplona.amethyst.commons.relayClient.profile.UserProfileFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.relayClient.reqCommand.account.observeAccountIsHiddenUser
import com.vitorpamplona.amethyst.commons.relayClient.user.observeUserAssertionsFollowerCount
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.bookmarks_title
import com.vitorpamplona.amethyst.commons.resources.followed_tags
import com.vitorpamplona.amethyst.commons.resources.followers
import com.vitorpamplona.amethyst.commons.resources.following
import com.vitorpamplona.amethyst.commons.resources.gallery
import com.vitorpamplona.amethyst.commons.resources.mutual
import com.vitorpamplona.amethyst.commons.resources.notes
import com.vitorpamplona.amethyst.commons.resources.number_followers
import com.vitorpamplona.amethyst.commons.resources.number_following
import com.vitorpamplona.amethyst.commons.resources.profile_stat_zapped
import com.vitorpamplona.amethyst.commons.resources.profile_tab_apps
import com.vitorpamplona.amethyst.commons.resources.profile_tab_lists
import com.vitorpamplona.amethyst.commons.resources.profile_tab_more
import com.vitorpamplona.amethyst.commons.resources.profile_tab_repos
import com.vitorpamplona.amethyst.commons.resources.relays
import com.vitorpamplona.amethyst.commons.resources.replies
import com.vitorpamplona.amethyst.commons.resources.reports
import com.vitorpamplona.amethyst.commons.resources.zaps
import com.vitorpamplona.amethyst.commons.ui.components.RoundedDropdownMenu
import com.vitorpamplona.amethyst.commons.ui.components.RoundedMenuRow
import com.vitorpamplona.amethyst.commons.ui.components.RoundedMenuSection
import com.vitorpamplona.amethyst.commons.ui.components.keyboardTabs
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.feeds.BackToTopButton
import com.vitorpamplona.amethyst.commons.ui.feeds.BackToTopState
import com.vitorpamplona.amethyst.commons.ui.feeds.LocalBackToTop
import com.vitorpamplona.amethyst.commons.ui.feeds.WatchLifecycleAndUpdateModel
import com.vitorpamplona.amethyst.commons.ui.layouts.CappedScreenContent
import com.vitorpamplona.amethyst.commons.ui.layouts.FeedContentMaxWidth
import com.vitorpamplona.amethyst.commons.ui.layouts.WidthClass
import com.vitorpamplona.amethyst.commons.ui.layouts.widthClassOf
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarSize
import com.vitorpamplona.amethyst.commons.ui.platform.AppBottomBar
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.apps.TabApps
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.bookmarks.BookmarkTabHeader
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.bookmarks.TabBookmarks
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.conversations.TabNotesConversations
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.followers.FollowersTabHeader
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.followers.TabFollowers
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.follows.FollowTabHeader
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.follows.TabFollows
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.gallery.TabGallery
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.gitrepos.TabGitRepos
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.hashtags.FollowedTagsTabHeader
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.hashtags.TabFollowedTags
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.header.ProfileFollowedBy
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.header.ProfileHeader
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.header.ProfileStat
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.header.ProfileTopBar
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.lists.TabLists
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.mutual.TabMutualConversations
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.newthreads.TabNotesNewThreads
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.relays.TabRelays
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.reports.ReportsTabHeader
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.reports.TabReports
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.zaps.TabReceivedZaps
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.zaps.ZapTabHeader
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.DividerThickness
import com.vitorpamplona.amethyst.commons.ui.theme.Size18Modifier
import com.vitorpamplona.amethyst.commons.ui.theme.Size8dp
import com.vitorpamplona.amethyst.commons.util.showAmountInteger
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.UserExternalIdentitiesViewModel
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource

@Composable
fun ProfileScreen(
    userId: String?,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    if (userId == null) return

    var userBase by remember { mutableStateOf(LocalCache.getUserIfExists(userId)) }

    if (userBase == null) {
        LaunchedEffect(userId) {
            val newUserBase = LocalCache.checkGetOrCreateUser(userId)
            if (newUserBase != userBase) {
                userBase = newUserBase
            }
        }
    }

    userBase?.let {
        PrepareViewModels(
            baseUser = it,
            accountViewModel = accountViewModel,
            nav = nav,
        )
    }
}

@Composable
fun PrepareViewModels(
    baseUser: User,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val followsFeedViewModel: UserProfileFollowsUserFeedViewModel =
        rememberViewModel(
            key = baseUser.pubkeyHex + "UserProfileFollowsUserFeedViewModel",
            factory =
                UserProfileFollowsUserFeedViewModel.Factory(
                    baseUser,
                    accountViewModel.account,
                ),
        )

    val galleryFeedViewModel: UserProfileGalleryFeedViewModel =
        rememberViewModel(
            key = baseUser.pubkeyHex + "UserGalleryFeedViewModel",
            factory =
                UserProfileGalleryFeedViewModel.Factory(
                    baseUser,
                    accountViewModel.account,
                ),
        )

    val gitReposFeedViewModel: UserProfileGitReposFeedViewModel =
        rememberViewModel(
            key = baseUser.pubkeyHex + "UserProfileGitReposFeedViewModel",
            factory =
                UserProfileGitReposFeedViewModel.Factory(
                    baseUser,
                    accountViewModel.account,
                ),
        )

    val followersFeedViewModel: UserProfileFollowersUserFeedViewModel =
        rememberViewModel(
            key = baseUser.pubkeyHex + "UserProfileFollowersUserFeedViewModel",
            factory =
                UserProfileFollowersUserFeedViewModel.Factory(
                    baseUser,
                    accountViewModel.account,
                ),
        )

    val appRecommendations: UserAppRecommendationsFeedViewModel =
        rememberViewModel(
            key = baseUser.pubkeyHex + "UserAppRecommendationsFeedViewModel",
            factory = UserAppRecommendationsFeedViewModel.Factory(baseUser),
        )

    val externalIdentities: UserExternalIdentitiesViewModel =
        rememberViewModel(
            key = baseUser.pubkeyHex + "UserExternalIdentitiesViewModel",
            factory = UserExternalIdentitiesViewModel.Factory(baseUser),
        )

    val zapFeedViewModel: UserProfileZapsViewModel =
        rememberViewModel(
            key = baseUser.pubkeyHex + "UserProfileZapsFeedViewModel",
            factory =
                UserProfileZapsViewModel.Factory(baseUser, accountViewModel.account),
        )

    val threadsViewModel: UserProfileNewThreadsFeedViewModel =
        rememberViewModel(
            key = baseUser.pubkeyHex + "UserProfileNewThreadsFeedViewModel",
            factory =
                UserProfileNewThreadsFeedViewModel.Factory(
                    baseUser,
                    accountViewModel.account,
                ),
        )

    val repliesViewModel: UserProfileConversationsFeedViewModel =
        rememberViewModel(
            key = baseUser.pubkeyHex + "UserProfileConversationsFeedViewModel",
            factory =
                UserProfileConversationsFeedViewModel.Factory(
                    baseUser,
                    accountViewModel.account,
                ),
        )

    val mutualViewModel: UserProfileMutualFeedViewModel =
        rememberViewModel(
            key = baseUser.pubkeyHex + "UserProfileMutualFeedViewModel",
            factory =
                UserProfileMutualFeedViewModel.Factory(
                    baseUser,
                    accountViewModel.account,
                ),
        )

    val bookmarksFeedViewModel: UserProfileBookmarksFeedViewModel =
        rememberViewModel(
            key = baseUser.pubkeyHex + "UserProfileBookmarksFeedViewModel",
            factory =
                UserProfileBookmarksFeedViewModel.Factory(
                    baseUser,
                    accountViewModel.account,
                ),
        )

    val pinnedNotesFeedViewModel: UserProfilePinnedNotesFeedViewModel =
        rememberViewModel(
            key = baseUser.pubkeyHex + "UserProfilePinnedNotesFeedViewModel",
            factory =
                UserProfilePinnedNotesFeedViewModel.Factory(
                    baseUser,
                    accountViewModel.account,
                ),
        )

    val reportsFeedViewModel: UserProfileReportFeedViewModel =
        rememberViewModel(
            key = baseUser.pubkeyHex + "UserProfileReportFeedViewModel",
            factory =
                UserProfileReportFeedViewModel.Factory(
                    baseUser,
                    accountViewModel.account,
                ),
        )

    val appsFeedViewModel: UserProfileAppsFeedViewModel =
        rememberViewModel(
            key = baseUser.pubkeyHex + "UserProfileAppsFeedViewModel",
            factory =
                UserProfileAppsFeedViewModel.Factory(
                    baseUser,
                    accountViewModel.account,
                ),
        )

    val listsFeedViewModel: UserProfileListsFeedViewModel =
        rememberViewModel(
            key = baseUser.pubkeyHex + "UserProfileListsFeedViewModel",
            factory =
                UserProfileListsFeedViewModel.Factory(
                    baseUser,
                    accountViewModel.account,
                ),
        )

    ProfileScreen(
        baseUser = baseUser,
        threadsViewModel,
        repliesViewModel,
        mutualViewModel,
        followsFeedViewModel,
        followersFeedViewModel,
        appRecommendations,
        externalIdentities,
        zapFeedViewModel,
        bookmarksFeedViewModel,
        pinnedNotesFeedViewModel,
        galleryFeedViewModel,
        gitReposFeedViewModel,
        reportsFeedViewModel,
        appsFeedViewModel,
        listsFeedViewModel,
        accountViewModel = accountViewModel,
        nav = nav,
    )
}

/** The banner's height ([DrawBanner][com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.header.DrawBanner]): the bar turns solid once it has scrolled under it. */
private val BannerHeight = 150.dp

/** The identity column beside the feed on a wide pane. */
private val IdentityColumnWidth = 340.dp

/** Every feed and model the profile's header, tabs and pages read. */
@Stable
private class ProfileFeeds(
    val threads: UserProfileNewThreadsFeedViewModel,
    val replies: UserProfileConversationsFeedViewModel,
    val mutual: UserProfileMutualFeedViewModel,
    val follows: UserProfileFollowsUserFeedViewModel,
    val followers: UserProfileFollowersUserFeedViewModel,
    val appRecommendations: UserAppRecommendationsFeedViewModel,
    val externalIdentities: UserExternalIdentitiesViewModel,
    val zaps: UserProfileZapsViewModel,
    val bookmarks: UserProfileBookmarksFeedViewModel,
    val pinnedNotes: UserProfilePinnedNotesFeedViewModel,
    val gallery: UserProfileGalleryFeedViewModel,
    val gitRepos: UserProfileGitReposFeedViewModel,
    val reports: UserProfileReportFeedViewModel,
    val apps: UserProfileAppsFeedViewModel,
    val lists: UserProfileListsFeedViewModel,
)

/**
 * The tabs on show. [primary] get a tab of their own; [secondary] wait behind "More", so the row
 * fits a phone and a reading column without scrolling. The pager holds [all] in that order, so a
 * swipe past the last primary tab carries on into the secondary ones.
 */
@Immutable
private class ProfileTabs(
    val primary: List<ProfileTab>,
    val secondary: List<ProfileTab>,
) {
    val all: List<ProfileTab> = primary + secondary
}

@Composable
fun ProfileScreen(
    baseUser: User,
    threadsViewModel: UserProfileNewThreadsFeedViewModel,
    repliesViewModel: UserProfileConversationsFeedViewModel,
    mutualViewModel: UserProfileMutualFeedViewModel,
    followsFeedViewModel: UserProfileFollowsUserFeedViewModel,
    followersFeedViewModel: UserProfileFollowersUserFeedViewModel,
    appRecommendations: UserAppRecommendationsFeedViewModel,
    externalIdentities: UserExternalIdentitiesViewModel,
    zapFeedViewModel: UserProfileZapsViewModel,
    bookmarksFeedViewModel: UserProfileBookmarksFeedViewModel,
    pinnedNotesFeedViewModel: UserProfilePinnedNotesFeedViewModel,
    galleryFeedViewModel: UserProfileGalleryFeedViewModel,
    gitReposFeedViewModel: UserProfileGitReposFeedViewModel,
    reportsFeedViewModel: UserProfileReportFeedViewModel,
    appsFeedViewModel: UserProfileAppsFeedViewModel,
    listsFeedViewModel: UserProfileListsFeedViewModel,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val ui = accountViewModel.settings.uiSettingsFlow
    val showAppRecommendations by ui.showProfileAppRecommendations.collectAsStateWithLifecycle()
    val showFollowersFeed by ui.showProfileFollowersFeed.collectAsStateWithLifecycle()
    val showZapReceivedFeed by ui.showProfileZapReceivedFeed.collectAsStateWithLifecycle()

    WatchLifecycleAndUpdateModel(threadsViewModel)
    WatchLifecycleAndUpdateModel(repliesViewModel)
    WatchLifecycleAndUpdateModel(mutualViewModel)
    if (showAppRecommendations) {
        WatchLifecycleAndUpdateModel(appRecommendations)
    }
    WatchLifecycleAndUpdateModel(bookmarksFeedViewModel)
    WatchLifecycleAndUpdateModel(pinnedNotesFeedViewModel)
    WatchLifecycleAndUpdateModel(galleryFeedViewModel)
    WatchLifecycleAndUpdateModel(gitReposFeedViewModel)
    WatchLifecycleAndUpdateModel(appsFeedViewModel)
    WatchLifecycleAndUpdateModel(listsFeedViewModel)

    UserProfileFilterAssemblerSubscription(
        user = baseUser,
        loadFollowers = showFollowersFeed,
        loadZapsReceived = showZapReceivedFeed,
        assembler = accountViewModel.dataSources().profile,
        // The tabs that hold the posts and media it loads; they live and go with this screen.
        feeds =
            listOf(
                threadsViewModel.feedState,
                repliesViewModel.feedState,
                galleryFeedViewModel.feedState,
                gitReposFeedViewModel.feedState,
                appsFeedViewModel.feedState,
            ),
    )

    val feeds =
        remember(baseUser) {
            ProfileFeeds(
                threadsViewModel,
                repliesViewModel,
                mutualViewModel,
                followsFeedViewModel,
                followersFeedViewModel,
                appRecommendations,
                externalIdentities,
                zapFeedViewModel,
                bookmarksFeedViewModel,
                pinnedNotesFeedViewModel,
                galleryFeedViewModel,
                gitReposFeedViewModel,
                reportsFeedViewModel,
                appsFeedViewModel,
                listsFeedViewModel,
            )
        }

    val tabs = rememberProfileTabs(feeds, accountViewModel)

    // One pager for the screen's lifetime. Tabs come and go (settings toggles, the Repos tab
    // once the profile's repositories arrive), so pages are keyed by tab: the pager stays on the
    // tab the user is reading when one is inserted or removed before it, and neither the header
    // nor the pages' scroll positions are rebuilt.
    val pagerState = rememberPagerState(pageCount = { tabs.all.size })
    val coroutineScope = rememberCoroutineScope()
    val openTab: (ProfileTab) -> Unit =
        remember(tabs, pagerState) {
            { tab ->
                val index = tabs.all.indexOf(tab)
                if (index >= 0) coroutineScope.launch { pagerState.scrollToPage(index) }
            }
        }

    // Sized by the pane it gets, not the platform: a phone, a tablet's column and a desktop
    // window that leaves room for two columns each get the layout that fits.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (widthClassOf(maxWidth) == WidthClass.Expanded) {
            WideProfile(baseUser, feeds, tabs, pagerState, openTab, accountViewModel, nav)
        } else {
            CappedScreenContent {
                NarrowProfile(baseUser, feeds, tabs, pagerState, openTab, accountViewModel, nav)
            }
        }
    }
}

@Composable
private fun rememberProfileTabs(
    feeds: ProfileFeeds,
    accountViewModel: AccountViewModel,
): ProfileTabs {
    val ui = accountViewModel.settings.uiSettingsFlow
    val showFollowersTab by ui.showProfileFollowersFeed.collectAsStateWithLifecycle()
    val showZapsTab by ui.showProfileZapReceivedFeed.collectAsStateWithLifecycle()

    // Most profiles have no repos: the tab only appears once the feed confirms any exist.
    val gitReposFeedState by feeds.gitRepos.feedState.feedContent
        .collectAsStateWithLifecycle()
    val loadedGitRepos = (gitReposFeedState as? FeedState.Loaded)?.feed?.collectAsStateWithLifecycle()?.value
    val showGitReposTab = !loadedGitRepos?.list.isNullOrEmpty()

    // Same for people lists and follow packs: most profiles publish none.
    val listsFeedState by feeds.lists.feedState.feedContent
        .collectAsStateWithLifecycle()
    val loadedLists = (listsFeedState as? FeedState.Loaded)?.feed?.collectAsStateWithLifecycle()?.value
    val showListsTab = !loadedLists?.list.isNullOrEmpty()

    return remember(showFollowersTab, showZapsTab, showGitReposTab, showListsTab) {
        ProfileTabs(
            primary =
                buildList {
                    add(ProfileTab.Notes)
                    add(ProfileTab.Replies)
                    add(ProfileTab.Mutual)
                    add(ProfileTab.Gallery)
                    if (showZapsTab) add(ProfileTab.Zaps)
                },
            // Following and Followers open from the counts in the header too.
            secondary =
                buildList {
                    add(ProfileTab.Follows)
                    if (showFollowersTab) add(ProfileTab.Followers)
                    add(ProfileTab.Apps)
                    if (showGitReposTab) add(ProfileTab.GitRepos)
                    add(ProfileTab.Bookmarks)
                    if (showListsTab) add(ProfileTab.Lists)
                    add(ProfileTab.FollowedTags)
                    add(ProfileTab.Reports)
                    add(ProfileTab.Relays)
                },
        )
    }
}

/**
 * Phones and reading-column panes: the header scrolls away under the bar, which turns solid as
 * the banner leaves, and the tab row pins right below the bar.
 */
@Composable
private fun NarrowProfile(
    baseUser: User,
    feeds: ProfileFeeds,
    tabs: ProfileTabs,
    pagerState: PagerState,
    openTab: (ProfileTab) -> Unit,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val scrollState = rememberScrollState()
    val coroutineScope = rememberCoroutineScope()

    // The tabs' feeds report here. Going back to the top also brings the profile header back.
    val backToTop = remember { BackToTopState { coroutineScope.launch { scrollState.animateScrollTo(0) } } }

    // The header stops this far short of its end: the status bar and the bar under it.
    val density = LocalDensity.current
    val reservedTop = WindowInsets.statusBars.getTop(density) + with(density) { TopBarSize.roundToPx() }
    val bannerPx = with(density) { BannerHeight.roundToPx() }
    val solid by remember(scrollState, reservedTop, bannerPx) {
        derivedStateOf { scrollState.value > 0 && scrollState.value >= bannerPx - reservedTop }
    }

    Scaffold(
        topBar = {
            ProfileTopBar(baseUser, solid, accountViewModel, nav)
        },
        // Status-bar handling is done inside RenderSurface, but the bottom inset must stay:
        // when AppBottomBar renders nothing (pushed entries on phones, all large-screen
        // tiers) this inset is the only thing keeping content clear of the system nav bar.
        contentWindowInsets = WindowInsets.navigationBars,
        bottomBar = {
            AppBottomBar(
                Route.Profile(accountViewModel.userProfile().pubkeyHex),
                nav,
                accountViewModel,
            ) { route ->
                if (route is Route.Profile) {
                    coroutineScope.launch { scrollState.animateScrollTo(0) }
                } else {
                    nav.navBottomBar(route)
                }
            }
        },
        floatingActionButton = { BackToTopButton(backToTop) },
    ) { padding ->
        Box(modifier = Modifier.padding(bottom = padding.calculateBottomPadding())) {
            RenderSurface(scrollState, reservedTop) { tabRowModifier: Modifier, pagerModifier: Modifier ->
                CompositionLocalProvider(LocalBackToTop provides backToTop) {
                    Column {
                        ProfileHeader(baseUser, feeds.appRecommendations, feeds.externalIdentities, nav, accountViewModel) {
                            ProfileStats(baseUser, feeds, tabs, openTab, accountViewModel)
                        }
                        ProfileTabRow(baseUser, tabs, pagerState, feeds, accountViewModel, tabRowModifier)
                        ProfilePager(baseUser, tabs, pagerState, feeds, accountViewModel, nav, pagerModifier)
                    }
                }
            }
        }
    }
}

/**
 * Wide panes: who this is on the left, in a column of its own that scrolls on its own, and the
 * tabs and their feed on the right at the reading width. The identity stays in view while the
 * feed scrolls, and the pane's width goes to the profile instead of empty gutters.
 */
@Composable
private fun WideProfile(
    baseUser: User,
    feeds: ProfileFeeds,
    tabs: ProfileTabs,
    pagerState: PagerState,
    openTab: (ProfileTab) -> Unit,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val headerScroll = rememberScrollState()
    val backToTop = remember { BackToTopState() }

    val density = LocalDensity.current
    val reservedTop = WindowInsets.statusBars.getTop(density) + with(density) { TopBarSize.roundToPx() }
    val bannerPx = with(density) { BannerHeight.roundToPx() }
    val solid by remember(headerScroll, reservedTop, bannerPx) {
        derivedStateOf { headerScroll.value > 0 && headerScroll.value >= bannerPx - reservedTop }
    }

    Scaffold(
        contentWindowInsets = WindowInsets.navigationBars,
        bottomBar = {
            AppBottomBar(
                Route.Profile(accountViewModel.userProfile().pubkeyHex),
                nav,
                accountViewModel,
            ) { route ->
                if (route !is Route.Profile) nav.navBottomBar(route)
            }
        },
        floatingActionButton = { BackToTopButton(backToTop) },
    ) { padding ->
        Row(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(bottom = padding.calculateBottomPadding()),
            horizontalArrangement = Arrangement.Center,
        ) {
            Box(Modifier.width(IdentityColumnWidth).fillMaxHeight()) {
                Column(Modifier.fillMaxSize().verticalScroll(headerScroll)) {
                    ProfileHeader(baseUser, feeds.appRecommendations, feeds.externalIdentities, nav, accountViewModel) {
                        ProfileStats(baseUser, feeds, tabs, openTab, accountViewModel)
                    }
                    Spacer(Modifier.height(16.dp))
                }
                ProfileTopBar(baseUser, solid, accountViewModel, nav)
            }

            VerticalDivider(thickness = DividerThickness, modifier = Modifier.padding(horizontal = 12.dp))

            Column(
                Modifier
                    .widthIn(max = FeedContentMaxWidth)
                    .weight(1f, fill = false)
                    .fillMaxHeight()
                    .windowInsetsPadding(WindowInsets.statusBars),
            ) {
                CompositionLocalProvider(LocalBackToTop provides backToTop) {
                    ProfileTabRow(baseUser, tabs, pagerState, feeds, accountViewModel, Modifier)
                    ProfilePager(baseUser, tabs, pagerState, feeds, accountViewModel, nav, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun RenderSurface(
    scrollState: ScrollState,
    reservedTop: Int,
    content: @Composable (tabRowModifier: Modifier, pagerModifier: Modifier) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.background,
    ) {
        var columnSize by remember { mutableStateOf(IntSize.Zero) }
        var tabsSize by remember { mutableStateOf(IntSize.Zero) }

        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .onSizeChanged { columnSize = it },
        ) {
            val tabRowModifier = remember { Modifier.onSizeChanged { tabsSize = it } }

            // The page fills what is left under the pinned tab row, which itself sits under the
            // status bar and the bar: the column scrolls exactly the header's height less those,
            // so neither a drag on the header nor a fling from the page can push the tabs under
            // the bar.
            val pagerHeight = (columnSize.height - tabsSize.height - reservedTop).coerceAtLeast(0)
            val pagerModifier = with(LocalDensity.current) { Modifier.height(pagerHeight.toDp()) }

            Box(
                modifier =
                    remember(scrollState) {
                        Modifier
                            .keyboardVerticalScroll(scrollState)
                            .nestedScroll(HeaderFirstScrollConnection(scrollState))
                            .fillMaxHeight()
                    },
            ) {
                content(tabRowModifier, pagerModifier)
            }
        }
    }
}

/**
 * Scrolling the profile down collapses the header first, all the way the column can scroll, and
 * hands the rest of the delta to the page under it. Synchronous: the header moves in the same frame
 * as the drag or fling that asked for it, and only what it actually moved is reported consumed.
 */
internal class HeaderFirstScrollConnection(
    private val scrollState: ScrollState,
) : NestedScrollConnection {
    override fun onPreScroll(
        available: Offset,
        source: NestedScrollSource,
    ): Offset {
        if (available.y >= 0f) return Offset.Zero
        val room = (scrollState.maxValue - scrollState.value).toFloat()
        if (room <= 0f) return Offset.Zero
        val consumed = scrollState.dispatchRawDelta(minOf(-available.y, room))
        return Offset(0f, -consumed)
    }
}

/**
 * "1216 Following · 16.2k Followers · 322k zapped", each opening its tab, and under it the
 * followers the account follows ("Followed by …"): the line that tells a visitor how this person
 * connects to them. A count shows only once known, so the strip never reads "--".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileStats(
    baseUser: User,
    feeds: ProfileFeeds,
    tabs: ProfileTabs,
    openTab: (ProfileTab) -> Unit,
    accountViewModel: AccountViewModel,
) {
    val followCount by feeds.follows.followCount.collectAsStateWithLifecycle()
    val assertedFollowers by observeUserAssertionsFollowerCount(baseUser, accountViewModel)
    val localFollowers by feeds.followers.followerCount.collectAsStateWithLifecycle()
    val zapAmount by feeds.zaps.totalReceivedZaps.collectAsStateWithLifecycle()
    val allFollowers by feeds.followers.followersFlow.collectAsStateWithLifecycle()

    val followers =
        when {
            assertedFollowers != "--" -> assertedFollowers
            localFollowers > 0 -> localFollowers.toString()
            else -> null
        }
    val known =
        remember(allFollowers) {
            allFollowers.filter { it != baseUser && !accountViewModel.isLoggedUser(it) && accountViewModel.account.isFollowing(it) }
        }

    FlowRow(
        modifier = Modifier.padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (followCount > 0) {
            val number = followCount.toString()
            ProfileStat(stringRes(Res.string.number_following, number), number) { openTab(ProfileTab.Follows) }
        }
        if (followers != null) {
            val onClick = if (ProfileTab.Followers in tabs.all) ({ openTab(ProfileTab.Followers) }) else null
            ProfileStat(stringRes(Res.string.number_followers, followers), followers, onClick)
        }
        val zapped = showAmountInteger(zapAmount)
        if (zapped.isNotEmpty() && zapped != "0") {
            val onClick = if (ProfileTab.Zaps in tabs.all) ({ openTab(ProfileTab.Zaps) }) else null
            ProfileStat(stringRes(Res.string.profile_stat_zapped, zapped), zapped, onClick)
        }
    }

    // On your own profile everyone who follows you is "followed by" news already.
    if (!accountViewModel.isLoggedUser(baseUser)) {
        ProfileFollowedBy(known, accountViewModel)
    }
}

@Composable
private fun ProfileTabRow(
    baseUser: User,
    tabs: ProfileTabs,
    pagerState: PagerState,
    feeds: ProfileFeeds,
    accountViewModel: AccountViewModel,
    modifier: Modifier,
) {
    val coroutineScope = rememberCoroutineScope()
    val current = pagerState.currentPage
    val inSecondary = current >= tabs.primary.size

    SecondaryScrollableTabRow(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        selectedTabIndex = current.coerceAtMost(tabs.primary.size),
        edgePadding = Size8dp,
        modifier = modifier,
        divider = { HorizontalDivider(thickness = DividerThickness) },
    ) {
        tabs.primary.forEachIndexed { index, tab ->
            Tab(
                selected = current == index,
                onClick = { coroutineScope.launch { pagerState.animateScrollToPage(index) } },
                text = { ProfileTabLabel(tab, baseUser, feeds, accountViewModel) },
            )
        }

        if (tabs.secondary.isNotEmpty()) {
            var menuOpen by remember { mutableStateOf(false) }
            // The menu sits beside the tab, not in its label, so its rows keep the menu's own
            // text style instead of the tab's centered one.
            Box {
                Tab(
                    selected = inSecondary,
                    onClick = { menuOpen = true },
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // Reading a tab from the menu names it here, so the row says where you are.
                            val shown = tabs.all.getOrNull(current)
                            if (inSecondary && shown != null) {
                                ProfileTabLabel(shown, baseUser, feeds, accountViewModel)
                            } else {
                                Text(stringRes(Res.string.profile_tab_more))
                            }
                            Icon(
                                symbol = MaterialSymbols.ExpandMore,
                                contentDescription = null,
                                modifier = Size18Modifier,
                            )
                        }
                    },
                )

                RoundedDropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                ) {
                    RoundedMenuSection {
                        tabs.secondary.forEachIndexed { index, tab ->
                            val page = tabs.primary.size + index
                            RoundedMenuRow(
                                text = stringRes(tab.label).trim(),
                                checked = current == page,
                                onClick = {
                                    menuOpen = false
                                    // A jump, not a swipe: sliding past the pages between would
                                    // start every feed on the way.
                                    coroutineScope.launch { pagerState.scrollToPage(page) }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfilePager(
    baseUser: User,
    tabs: ProfileTabs,
    pagerState: PagerState,
    feeds: ProfileFeeds,
    accountViewModel: AccountViewModel,
    nav: INav,
    modifier: Modifier,
) {
    HorizontalPager(
        state = pagerState,
        modifier = modifier.keyboardTabs(pagerState),
        // The page count and this list can be a frame apart while a tab appears (Repos, Lists),
        // so a page past the list's end gets a placeholder key and nothing drawn.
        key = { page -> tabs.all.getOrNull(page)?.name ?: "page-$page" },
    ) { page ->
        tabs.all.getOrNull(page)?.let { tab ->
            CreateAndRenderPage(tab, baseUser, feeds, accountViewModel, nav)
        }
    }
}

private enum class ProfileTab(
    /** The tab's name without its count, as the "More" menu lists it. */
    val label: StringResource,
) {
    Notes(Res.string.notes),
    Replies(Res.string.replies),
    Mutual(Res.string.mutual),
    Gallery(Res.string.gallery),
    Apps(Res.string.profile_tab_apps),
    GitRepos(Res.string.profile_tab_repos),
    Follows(Res.string.following),
    Followers(Res.string.followers),
    Zaps(Res.string.zaps),
    Bookmarks(Res.string.bookmarks_title),
    Lists(Res.string.profile_tab_lists),
    FollowedTags(Res.string.followed_tags),
    Reports(Res.string.reports),
    Relays(Res.string.relays),
}

@Composable
private fun CreateAndRenderPage(
    tab: ProfileTab,
    baseUser: User,
    feeds: ProfileFeeds,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    UpdateThreadsAndRepliesWhenBlockUnblock(
        baseUser,
        feeds.threads,
        feeds.replies,
        accountViewModel,
    )

    val isHidden by observeAccountIsHiddenUser(accountViewModel.account, baseUser)

    when (tab) {
        ProfileTab.Notes -> {
            if (isHidden) {
                HiddenUserFeed(baseUser, accountViewModel, nav)
            } else {
                TabNotesNewThreads(feeds.threads, feeds.pinnedNotes, accountViewModel, nav)
            }
        }

        ProfileTab.Replies -> {
            if (isHidden) {
                HiddenUserFeed(baseUser, accountViewModel, nav)
            } else {
                TabNotesConversations(feeds.replies, accountViewModel, nav)
            }
        }

        ProfileTab.Mutual -> {
            TabMutualConversations(feeds.mutual, accountViewModel, nav)
        }

        ProfileTab.Gallery -> {
            TabGallery(feeds.gallery, accountViewModel, nav)
        }

        ProfileTab.Apps -> {
            TabApps(feeds.apps, accountViewModel, nav)
        }

        ProfileTab.GitRepos -> {
            TabGitRepos(feeds.gitRepos, accountViewModel, nav)
        }

        ProfileTab.Follows -> {
            TabFollows(feeds.follows, accountViewModel, nav)
        }

        ProfileTab.Followers -> {
            TabFollowers(feeds.followers, accountViewModel, nav)
        }

        ProfileTab.Zaps -> {
            TabReceivedZaps(baseUser, feeds.zaps, accountViewModel, nav)
        }

        ProfileTab.Bookmarks -> {
            TabBookmarks(feeds.bookmarks, accountViewModel, nav)
        }

        ProfileTab.Lists -> {
            TabLists(feeds.lists, accountViewModel, nav)
        }

        ProfileTab.FollowedTags -> {
            TabFollowedTags(baseUser, accountViewModel, nav)
        }

        ProfileTab.Reports -> {
            TabReports(baseUser, feeds.reports, accountViewModel, nav)
        }

        ProfileTab.Relays -> {
            TabRelays(baseUser, accountViewModel, nav)
        }
    }
}

@Composable
fun UpdateThreadsAndRepliesWhenBlockUnblock(
    baseUser: User,
    threadsViewModel: UserProfileNewThreadsFeedViewModel,
    repliesViewModel: UserProfileConversationsFeedViewModel,
    accountViewModel: AccountViewModel,
) {
    val isHidden by observeAccountIsHiddenUser(accountViewModel.account, baseUser)

    LaunchedEffect(key1 = isHidden) {
        threadsViewModel.invalidateData()
        repliesViewModel.invalidateData()
    }
}

/** A tab's title: its name, with its count where it has one. */
@Composable
private fun ProfileTabLabel(
    tab: ProfileTab,
    baseUser: User,
    feeds: ProfileFeeds,
    accountViewModel: AccountViewModel,
) {
    when (tab) {
        ProfileTab.Follows -> FollowTabHeader(feeds.follows, accountViewModel)
        ProfileTab.Followers -> FollowersTabHeader(baseUser, feeds.followers, accountViewModel)
        ProfileTab.Zaps -> ZapTabHeader(feeds.zaps, accountViewModel)
        ProfileTab.Bookmarks -> BookmarkTabHeader(baseUser, accountViewModel)
        ProfileTab.FollowedTags -> FollowedTagsTabHeader(baseUser, accountViewModel)
        ProfileTab.Reports -> ReportsTabHeader(baseUser, feeds.reports, accountViewModel)
        ProfileTab.Relays -> RelaysTabHeader()
        else -> Text(text = stringRes(tab.label).trim())
    }
}
