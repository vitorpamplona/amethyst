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
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.ProfileShop
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.ProfileShopViewModel
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.browse.TabShop
import com.vitorpamplona.amethyst.commons.profile.conversations.dal.UserProfileConversationsFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.followers.dal.UserProfileFollowersUserFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.follows.dal.UserProfileFollowsUserFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.gitrepos.dal.UserProfileGitReposFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.header.apps.UserAppRecommendationsFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.lists.dal.UserProfileListsFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.mutual.dal.UserProfileMutualFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.newthreads.dal.UserProfileNewThreadsFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.pinnedNotes.dal.UserProfilePinnedNotesFeedViewModel
import com.vitorpamplona.amethyst.commons.relayClient.profile.UserProfileFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.relayClient.reqCommand.account.observeAccountIsHiddenUser
import com.vitorpamplona.amethyst.commons.relayClient.user.observeUserAssertionsFollowerCount
import com.vitorpamplona.amethyst.commons.relayClient.user.observeUserAssertionsZapAmount
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.followers
import com.vitorpamplona.amethyst.commons.resources.market_shop_tab
import com.vitorpamplona.amethyst.commons.resources.mutual
import com.vitorpamplona.amethyst.commons.resources.notes
import com.vitorpamplona.amethyst.commons.resources.number_followers
import com.vitorpamplona.amethyst.commons.resources.number_following
import com.vitorpamplona.amethyst.commons.resources.profile_stat_zapped
import com.vitorpamplona.amethyst.commons.resources.profile_tab_more
import com.vitorpamplona.amethyst.commons.resources.replies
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
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.conversations.TabNotesConversations
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.header.ProfileFollowedBy
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.header.ProfileHeader
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.header.ProfileStat
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.header.ProfileTopBar
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.mutual.TabMutualConversations
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.newthreads.TabNotesNewThreads
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.DividerThickness
import com.vitorpamplona.amethyst.commons.ui.theme.Size18Modifier
import com.vitorpamplona.amethyst.commons.ui.theme.Size8dp
import com.vitorpamplona.amethyst.commons.util.showAmountInteger
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.UserExternalIdentitiesViewModel
import com.vitorpamplona.quartz.utils.BigDecimal
import kotlinx.coroutines.flow.StateFlow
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

    val pinnedNotesFeedViewModel: UserProfilePinnedNotesFeedViewModel =
        rememberViewModel(
            key = baseUser.pubkeyHex + "UserProfilePinnedNotesFeedViewModel",
            factory =
                UserProfilePinnedNotesFeedViewModel.Factory(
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
        pinnedNotesFeedViewModel,
        gitReposFeedViewModel,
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
    val pinnedNotes: UserProfilePinnedNotesFeedViewModel,
    val gitRepos: UserProfileGitReposFeedViewModel,
    val lists: UserProfileListsFeedViewModel,
    val shop: StateFlow<ProfileShop>,
)

/**
 * The tabs on show. [all] are the notes, swiped between in the pager; [sections] wait behind
 * "More", each on a screen of its own, so the profile loads none of them until one is opened.
 */
@Immutable
private class ProfileTabs(
    val all: List<ProfileTab>,
    val sections: List<ProfileSection>,
)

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
    pinnedNotesFeedViewModel: UserProfilePinnedNotesFeedViewModel,
    gitReposFeedViewModel: UserProfileGitReposFeedViewModel,
    listsFeedViewModel: UserProfileListsFeedViewModel,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val ui = accountViewModel.settings.uiSettingsFlow
    val showAppRecommendations by ui.showProfileAppRecommendations.collectAsStateWithLifecycle()

    WatchLifecycleAndUpdateModel(threadsViewModel)
    WatchLifecycleAndUpdateModel(repliesViewModel)
    WatchLifecycleAndUpdateModel(mutualViewModel)
    if (showAppRecommendations) {
        WatchLifecycleAndUpdateModel(appRecommendations)
    }
    WatchLifecycleAndUpdateModel(pinnedNotesFeedViewModel)
    WatchLifecycleAndUpdateModel(gitReposFeedViewModel)
    WatchLifecycleAndUpdateModel(listsFeedViewModel)

    // The notes, and of the followers only those the account follows ("Followed by"). Media,
    // zaps and the full follower list wait for their own screens (ProfileSectionScreen).
    val myFollows by accountViewModel.account.kind3FollowList.flow
        .collectAsStateWithLifecycle()
    // Off with the followers feed, as the full list was before it (a setting for metered links).
    val showFollowers by ui.showProfileFollowersFeed.collectAsStateWithLifecycle()
    val knownFollowers = if (!showFollowers || accountViewModel.isLoggedUser(baseUser)) emptySet() else myFollows.authors

    UserProfileFilterAssemblerSubscription(
        user = baseUser,
        loadFollowers = false,
        loadZapsReceived = false,
        assembler = accountViewModel.dataSources().profile,
        // The tabs that hold the posts it loads; they live and go with this screen.
        feeds =
            listOf(
                threadsViewModel.feedState,
                repliesViewModel.feedState,
                gitReposFeedViewModel.feedState,
            ),
        loadMedia = false,
        knownFollowers = knownFollowers,
        // Their cursors outlive a new key, so following someone asks only for that person's list.
        followersHeldBy = followersFeedViewModel,
    )

    val shopViewModel: ProfileShopViewModel = rememberViewModel(key = baseUser.pubkeyHex + "ProfileShopViewModel") { ProfileShopViewModel(baseUser.pubkeyHex) }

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
                pinnedNotesFeedViewModel,
                gitReposFeedViewModel,
                listsFeedViewModel,
                shopViewModel.shop,
            )
        }

    val tabs = rememberProfileTabs(feeds, accountViewModel)

    // One pager for the screen's lifetime. Tabs come and go (settings toggles, the Repos tab
    // once the profile's repositories arrive), so pages are keyed by tab: the pager stays on the
    // tab the user is reading when one is inserted or removed before it, and neither the header
    // nor the pages' scroll positions are rebuilt.
    val pagerState = rememberPagerState(pageCount = { tabs.all.size })
    val openSection: (ProfileSection) -> Unit = remember(baseUser, nav) { { nav.nav(it.route(baseUser)) } }

    // Sized by the pane it gets, not the platform: a phone, a tablet's column and a desktop
    // window that leaves room for two columns each get the layout that fits.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (widthClassOf(maxWidth) == WidthClass.Expanded) {
            WideProfile(baseUser, feeds, tabs, pagerState, openSection, accountViewModel, nav)
        } else {
            CappedScreenContent {
                NarrowProfile(baseUser, feeds, tabs, pagerState, openSection, accountViewModel, nav)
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

    // And a shop: most people sell nothing. What they sell came with their notes, so it is a tab.
    val shop by feeds.shop.collectAsStateWithLifecycle()
    val showShopTab = !shop.isEmpty

    return remember(showFollowersTab, showZapsTab, showGitReposTab, showListsTab, showShopTab) {
        ProfileTabs(
            all =
                buildList {
                    add(ProfileTab.Notes)
                    add(ProfileTab.Replies)
                    add(ProfileTab.Mutual)
                    if (showShopTab) add(ProfileTab.Shop)
                },
            // Following and Followers open from the counts in the header too.
            sections =
                buildList {
                    add(ProfileSection.Gallery)
                    if (showZapsTab) add(ProfileSection.Zaps)
                    add(ProfileSection.Follows)
                    if (showFollowersTab) add(ProfileSection.Followers)
                    add(ProfileSection.Apps)
                    if (showGitReposTab) add(ProfileSection.GitRepos)
                    add(ProfileSection.Bookmarks)
                    if (showListsTab) add(ProfileSection.Lists)
                    add(ProfileSection.FollowedTags)
                    add(ProfileSection.Reports)
                    add(ProfileSection.Relays)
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
    openSection: (ProfileSection) -> Unit,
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
                            ProfileStats(baseUser, feeds, tabs, openSection, accountViewModel, nav)
                        }
                        ProfileTabRow(tabs, pagerState, openSection, tabRowModifier)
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
    openSection: (ProfileSection) -> Unit,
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
                        ProfileStats(baseUser, feeds, tabs, openSection, accountViewModel, nav)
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
                    ProfileTabRow(tabs, pagerState, openSection, Modifier)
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
 * "1216 Following · 16.2k Followers · 322k zapped", each opening its screen, and under it the
 * followers the account follows ("Followed by …"): the line that tells a visitor how this person
 * connects to them. Followers and zaps come from the NIP-85 cards the account trusts, never from
 * counting events here (a follower count needs every follower's list); without a card they don't
 * show. A count shows only once known, so the strip never reads "--".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileStats(
    baseUser: User,
    feeds: ProfileFeeds,
    tabs: ProfileTabs,
    openSection: (ProfileSection) -> Unit,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val followCount by feeds.follows.followCount.collectAsStateWithLifecycle()
    val assertedFollowers by observeUserAssertionsFollowerCount(baseUser, accountViewModel)
    val zapAmount by observeUserAssertionsZapAmount(baseUser, accountViewModel)
    val known by feeds.followers.knownFollowersFlow.collectAsStateWithLifecycle()

    val followers = assertedFollowers.takeIf { it != "--" }

    FlowRow(
        modifier = Modifier.padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (followCount > 0) {
            val number = followCount.toString()
            ProfileStat(stringRes(Res.string.number_following, number), number) { openSection(ProfileSection.Follows) }
        }
        val showFollowers = ProfileSection.Followers in tabs.sections
        if (followers != null) {
            val onClick = if (showFollowers) ({ openSection(ProfileSection.Followers) }) else null
            ProfileStat(stringRes(Res.string.number_followers, followers), followers, onClick)
        }
        zapAmount?.let { sats ->
            val zapped = showAmountInteger(BigDecimal(sats))
            val onClick = if (ProfileSection.Zaps in tabs.sections) ({ openSection(ProfileSection.Zaps) }) else null
            ProfileStat(stringRes(Res.string.profile_stat_zapped, zapped), zapped, onClick)
        }
    }

    // On your own profile everyone who follows you is "followed by" news already. The Followers
    // screen starts from these same people: their lists are in memory by the time it opens.
    if (!accountViewModel.isLoggedUser(baseUser)) {
        ProfileFollowedBy(known, accountViewModel)
    }
}

@Composable
private fun ProfileTabRow(
    tabs: ProfileTabs,
    pagerState: PagerState,
    openSection: (ProfileSection) -> Unit,
    modifier: Modifier,
) {
    val coroutineScope = rememberCoroutineScope()
    val current = pagerState.currentPage

    SecondaryScrollableTabRow(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        selectedTabIndex = current.coerceAtMost(tabs.all.size - 1),
        edgePadding = Size8dp,
        modifier = modifier,
        divider = { HorizontalDivider(thickness = DividerThickness) },
    ) {
        tabs.all.forEachIndexed { index, tab ->
            Tab(
                selected = current == index,
                onClick = { coroutineScope.launch { pagerState.animateScrollToPage(index) } },
                text = { ProfileTabLabel(tab) },
            )
        }

        if (tabs.sections.isNotEmpty()) {
            var menuOpen by remember { mutableStateOf(false) }
            // The menu sits beside the tab, not in its label, so its rows keep the menu's own
            // text style instead of the tab's centered one.
            Box {
                Tab(
                    selected = false,
                    onClick = { menuOpen = true },
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringRes(Res.string.profile_tab_more))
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
                        tabs.sections.forEach { section ->
                            RoundedMenuRow(
                                text = stringRes(section.label).trim(),
                                onClick = {
                                    menuOpen = false
                                    openSection(section)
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
    val label: StringResource,
) {
    Notes(Res.string.notes),
    Replies(Res.string.replies),
    Mutual(Res.string.mutual),
    Shop(Res.string.market_shop_tab),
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

        ProfileTab.Shop -> {
            val shop by feeds.shop.collectAsStateWithLifecycle()
            if (isHidden) HiddenUserFeed(baseUser, accountViewModel, nav) else TabShop(shop, accountViewModel, nav)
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

/** A tab's title. */
@Composable
private fun ProfileTabLabel(tab: ProfileTab) {
    Text(text = stringRes(tab.label).trim())
}
