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
package com.vitorpamplona.amethyst.commons.model.navigation.uri

import kotlin.test.Test
import kotlin.test.assertEquals

class BrowserHistoryMirrorTest {
    /** A browser: a list of entries and the one shown. It answers [go] only when [answer] is called, as a real one does. */
    private class FakeBrowser(
        start: Int = 0,
    ) : BrowserHistory {
        val entries = MutableList<Pair<Int?, String>>(start + 1) { it to "old$it" }
        var at = start
        private var asked: Int? = null
        val address get() = entries[at].second
        override val shown get() = entries[at].first

        override fun push(
            index: Int,
            address: String,
        ) {
            while (entries.lastIndex > at) entries.removeLast()
            entries.add(index to address)
            at++
        }

        override fun replace(
            index: Int,
            address: String,
        ) {
            entries[at] = index to address
        }

        override fun go(delta: Int) {
            asked = delta
        }

        fun answer(mirror: BrowserHistoryMirror) {
            val delta = asked ?: return
            asked = null
            press(mirror, delta)
        }

        fun press(
            mirror: BrowserHistoryMirror,
            delta: Int,
        ) {
            at += delta
            mirror.popped(entries[at].first, entries[at].second)
        }

        fun type(
            mirror: BrowserHistoryMirror,
            address: String,
        ) {
            while (entries.lastIndex > at) entries.removeLast()
            entries.add(null to address)
            at++
            mirror.popped(null, address)
        }
    }

    private class App(
        start: Int = 0,
    ) {
        val browser = FakeBrowser(start)
        var screens = listOf<String?>("")
        var refusesBack = false
        val mirror: BrowserHistoryMirror =
            BrowserHistoryMirror(
                browser,
                start,
                onBack = { if (!refusesBack) screens = screens.dropLast(it) },
                onOpen = { if (it != "unknown") screens = screens + it },
                onRestart = { screens = listOf(it) },
            )

        fun show(vararg screens: String?) {
            this.screens = screens.toList()
            sync()
        }

        fun sync() {
            mirror.stackChanged(screens)
            browser.answer(mirror)
        }
    }

    @Test
    fun openingScreensPushesEntriesAndNamesTheOneOnTop() {
        val app = App()
        app.show("", "p/1")
        app.show("", "p/1", "e/2")

        assertEquals(listOf("", "p/1", "e/2"), app.browser.entries.map { it.second })
        assertEquals(2, app.browser.at)
    }

    @Test
    fun aScreenWithoutAnAddressKeepsTheOneBelowIt() {
        val app = App()
        app.show("", "p/1", null)

        assertEquals("p/1", app.browser.address)
        assertEquals(2, app.browser.at)
    }

    @Test
    fun theBrowsersBackLeavesOneScreen() {
        val app = App()
        app.show("", "p/1", "e/2")
        app.browser.press(app.mirror, -1)
        app.sync()

        assertEquals(listOf<String?>("", "p/1"), app.screens)
        assertEquals("p/1", app.browser.address)
        assertEquals(1, app.browser.at)
    }

    @Test
    fun theBrowsersForwardOpensTheScreenAgain() {
        val app = App()
        app.show("", "p/1")
        app.browser.press(app.mirror, -1)
        app.sync()
        app.browser.press(app.mirror, 1)
        app.sync()

        assertEquals(listOf<String?>("", "p/1"), app.screens)
        assertEquals(1, app.browser.at)
    }

    @Test
    fun theAppsBackMovesTheBrowserBack() {
        val app = App()
        app.show("", "p/1", "e/2")
        app.show("")

        assertEquals(0, app.browser.at)
        assertEquals("", app.browser.address)
    }

    @Test
    fun aTabSwitchFromADeepScreenEndsOnTheTab() {
        val app = App()
        app.show("", "p/1", "e/2")
        app.show("messages")

        assertEquals(0, app.browser.at)
        assertEquals("messages", app.browser.address)
    }

    @Test
    fun aRefusedBackPutsTheEntryBack() {
        val app = App()
        app.show("", "p/1")
        app.refusesBack = true
        app.browser.press(app.mirror, -1)
        app.mirror.settle()

        assertEquals(1, app.browser.at)
        assertEquals("p/1", app.browser.address)
    }

    @Test
    fun aSecondBackBeforeTheAppFollowedTheFirstIsNotLost() {
        val app = App()
        app.show("", "p/1", "e/2", "t/3")
        app.browser.press(app.mirror, -1)
        // The browser moves at once and tells later; the app's own answer to the first comes between.
        app.browser.at--
        app.sync()
        app.browser.press(app.mirror, 0)
        app.sync()

        assertEquals(listOf<String?>("", "p/1"), app.screens)
        assertEquals(1, app.browser.at)
        assertEquals(listOf("", "p/1", "e/2", "t/3"), app.browser.entries.map { it.second })
    }

    @Test
    fun aTypedAddressOpensOnTop() {
        val app = App()
        app.browser.type(app.mirror, "p/9")
        app.sync()

        assertEquals(listOf<String?>("", "p/9"), app.screens)
        assertEquals(1, app.browser.at)
        assertEquals(1, app.browser.entries[1].first)
    }

    @Test
    fun aTypedAddressThatNamesNothingIsUndone() {
        val app = App()
        app.show("", "p/1")
        app.browser.type(app.mirror, "unknown")
        app.sync()

        assertEquals(1, app.browser.at)
        assertEquals("p/1", app.browser.address)
    }

    @Test
    fun goingBackPastAReloadOpensTheOlderAddress() {
        val app = App(start = 2)
        app.show("p/1")
        app.browser.press(app.mirror, -1)
        app.sync()

        assertEquals(listOf<String?>("old1"), app.screens)
        assertEquals(1, app.browser.at)
        assertEquals("old1", app.browser.address)
    }
}
