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

/** The browser's history, as [BrowserHistoryMirror] drives it. Every entry carries its index. */
interface BrowserHistory {
    /** The index of the entry on show, null for one that was given none. */
    val shown: Int?

    fun push(
        index: Int,
        address: String,
    )

    fun replace(
        index: Int,
        address: String,
    )

    /** Moves by [delta] entries. The browser answers later, through [BrowserHistoryMirror.popped]. */
    fun go(delta: Int)
}

/**
 * Keeps the browser's history as deep as the app's stack of screens, so the browser's back button
 * leaves one screen, its forward button opens it again, and the address bar names the screen on top.
 *
 * Both sides can move first. The app's moves come through [stackChanged]; the user's, on the
 * browser's buttons or the address bar, through [popped], which asks the app to follow. Call
 * [settle] once the app had its turn: where it did not follow (a composer that stays open, a drawer
 * that closed instead), the browser is moved back in step.
 */
class BrowserHistoryMirror(
    private val history: BrowserHistory,
    /** The index of the entry the page was loaded on. Older entries are from before a reload. */
    private var base: Int,
    /** The user went back this many screens. */
    private val onBack: (Int) -> Unit,
    /** The user went to an address the app has no screen for: a typed or followed link, a forward button. */
    private val onOpen: (String) -> Unit,
    /** The same, for an address older than the page's load: nothing below it is left to go back to. */
    private val onRestart: (String) -> Unit,
) {
    private var index = base
    private var addresses: List<String?> = listOf("")
    private var expecting: Int? = null
    private var hasNamedEntry = false

    /** The app's screens, bottom to top: their addresses, null for a screen without one. */
    fun stackChanged(addresses: List<String?>) {
        this.addresses = addresses.ifEmpty { listOf("") }
        settle()
    }

    /** The browser moved to the entry [toIndex] (null: one the user made by typing an address), at [address]. */
    fun popped(
        toIndex: Int?,
        address: String,
    ) {
        val ours = expecting != null && toIndex == expecting
        expecting = null
        when {
            toIndex == null -> {
                index++
                history.replace(index, address)
                onOpen(address)
            }

            ours -> {
                index = toIndex
                settle()
            }

            toIndex < base -> {
                base = toIndex
                index = toIndex
                onRestart(address)
            }

            toIndex < index -> {
                val screens = index - toIndex
                index = toIndex
                onBack(screens)
            }

            toIndex > index -> {
                index = toIndex
                onOpen(address)
            }
        }
    }

    /**
     * Makes the browser match the app's screens, unless it is still on its way from the last time, or
     * the user moved it again and [popped] has yet to tell: writing now would rename the entry they
     * went to.
     */
    fun settle() {
        if (expecting != null) return
        if (hasNamedEntry && history.shown != index) return
        val target = base + addresses.lastIndex
        if (target < index) {
            expecting = target
            history.go(target - index)
            return
        }
        // The address of the screen the user is leaving may have changed in place, with the tab under it.
        history.replace(index, addressOf(index))
        hasNamedEntry = true
        while (index < target) {
            index++
            history.push(index, addressOf(index))
        }
    }

    /** A screen without an address keeps the one of the screen it was opened from. */
    private fun addressOf(entry: Int): String = addresses.take(entry - base + 1).lastOrNull { it != null }.orEmpty()
}
