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
package com.vitorpamplona.amethyst.commons.ui.navigation.dock

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.dock.DockLayout
import com.vitorpamplona.amethyst.commons.model.dock.DockLayoutPreferences
import com.vitorpamplona.amethyst.commons.model.dock.PanelId
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.dock_panel_assistant
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The dock's columns: added from the picker, closed, moved and focused by keyboard. */
@OptIn(ExperimentalCoroutinesApi::class)
class DockColumnCommandsTest {
    private class MemoryStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> = state

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences = transform(state.value).also { state.value = it }
    }

    private val account: AccountViewModel = mockk(relaxed = true)

    private fun spec(
        id: PanelId,
        hidesOn: Set<kotlin.reflect.KClass<out Route>> = emptySet(),
    ) = DockPanelSpec(id, MaterialSymbols.Home, Res.string.dock_panel_assistant, 360f, hidesOn = hidesOn, content = {})

    private val feed = spec(PanelId.NOTIFICATIONS, hidesOn = setOf(Route.Notification::class))

    private fun controller() = DockController(DockLayoutPreferences(MemoryStore(), CoroutineScope(UnconfinedTestDispatcher())), listOf(feed), account).apply { canDock = true }

    private fun DockController.routeOf(id: PanelId) = layout().screens[id]?.let(DockLayout::decodeRoute)

    @Test
    fun anAddedColumnGoesRightOfTheFocusedOneAndIsNotAddedTwice() {
        val dock = controller()
        val home = dock.addColumn(Route.Home)
        assertEquals(dock.layout().columns.lastIndex, dock.layout().locate(home)?.column, "nothing focused: at the outer edge")
        assertEquals(home, dock.focused, "the new column takes the focus")

        dock.focused = PanelId.NOTIFICATIONS
        val tag = dock.addColumn(Route.Hashtag("nostr"))
        assertEquals(1, dock.layout().locate(tag)?.column, "right of the feed's column")

        val columns = dock.layout().columns.size
        assertEquals(home, dock.addColumn(Route.Home))
        assertEquals(columns, dock.layout().columns.size)
    }

    @Test
    fun closingAColumnUnpinsItsScreensAndFoldsTheRest() {
        val dock = controller()
        val home = dock.addColumn(Route.Home)
        assertTrue(dock.closeFocusedColumn())
        assertNull(dock.layout().locate(home))
        assertNull(dock.focused)
        assertFalse(dock.closeFocusedColumn(), "nothing focused: nothing closes")

        dock.focused = PanelId.NOTIFICATIONS
        assertTrue(dock.closeFocusedColumn())
        assertNotNull(dock.layout().locate(PanelId.NOTIFICATIONS), "a panel of the platform folds, keeping its place")
        assertFalse(dock.layout().isOpen(PanelId.NOTIFICATIONS))
    }

    @Test
    fun movingAndFocusingColumns() {
        val dock = controller()
        val home = dock.addColumn(Route.Home)
        assertTrue(dock.moveFocusedColumn(-1))
        assertEquals(0, dock.layout().locate(home)?.column)
        assertEquals(Route.Home, dock.routeOf(home))

        dock.shownView = dock.layout().view(setOf(PanelId.NOTIFICATIONS, home))
        assertTrue(dock.focusColumn(1))
        assertEquals(PanelId.NOTIFICATIONS, dock.focused)
        assertEquals(PanelId.NOTIFICATIONS, dock.revealRequest?.second)
        assertFalse(dock.focusColumn(5))
    }

    @Test
    fun aPanelStepsOutWhereItsScreenIsAlreadyShown() {
        val dock = controller()
        assertEquals(emptySet(), panelsShownElsewhere(dock.panels, dock.layout(), Route.Home))
        assertEquals(setOf(PanelId.NOTIFICATIONS), panelsShownElsewhere(dock.panels, dock.layout(), Route.Notification()), "on its screen")

        val column = dock.addColumn(Route.Notification())
        assertEquals(setOf(PanelId.NOTIFICATIONS), panelsShownElsewhere(dock.panels, dock.layout(), Route.Home), "beside a Notifications column")

        dock.fold(column)
        assertEquals(emptySet(), panelsShownElsewhere(dock.panels, dock.layout(), Route.Home), "the column folded: the feed comes back")
    }
}
