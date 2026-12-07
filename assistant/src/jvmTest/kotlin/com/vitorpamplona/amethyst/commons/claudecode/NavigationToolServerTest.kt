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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.amethyst.commons.model.navigation.Route
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class NavigationToolServerTest {
    private fun args(json: String) = Json.parseToJsonElement(json).jsonObject

    @Test
    fun everyScreenIsListedWithWhatItTakes() {
        val screens = NavigationToolServer.screens.map { it.signature() }
        assertTrue(screens.size > 150, "only ${screens.size} screens")
        assertTrue("Profile(id: String)" in screens, screens.take(20).toString())
        assertTrue("Bookmarks" in screens)
        assertTrue(screens.any { it.startsWith("MarmotGroupChat(nostrGroupId: String") })
    }

    @Test
    fun aQueryFindsTheScreensByTheirWords() {
        val found = NavigationToolServer.listScreens("bookmarks").lines()
        assertTrue(found.any { it == "Bookmarks" }, found.toString())
        assertTrue(
            NavigationToolServer
                .listScreens("short note")
                .lines()
                .first()
                .startsWith("NewShortNote"),
        )
        assertTrue(NavigationToolServer.listScreens("xyzzy").startsWith("No screen"))
    }

    @Test
    fun aScreenOpensFromItsNameAndArguments() {
        val profile = NavigationToolServer.routeOf("Profile", args("""{"id":"abc"}"""))
        assertIs<NavigationToolServer.Companion.Found.Screen>(profile)
        assertEquals(Route.Profile("abc"), profile.route)
        // As what_is_on_screen names it, with the package, and in any case.
        val bookmarks = NavigationToolServer.routeOf("com.vitorpamplona.amethyst.commons.model.navigation.Route.bookmarks", JsonObject(emptyMap()))
        assertIs<NavigationToolServer.Companion.Found.Screen>(bookmarks)
        assertEquals(Route.Bookmarks, bookmarks.route)
    }

    @Test
    fun wrongArgumentsSayWhatTheScreenTakes() {
        val missing = NavigationToolServer.routeOf("Profile", JsonObject(emptyMap()))
        assertIs<NavigationToolServer.Companion.Found.Problem>(missing)
        assertTrue("Profile(id: String)" in missing.message, missing.message)
        assertIs<NavigationToolServer.Companion.Found.Problem>(NavigationToolServer.routeOf("Nowhere", JsonObject(emptyMap())))
    }
}
