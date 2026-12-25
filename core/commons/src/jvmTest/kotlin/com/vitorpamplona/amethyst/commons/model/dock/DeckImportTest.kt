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
package com.vitorpamplona.amethyst.commons.model.dock

import com.vitorpamplona.amethyst.commons.model.deck.DeckColumn
import com.vitorpamplona.amethyst.commons.model.deck.DeckLayout
import com.vitorpamplona.amethyst.commons.model.deck.DeckWorkspace
import com.vitorpamplona.amethyst.commons.model.dock.PanelId.Companion.ASSISTANT
import com.vitorpamplona.amethyst.commons.model.dock.PanelId.Companion.NOTIFICATIONS
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DeckImportTest {
    private val dock = DockLayout().ensure(listOf(NOTIFICATIONS, ASSISTANT))

    private fun deck(vararg workspaces: Pair<String, List<Pair<Route, Float>>>) = DeckLayout(workspaces.map { (name, columns) -> DeckWorkspace(DeckLayout.newId(), name, columns.map { DeckColumn(DeckLayout.newId(), it.first, it.second) }) })

    private fun DockLayout.screenRoutes(): List<Route?> = columns.flatMap { c -> c.slots.flatMap { it.panels } }.filter { it.isScreen }.map { screens[it]?.let(DockLayout::decodeRoute) }

    private fun name(index: Int) = "Workspace ${index + 1}"

    @Test
    fun aShownDeckJoinsTheDockBeforeItsOwnColumnsKeepingWidths() {
        val deck = deck("" to listOf(Route.Home to 420f, Route.Hashtag("nostr") to 350f))
        val import = importDeck(deck, dock, showing = true, takenNames = emptySet(), workspaceName = ::name)

        val live = import.live
        assertEquals(listOf<Route?>(Route.Home, Route.Hashtag("nostr")), live.screenRoutes())
        assertEquals(listOf(420f, 350f), live.columns.take(2).map { it.width })
        assertTrue(live.columns.take(2).all { c -> live.isOpen(c.slots.single().active!!) })
        // The dock's own panels follow, where they were.
        assertEquals(listOf(NOTIFICATIONS, ASSISTANT), live.panelsOfColumn(2))
        assertEquals(listOf("Workspace 1"), import.named.keys.toList())
    }

    @Test
    fun aHiddenDeckLeavesTheDockAloneAndIsSavedAsLayouts() {
        val deck = deck("Reading" to listOf(Route.Articles to 400f), "" to listOf(Route.Message to 400f))
        val import = importDeck(deck, dock, showing = false, takenNames = setOf("Reading"), workspaceName = ::name)

        assertSame(dock, import.live)
        assertEquals(listOf("Reading (2)", "Workspace 2"), import.named.keys.toList())
        assertEquals(listOf<Route?>(Route.Articles), assertNotNull(import.named["Reading (2)"]).screenRoutes())
        assertEquals(listOf<Route?>(Route.Message), assertNotNull(import.named["Workspace 2"]).screenRoutes())
    }

    @Test
    fun anUntouchedDeckBringsNothingUnlessItWasOn() {
        assertSame(dock, importDeck(DeckLayout(), dock, showing = false, takenNames = emptySet(), workspaceName = ::name).live)
        assertTrue(importDeck(DeckLayout(), dock, showing = false, takenNames = emptySet(), workspaceName = ::name).named.isEmpty())

        // On, its one Notifications column is what the user looked at: it stays on screen.
        val on = importDeck(DeckLayout(), dock, showing = true, takenNames = emptySet(), workspaceName = ::name)
        assertEquals(listOf<Route?>(Route.Notification()), on.live.screenRoutes())
        assertTrue(on.named.isEmpty())
    }

    @Test
    fun savedLayoutsHoldOnlyTheirWorkspacesScreens() {
        val pinned = PanelId.newScreen()
        val withPin = dock.addScreenColumn(pinned, DockLayout.encodeRoute(Route.Bookmarks))
        val import = importDeck(deck("" to listOf(Route.Home to 400f)), withPin, showing = false, takenNames = emptySet(), workspaceName = ::name)
        assertEquals(listOf<Route?>(Route.Home), assertNotNull(import.named["Workspace 1"]).screenRoutes())
    }
}
