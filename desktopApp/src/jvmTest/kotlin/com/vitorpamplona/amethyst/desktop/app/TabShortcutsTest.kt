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
package com.vitorpamplona.amethyst.desktop.app

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import com.vitorpamplona.amethyst.commons.model.navigation.NavArrangement
import com.vitorpamplona.amethyst.commons.model.navigation.NavBackStacks
import com.vitorpamplona.amethyst.commons.model.navigation.NavRequest
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.navigation.TabsModel
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.Nav
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Cmd/Ctrl with a digit: the tab in that place in the tabs layout, a section in every other. */
class TabShortcutsTest {
    private val digits = listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine)

    private fun plain(
        key: Key,
        tabs: Boolean,
        singleScreen: Boolean = tabs,
    ) = commandFor(key, shift = false, alt = false, tabs = tabs, singleScreen = singleScreen)

    @Test
    fun inTheTabsLayoutTheDigitsSelectTabsByPlaceAndNineTheLast() {
        val expected =
            listOf(
                Command.SELECT_TAB_1,
                Command.SELECT_TAB_2,
                Command.SELECT_TAB_3,
                Command.SELECT_TAB_4,
                Command.SELECT_TAB_5,
                Command.SELECT_TAB_6,
                Command.SELECT_TAB_7,
                Command.SELECT_TAB_8,
                Command.SELECT_LAST_TAB,
            )
        assertEquals(expected, digits.map { plain(it, tabs = true) })
    }

    @Test
    fun outsideTheTabsLayoutTheDigitsKeepTheSections() {
        // The bar, drawer and dock layouts, and the windows layout (single screens, no tab strip).
        for (singleScreen in listOf(false, true)) {
            assertEquals(Command.HOME, plain(Key.One, tabs = false, singleScreen = singleScreen))
            assertEquals(Command.MESSAGES, plain(Key.Two, tabs = false, singleScreen = singleScreen))
            assertEquals(Command.NOTIFICATIONS, plain(Key.Three, tabs = false, singleScreen = singleScreen))
            assertNull(plain(Key.Four, tabs = false, singleScreen = singleScreen))
            assertNull(plain(Key.Nine, tabs = false, singleScreen = singleScreen))
        }
    }

    @Test
    fun theDigitsWithShiftOrAltKeepTheirPanelsAndColumns() {
        assertEquals(Command.TOGGLE_NOTIFICATIONS_PANEL, commandFor(Key.One, shift = true, alt = false, tabs = true, singleScreen = true))
        assertEquals(Command.FOCUS_COLUMN_2, commandFor(Key.Two, shift = false, alt = true, tabs = true, singleScreen = true))
    }

    @Test
    fun theTabAndWindowCommandsStillTakeTAndW() {
        assertEquals(Command.NEW_TAB, commandFor(Key.T, shift = false, alt = false, tabs = true, singleScreen = true))
        assertEquals(Command.ADD_COLUMN, commandFor(Key.T, shift = false, alt = false, tabs = false, singleScreen = false))
        assertEquals(Command.CLOSE_TAB, commandFor(Key.W, shift = false, alt = false, tabs = false, singleScreen = true))
    }

    @Test
    fun aDigitPastTheLastTabSelectsNothingAndNineAlwaysTheLast() {
        assertEquals(0, tabIndex(0, 3))
        assertEquals(2, tabIndex(2, 3))
        assertNull(tabIndex(3, 3))
        assertNull(tabIndex(7, 3))
        assertEquals(2, tabIndex(LAST_TAB, 3))
        assertEquals(11, tabIndex(LAST_TAB, 12))
        assertNull(tabIndex(0, 0))
        assertNull(tabIndex(LAST_TAB, 0))
    }

    /** A tabs layout of Home and three notes, and the navigator the window's keys go through. */
    private fun tabs(): Pair<DesktopNavigator, TabsModel> {
        val stacks = NavBackStacks(Route.Home).apply { changeArrangement(NavArrangement.TABS) }
        listOf("a", "b", "c").forEach { stacks.open(NavRequest(Route.Note(it), forceNew = true)) }
        val dir = Files.createTempDirectory("tabs").toFile().apply { deleteOnExit() }
        val navigator = DesktopNavigator(DesktopWindowManager { File(dir, "sizes.json") })
        navigator.nav = Nav(stacks, CoroutineScope(Dispatchers.Unconfined))
        return navigator to stacks.model as TabsModel
    }

    /** Cmd with [key] on macOS, Ctrl elsewhere: a key-down as the window gets it. */
    @OptIn(InternalComposeUiApi::class)
    private fun primaryWith(key: Key): KeyEvent {
        val mac = System.getProperty("os.name").startsWith("Mac")
        return KeyEvent(key, KeyEventType.KeyDown, isCtrlPressed = !mac, isMetaPressed = mac)
    }

    @Test
    fun theWindowsKeysSelectTheTabInThatPlaceAndNineTheLast() {
        val (navigator, model) = tabs()
        val strip = model.strip()
        assertEquals(4, strip.size)

        assertTrue(navigator.handleShortcut(primaryWith(Key.Two), onQuit = {}))
        assertEquals(strip[1].id, model.top.id)
        assertTrue(navigator.handleShortcut(primaryWith(Key.One), onQuit = {}))
        assertEquals(strip[0].id, model.top.id)
        assertTrue(navigator.handleShortcut(primaryWith(Key.Nine), onQuit = {}))
        assertEquals(strip[3].id, model.top.id)
        assertTrue(navigator.handleShortcut(primaryWith(Key.Three), onQuit = {}))
        assertEquals(strip[2].id, model.top.id)
    }

    @Test
    fun aDigitPastTheLastTabLeavesTheKeyAndTheTabAlone() {
        val (navigator, model) = tabs()
        val before = model.top.id

        assertFalse(navigator.handleShortcut(primaryWith(Key.Six), onQuit = {}))
        assertEquals(before, model.top.id)
    }
}
