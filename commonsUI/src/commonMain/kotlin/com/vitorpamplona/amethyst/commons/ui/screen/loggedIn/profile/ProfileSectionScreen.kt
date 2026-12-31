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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.profile.apps.dal.UserProfileAppsFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.bookmarks.dal.UserProfileBookmarksFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.followers.dal.UserProfileFollowersUserFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.follows.dal.UserProfileFollowsUserFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.gallery.dal.UserProfileGalleryFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.gitrepos.dal.UserProfileGitReposFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.lists.dal.UserProfileListsFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.reports.dal.UserProfileReportFeedViewModel
import com.vitorpamplona.amethyst.commons.profile.zaps.dal.UserProfileZapsViewModel
import com.vitorpamplona.amethyst.commons.relayClient.profile.UserProfileFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.relayClient.user.observeUserInfo
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.bookmarks_title
import com.vitorpamplona.amethyst.commons.resources.followed_tags
import com.vitorpamplona.amethyst.commons.resources.followers
import com.vitorpamplona.amethyst.commons.resources.following
import com.vitorpamplona.amethyst.commons.resources.gallery
import com.vitorpamplona.amethyst.commons.resources.profile_tab_apps
import com.vitorpamplona.amethyst.commons.resources.profile_tab_lists
import com.vitorpamplona.amethyst.commons.resources.profile_tab_repos
import com.vitorpamplona.amethyst.commons.resources.relays
import com.vitorpamplona.amethyst.commons.resources.reports
import com.vitorpamplona.amethyst.commons.resources.zaps
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.feeds.BackToTopButton
import com.vitorpamplona.amethyst.commons.ui.feeds.BackToTopState
import com.vitorpamplona.amethyst.commons.ui.feeds.LocalBackToTop
import com.vitorpamplona.amethyst.commons.ui.feeds.WatchLifecycleAndUpdateModel
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.apps.TabApps
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.bookmarks.TabBookmarks
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.followers.TabFollowers
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.follows.TabFollows
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.gallery.TabGallery
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.gitrepos.TabGitRepos
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.hashtags.TabFollowedTags
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.lists.TabLists
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.relays.TabRelays
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.reports.TabReports
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.zaps.TabReceivedZaps
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import org.jetbrains.compose.resources.StringResource

/**
 * The parts of a profile that open on a screen of their own, so the profile asks the relays for
 * none of them until someone wants to see one: the followers alone are one event per follower.
 */
enum class ProfileSection(
    val label: StringResource,
) {
    Gallery(Res.string.gallery),
    Follows(Res.string.following),
    Followers(Res.string.followers),
    Zaps(Res.string.zaps),
    Apps(Res.string.profile_tab_apps),
    GitRepos(Res.string.profile_tab_repos),
    Bookmarks(Res.string.bookmarks_title),
    Lists(Res.string.profile_tab_lists),
    FollowedTags(Res.string.followed_tags),
    Reports(Res.string.reports),
    Relays(Res.string.relays),
    ;

    fun route(user: User) = Route.ProfileSection(user.pubkeyHex, name)
}

@Composable
fun ProfileSectionScreen(
    userId: String,
    section: String,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val profileSection = ProfileSection.entries.firstOrNull { it.name == section } ?: return

    var userBase by remember { mutableStateOf(LocalCache.getUserIfExists(userId)) }

    if (userBase == null) {
        LaunchedEffect(userId) {
            userBase = LocalCache.checkGetOrCreateUser(userId)
        }
    }

    userBase?.let {
        ProfileSectionScreen(it, profileSection, accountViewModel, nav)
    }
}

@Composable
private fun ProfileSectionScreen(
    baseUser: User,
    section: ProfileSection,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val info by observeUserInfo(baseUser)
    val name = info?.info?.bestName() ?: baseUser.toBestDisplayName()
    val backToTop = remember { BackToTopState() }

    Scaffold(
        topBar = { TopBarWithBackButton("$name \u00B7 ${stringRes(section.label).trim()}", nav) },
        contentWindowInsets = WindowInsets.navigationBars,
        floatingActionButton = { BackToTopButton(backToTop) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            CompositionLocalProvider(LocalBackToTop provides backToTop) {
                SectionContent(baseUser, section, accountViewModel, nav)
            }
        }
    }
}

