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
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.NavigationEventInput
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.vitorpamplona.amethyst.commons.model.navigation.NavBackStacks
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.ui.navigation.host.NavDestinations
import com.vitorpamplona.amethyst.commons.ui.navigation.host.NavigationHost
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composableFromEnd
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.Nav
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
 *
 * The back gesture itself is Compose's on iOS (`IosBackNavigationEventInput`, a
 * `UIScreenEdgePanGestureRecognizer` that is on only while the dispatcher has an enabled back
 * handler). [EdgeBackInput] stands in for it here: the same switch, the same events.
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

    /** iOS's edge-pan back input, as Compose wires it: on only while some back handler is enabled. */
    private class EdgeBackInput : NavigationEventInput() {
        var listening = false

        override fun onHasEnabledHandlersChanged(hasEnabledHandlers: Boolean) {
            listening = hasEnabledHandlers
        }

        fun swipeBack() {
            check(listening) { "the edge pan is off: no back handler is enabled" }
            dispatchOnBackStarted(NavigationEvent(touchX = 0f, touchY = 300f, progress = 0f, swipeEdge = NavigationEvent.EDGE_LEFT))
            dispatchOnBackProgressed(NavigationEvent(touchX = 300f, touchY = 300f, progress = 0.6f, swipeEdge = NavigationEvent.EDGE_LEFT))
            dispatchOnBackCompleted()
        }
    }

    private val edgeInput = EdgeBackInput()

    /** The shell's drawer wiring around the real [NavigationHost], with [edgeInput] as the platform's back gesture. */
    private fun setApp(nav: Nav) {
        val dispatcher = NavigationEventDispatcher().apply { addInput(edgeInput) }
        val backOwner =
            object : NavigationEventDispatcherOwner {
                override val navigationEventDispatcher = dispatcher
            }
        val viewModels =
            object : ViewModelStoreOwner {
                override val viewModelStore = ViewModelStore()
            }
        val destinations =
            NavDestinations().apply {
                composableFromEnd<Route.Home> { Box(Modifier.fillMaxSize()) { Text("home") } }
                composableFromEnd<Route.Settings> { Box(Modifier.fillMaxSize()) { Text("pushed") } }
            }
        compose.setContent {
            CompositionLocalProvider(
                LocalNavigationEventDispatcherOwner provides backOwner,
                LocalViewModelStoreOwner provides viewModels,
            ) {
                drawerValue = nav.drawerState.currentValue
                ModalNavigationDrawer(
                    drawerState = nav.drawerState,
                    gesturesEnabled =
                        modalDrawerSwipeEnabled(
                            nav.drawerState,
                            contentOwnsDrags = contentOwnsDrawerDrags(false, false, edgeSwipePopsScreens = true, onPushedScreen = nav.canPop()),
                            suspended = false,
                        ),
                    drawerContent = { ModalDrawerSheet { Text("drawer") } },
                ) {
                    Box(Modifier.fillMaxSize().testTag(CONTENT)) { NavigationHost(nav, destinations) }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun iosEdgeSwipeOnAPushedScreenGoesBack() {
        val nav = Nav(NavBackStacks(Route.Home), CoroutineScope(Dispatchers.Unconfined))
        setApp(nav)
        compose.runOnIdle { nav.stacks.push(Route.Settings) }
        compose.waitForIdle()
        assertTrue(edgeInput.listening, "a pushed screen turns the edge pan on")

        swipeInFromLeftEdge()
        assertEquals(DrawerValue.Closed, drawerValue, "the drawer left the swipe alone")

        compose.runOnIdle { edgeInput.swipeBack() }
        compose.waitForIdle()
        assertEquals(Route.Home, nav.currentRoute)
        assertFalse(edgeInput.listening, "back on the root, the edge pan is off again")
    }

    @Test
    fun iosEdgeSwipeOnARootScreenOpensTheDrawer() {
        val nav = Nav(NavBackStacks(Route.Home), CoroutineScope(Dispatchers.Unconfined))
        setApp(nav)
        // Nothing to go back to: the edge pan stays off, so it can't take the drawer's swipe.
        assertFalse(edgeInput.listening)

        swipeInFromLeftEdge()
        assertEquals(DrawerValue.Open, drawerValue)
        assertEquals(Route.Home, nav.currentRoute)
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
