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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.header

import androidx.compose.foundation.layout.Row
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.UserActionOptions
import com.vitorpamplona.amethyst.commons.ui.note.WatchUserFollows
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.AfterClass
import org.junit.BeforeClass
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProfileActionsSelfUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val otherUser = LocalCache.getOrCreateUser("a".repeat(64))

    private fun hasText(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun hasContentDescription(desc: String) = compose.onAllNodesWithContentDescription(desc).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun ownProfileActionsShowsEditProfileAndHidesFollowAndListButtons() {
        val nav = mockk<INav>(relaxed = true)
        compose.setContent {
            val accountViewModel = mockAccountViewModel()
            AmethystPreviewTheme(dark = false) {
                Row {
                    ProfileActions(
                        baseUser = accountViewModel.userProfile(),
                        accountViewModel = accountViewModel,
                        nav = nav,
                    )
                }
            }
        }
        compose.waitForIdle()

        assertTrue(hasText("Edit Profile"))
        assertTrue(hasContentDescription("Send a Direct Message"))
        assertFalse(hasText("Follow"))
        assertFalse(hasText("Unfollow"))
        assertFalse(hasText("Follow Back"))
        assertFalse(hasContentDescription("Manage Lists"))
    }

    @Test
    fun otherProfileActionsShowsFollowAndListButtonsWithoutEditProfile() {
        val nav = mockk<INav>(relaxed = true)
        compose.setContent {
            val accountViewModel = mockAccountViewModel()
            AmethystPreviewTheme(dark = false) {
                Row {
                    ProfileActions(
                        baseUser = otherUser,
                        accountViewModel = accountViewModel,
                        nav = nav,
                    )
                }
            }
        }
        compose.waitForIdle()

        assertFalse(hasText("Edit Profile"))
        assertTrue(hasText("Follow") || hasText("Unfollow") || hasText("Follow Back"))
    }

    @Test
    fun userActionOptionsHidesFollowButtonsForSelf() {
        val nav = mockk<INav>(relaxed = true)
        compose.setContent {
            val accountViewModel = mockAccountViewModel()
            AmethystPreviewTheme(dark = false) {
                Row {
                    UserActionOptions(
                        baseAuthor = accountViewModel.userProfile(),
                        accountViewModel = accountViewModel,
                        nav = nav,
                    )
                }
            }
        }
        compose.waitForIdle()

        assertFalse(hasText("Follow"))
        assertFalse(hasText("Unfollow"))
    }

    @Test
    fun ownAvatarKeepsFollowingBadgeWithoutSelfInKind3() {
        var ownBadge: Boolean? = null
        var otherBadge: Boolean? = null
        compose.setContent {
            val accountViewModel = mockAccountViewModel()
            // The mock account has no self entry in its kind 3.
            assertFalse(
                accountViewModel.account.kind3FollowList.flow.value.authors
                    .contains(accountViewModel.userProfile().pubkeyHex),
            )
            WatchUserFollows(accountViewModel.userProfile().pubkeyHex, accountViewModel) { ownBadge = it }
            WatchUserFollows(otherUser.pubkeyHex, accountViewModel) { otherBadge = it }
        }
        compose.waitForIdle()

        assertEquals(true, ownBadge)
        assertEquals(false, otherBadge)
    }

    @Test
    fun ownProfileMenuOffersShowMyPostsToggleAndNoModeration() {
        compose.setContent {
            val accountViewModel = mockAccountViewModel()
            AmethystPreviewTheme(dark = false) {
                UserProfileDropDownMenu(
                    user = accountViewModel.userProfile(),
                    popupExpanded = true,
                    onDismiss = {},
                    accountViewModel = accountViewModel,
                )
            }
        }
        compose.waitForIdle()

        assertTrue(hasText("Show my posts in Home"))
        assertFalse(hasText("Hide my posts in Home"))
        assertFalse(hasText("Edit nickname"))
    }

    @Test
    fun otherProfileMenuHasNoShowMyPostsToggle() {
        compose.setContent {
            val accountViewModel = mockAccountViewModel()
            AmethystPreviewTheme(dark = false) {
                UserProfileDropDownMenu(
                    user = otherUser,
                    popupExpanded = true,
                    onDismiss = {},
                    accountViewModel = accountViewModel,
                )
            }
        }
        compose.waitForIdle()

        assertFalse(hasText("Show my posts in Home"))
        assertFalse(hasText("Hide my posts in Home"))
    }

    companion object {
        @OptIn(ExperimentalCoroutinesApi::class)
        @BeforeClass
        @JvmStatic
        fun setupMain() {
            Dispatchers.setMain(UnconfinedTestDispatcher())
        }

        @OptIn(ExperimentalCoroutinesApi::class)
        @AfterClass
        @JvmStatic
        fun tearDownMain() {
            Dispatchers.resetMain()
        }
    }
}
