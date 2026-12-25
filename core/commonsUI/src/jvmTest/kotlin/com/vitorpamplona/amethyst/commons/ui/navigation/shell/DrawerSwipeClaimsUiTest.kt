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
package com.vitorpamplona.amethyst.commons.ui.navigation.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.ClaimDrawerSwipe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.DrawerSwipeClaims
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.LocalDrawerSwipeClaims
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The modal drawer as the shell wires it ([modalDrawerSwipeEnabled] over [DrawerSwipeClaims]): a
 * screen that claims its drags keeps a sideways-drifting scroll from opening the drawer.
 */
class DrawerSwipeClaimsUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val claims = DrawerSwipeClaims()
    private var claiming by mutableStateOf(false)
    private var drawerValue: DrawerValue = DrawerValue.Closed

    private fun setShell() {
        compose.setContent {
            val drawerState = rememberDrawerState(DrawerValue.Closed)
            drawerValue = drawerState.currentValue
            ModalNavigationDrawer(
                drawerState = drawerState,
                gesturesEnabled = modalDrawerSwipeEnabled(drawerState, contentOwnsDrags = claims.claimed, suspended = false),
                drawerContent = { ModalDrawerSheet { Text("drawer") } },
            ) {
                CompositionLocalProvider(LocalDrawerSwipeClaims provides claims) {
                    Box(Modifier.fillMaxSize().testTag(CONTENT)) {
                        if (claiming) ClaimDrawerSwipe()
                    }
                }
            }
        }
    }

    // A page scroll that drifts sideways: mostly down, and far enough right to pass touch slop.
    private fun scrollDriftingRight() {
        compose.onNodeWithTag(CONTENT).performTouchInput {
            swipe(Offset(width * 0.2f, height * 0.3f), Offset(width * 0.8f, height * 0.7f), durationMillis = 300)
        }
        compose.waitForIdle()
    }

    @Test
    fun unclaimedScreenLetsTheSwipeOpenTheDrawer() {
        setShell()
        scrollDriftingRight()
        assertEquals(DrawerValue.Open, drawerValue)
    }

    @Test
    fun claimedScreenKeepsTheDrawerClosed() {
        claiming = true
        setShell()
        compose.waitForIdle()
        assertTrue(claims.claimed)
        scrollDriftingRight()
        assertEquals(DrawerValue.Closed, drawerValue)
    }

    @Test
    fun claimEndsWhenTheScreenLeaves() {
        claiming = true
        setShell()
        compose.waitForIdle()
        assertTrue(claims.claimed)
        claiming = false
        compose.waitForIdle()
        assertFalse(claims.claimed)
        scrollDriftingRight()
        assertEquals(DrawerValue.Open, drawerValue)
    }

    private companion object {
        const val CONTENT = "content"
    }
}