/** Builds only the model [section] shows, and asks the relays only for what it holds. */
@Composable
private fun SectionContent(
    user: User,
    section: ProfileSection,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val account = accountViewModel.account
    val assembler = accountViewModel.dataSources().profile
    val key = user.pubkeyHex + "Section" + section.name

    when (section) {
        ProfileSection.Gallery -> {
            val vm: UserProfileGalleryFeedViewModel = rememberViewModel(key, UserProfileGalleryFeedViewModel.Factory(user, account))
            WatchLifecycleAndUpdateModel(vm)
            UserProfileFilterAssemblerSubscription(user, false, false, assembler, listOf(vm.feedState), loadPosts = false)
            TabGallery(vm, accountViewModel, nav)
        }

        ProfileSection.Follows -> {
            val vm: UserProfileFollowsUserFeedViewModel = rememberViewModel(key, UserProfileFollowsUserFeedViewModel.Factory(user, account))
            OnlyMetadata(user, accountViewModel)
            TabFollows(vm, accountViewModel, nav)
        }

        ProfileSection.Followers -> {
            val vm: UserProfileFollowersUserFeedViewModel = rememberViewModel(key, UserProfileFollowersUserFeedViewModel.Factory(user, account))
            // The follows' lists come first, as the profile's "Followed by" already had them.
            val follows by account.kind3FollowList.flow.collectAsStateWithLifecycle()
            UserProfileFilterAssemblerSubscription(
                user,
                loadFollowers = true,
                loadZapsReceived = false,
                assembler = assembler,
                loadPosts = false,
                loadMedia = false,
                knownFollowers = follows.authors,
            )
            TabFollowers(vm, accountViewModel, nav)
        }

        ProfileSection.Zaps -> {
            val vm: UserProfileZapsViewModel = rememberViewModel(key, UserProfileZapsViewModel.Factory(user, account))
            UserProfileFilterAssemblerSubscription(user, false, true, assembler, loadPosts = false, loadMedia = false)
            TabReceivedZaps(user, vm, accountViewModel, nav)
        }

        ProfileSection.Apps -> {
            val vm: UserProfileAppsFeedViewModel = rememberViewModel(key, UserProfileAppsFeedViewModel.Factory(user, account))
            WatchLifecycleAndUpdateModel(vm)
            UserProfileFilterAssemblerSubscription(user, false, false, assembler, listOf(vm.feedState), loadMedia = false)
            TabApps(vm, accountViewModel, nav)
        }

        ProfileSection.GitRepos -> {
            val vm: UserProfileGitReposFeedViewModel = rememberViewModel(key, UserProfileGitReposFeedViewModel.Factory(user, account))
            WatchLifecycleAndUpdateModel(vm)
            UserProfileFilterAssemblerSubscription(user, false, false, assembler, listOf(vm.feedState), loadMedia = false)
            TabGitRepos(vm, accountViewModel, nav)
        }

        ProfileSection.Bookmarks -> {
            val vm: UserProfileBookmarksFeedViewModel = rememberViewModel(key, UserProfileBookmarksFeedViewModel.Factory(user, account))
            WatchLifecycleAndUpdateModel(vm)
            OnlyMetadata(user, accountViewModel)
            TabBookmarks(vm, accountViewModel, nav)
        }

        ProfileSection.Lists -> {
            val vm: UserProfileListsFeedViewModel = rememberViewModel(key, UserProfileListsFeedViewModel.Factory(user, account))
            WatchLifecycleAndUpdateModel(vm)
            OnlyMetadata(user, accountViewModel)
            TabLists(vm, accountViewModel, nav)
        }

        ProfileSection.FollowedTags -> {
            OnlyMetadata(user, accountViewModel)
            TabFollowedTags(user, accountViewModel, nav)
        }

        ProfileSection.Reports -> {
            val vm: UserProfileReportFeedViewModel = rememberViewModel(key, UserProfileReportFeedViewModel.Factory(user, account))
            OnlyMetadata(user, accountViewModel)
            TabReports(user, vm, accountViewModel, nav)
        }

        ProfileSection.Relays -> {
            OnlyMetadata(user, accountViewModel)
            TabRelays(user, accountViewModel, nav)
        }
    }
}

/** The profile's lists and relays, which every profile subscription carries, and nothing else. */
@Composable
private fun OnlyMetadata(
    user: User,
    accountViewModel: AccountViewModel,
) {
    UserProfileFilterAssemblerSubscription(
        user,
        loadFollowers = false,
        loadZapsReceived = false,
        assembler = accountViewModel.dataSources().profile,
        loadPosts = false,
        loadMedia = false,
    )
}
