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
package com.vitorpamplona.amethyst.commons.model.deck

import com.vitorpamplona.amethyst.commons.model.navigation.Route
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DeckLayoutTest {
    private fun workspace(
        name: String,
        vararg roots: Route,
    ) = DeckWorkspace(DeckLayout.newId(), name, roots.map { DeckColumn(DeckLayout.newId(), it) })

    @Test
    fun theDeckEveryAccountStartedWithIsNotCustomized() {
        assertEquals(listOf<Route>(Route.Notification()), DeckLayout().current.columns.map { it.root })
        assertFalse(DeckLayout().isCustomized)
        assertTrue(DeckLayout(listOf(workspace("", Route.Home))).isCustomized)
        assertTrue(DeckLayout(listOf(workspace("Reading", Route.Notification()))).isCustomized)
    }

    @Test
    fun survivesAJsonRoundTripWithItsImportMark() {
        val layout = DeckLayout(listOf(workspace("", Route.Hashtag("nostr"), Route.Profile("a".repeat(64)))), importedToDock = true)
        assertEquals(layout, assertNotNull(DeckLayout.fromJson(layout.toJson())))
    }

    @Test
    fun aColumnThisBuildCannotReadIsDroppedAlone() {
        val layout = DeckLayout(listOf(workspace("", Route.Notification(), Route.Hashtag("nostr")), workspace("Second", Route.Home)), active = 1)
        val json = layout.toJson()
        // A route a newer version added, under a serial name this build does not know.
        val broken = json.replaceFirst("\"type\":\"", "\"type\":\"com.example.FutureRoute\",\"was\":\"")
        val read = assertNotNull(DeckLayout.fromJson(broken))

        assertEquals(2, read.workspaces.size)
        assertEquals(1, read.active)
        assertEquals(layout.workspaces.sumOf { it.columns.size } - 1, read.workspaces.sumOf { it.columns.size })
    }
}
