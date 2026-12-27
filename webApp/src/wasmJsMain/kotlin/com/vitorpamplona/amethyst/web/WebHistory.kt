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
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vitorpamplona.amethyst.web

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.vitorpamplona.amethyst.commons.model.navigation.uri.BrowserHistory
import com.vitorpamplona.amethyst.commons.model.navigation.uri.BrowserHistoryMirror
import com.vitorpamplona.amethyst.commons.model.navigation.uri.RouteUrlCodec
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.Nav
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.js

/**
 * Ties the browser's back and forward buttons and its address bar to [nav]. The page opens on the
 * screen its address names, once: not again for each account logged into, and not when the login
 * already opened a screen of its own.
 */
@Composable
internal fun BrowserHistoryEffect(nav: Nav) {
    val dispatcher = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher
    val back = remember(dispatcher) { DirectNavigationEventInput().also { dispatcher?.addInput(it) } }

    val start = remember(nav) { nav.currentRoute }

    LaunchedEffect(nav, back) {
        val mirror =
            BrowserHistoryMirror(
                history = PageHistory,
                base = historyIndex().coerceAtLeast(0),
                onBack = { screens ->
                    // One step goes to whatever is open first: a dialog, the drawer, a search, then the screen.
                    if (screens == 1 && dispatcher != null) back.backCompleted() else repeat(screens) { nav.stacks.back() }
                },
                onOpen = { address -> RouteUrlCodec.decode(address)?.let(nav::nav) },
                onRestart = { address -> RouteUrlCodec.decode(address)?.let(nav::newStack) },
            )
        // Read before the first sync names the address after the screen the app starts on.
        val opened = if (addressWasOpened || nav.currentRoute != start) "" else pageAddress()
        addressWasOpened = true
        RouteUrlCodec.decode(opened)?.takeIf { opened.isNotEmpty() && it != nav.currentRoute }?.let { nav.newStack(it) }
        launch {
            // The wait is cut short by the next move, never the other way round: quick presses must all count.
            historyMoves().onEach { mirror.popped(PageHistory.shown, pageAddress()) }.collectLatest {
                delay(SETTLE_MS)
                mirror.settle()
            }
        }
        // With tabs or windows there is no stack to go back through: the address only names the screen.
        snapshotFlow { (if (nav.stacks.isSingleScreen) listOf(nav.stacks.top) else nav.stacks.stack).map { RouteUrlCodec.encode(it.route) } }
            .collect(mirror::stackChanged)
    }
}

private var addressWasOpened = false

/** How long the app gets to follow the browser before the browser is put back in step. */
private const val SETTLE_MS = 400L

private object PageHistory : BrowserHistory {
    override val shown: Int? get() = historyIndex().takeIf { it >= 0 }

    override fun push(
        index: Int,
        address: String,
    ) = pushEntry(index, "#/$address")

    override fun replace(
        index: Int,
        address: String,
    ) = replaceEntry(index, "#/$address")

    override fun go(delta: Int) = goInHistory(delta)
}

private fun pushEntry(
    index: Int,
    url: String,
): Unit = js("{ globalThis.history.pushState({ amethyst: index }, '', url); }")

private fun replaceEntry(
    index: Int,
    url: String,
): Unit = js("{ globalThis.history.replaceState({ amethyst: index }, '', url); }")

private fun goInHistory(delta: Int): Unit = js("{ globalThis.history.go(delta); }")

/** The index of the entry on show, or -1 for one this app did not make. */
private fun historyIndex(): Int = js("(globalThis.history.state && typeof globalThis.history.state.amethyst === 'number') ? globalThis.history.state.amethyst : -1")

/** What follows `#/` in the address bar. */
internal fun pageAddress(): String = js("globalThis.location.hash.replace(/^#\\/?/, '')")
