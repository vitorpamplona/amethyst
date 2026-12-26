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
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * On iOS the swipe in from the left edge is back. On a pushed screen (a Thread) it used to open
 * the drawer instead, because the drawer took every swipe outside the tab pagers. Where the
 * platform's edge swipe is back ([contentOwnsDrawerDrags]'s `edgeSwipePopsScreens`), a pushed
 * screen keeps the drawer closed so the back gesture pops it; root screens still open the drawer.
 */
class DrawerEdgeSwipeBackUiTest {
    @get:Rule
    val compose = createComposeRule()

    private var drawerValue: DrawerValue = DrawerValue.Closed

    private fun setShell(
        edgeSwipePopsScreens: Boolean,
        onPushedScreen: Boolean,
    ) {
        compose.setContent {
            val drawerState = rememberDrawerState(DrawerValue.Closed)
            drawerValue = drawerState.currentValue
            ModalNavigationDrawer(
                drawerState = drawerState,
                gesturesEnabled =
                    modalDrawerSwipeEnabled(
                        drawerState,
                        contentOwnsDrags = contentOwnsDrawerDrags(false, false, edgeSwipePopsScreens, onPushedScreen),
                        suspended = false,
                    ),
                drawerContent = { ModalDrawerSheet { Text("drawer") } },
            ) {
                Box(Modifier.fillMaxSize().testTag(CONTENT))
            }
        }
    }

    private fun swipeInFromLeftEdge() {
        compose.onNodeWithTag(CONTENT).performTouchInput {
            swipe(Offset(1f, height * 0.5f), Offset(width * 0.7f, height * 0.5f), durationMillis = 300)
        }
        compose.waitForIdle()
    }

    @Test
    fun iosPushedScreenLeavesTheEdgeSwipeToBack() {
        setShell(edgeSwipePopsScreens = true, onPushedScreen = true)
        swipeInFromLeftEdge()
        assertEquals(DrawerValue.Closed, drawerValue)
    }

    @Test
    fun iosRootScreenStillOpensTheDrawer() {
        setShell(edgeSwipePopsScreens = true, onPushedScreen = false)
        swipeInFromLeftEdge()
        assertEquals(DrawerValue.Open, drawerValue)
    }

    @Test
    fun otherPlatformsKeepTheDrawerSwipeOnPushedScreens() {
        setShell(edgeSwipePopsScreens = false, onPushedScreen = true)
        swipeInFromLeftEdge()
        assertEquals(DrawerValue.Open, drawerValue)
    }

    @Test
    fun ownership() {
        assertTrue(contentOwnsDrawerDrags(isTabPagerRoute = true, claimed = false, edgeSwipePopsScreens = false, onPushedScreen = false))
        assertTrue(contentOwnsDrawerDrags(isTabPagerRoute = false, claimed = true, edgeSwipePopsScreens = false, onPushedScreen = false))
        assertTrue(contentOwnsDrawerDrags(isTabPagerRoute = false, claimed = false, edgeSwipePopsScreens = true, onPushedScreen = true))
        assertFalse(contentOwnsDrawerDrags(isTabPagerRoute = false, claimed = false, edgeSwipePopsScreens = true, onPushedScreen = false))
        assertFalse(contentOwnsDrawerDrags(isTabPagerRoute = false, claimed = false, edgeSwipePopsScreens = false, onPushedScreen = true))
    }

    private companion object {
        const val CONTENT = "content"
    }
}
