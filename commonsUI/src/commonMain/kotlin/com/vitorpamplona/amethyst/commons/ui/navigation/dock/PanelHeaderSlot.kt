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

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * What a panel's content puts in the dock's header for it, so a panel with a bar of its own (the
 * device panel's picker, Run button and menu) needs no second header under the dock's: a [title]
 * in place of the panel's icon and name, [actions] before the dock's buttons, and [menu] rows on
 * top of the dock's menu. One per panel, kept by the dock, so it follows the panel to an overlay or
 * a window.
 */
@Stable
class PanelHeaderSlot internal constructor() {
    /**
     * Every bar that claims the header while it is composed, oldest first; the header draws the
     * newest. Several overlap for a moment (a pinned screen and the one it opened, while one animates
     * out), so the one leaving hands the header back to the one still there instead of clearing it.
     */
    private val claims = mutableStateListOf<Claim>()

    internal val title: (@Composable RowScope.() -> Unit)? get() = claims.lastOrNull()?.title
    internal val actions: (@Composable RowScope.() -> Unit)? get() = claims.lastOrNull()?.actions
    internal val menu: (@Composable ColumnScope.(dismiss: () -> Unit) -> Unit)? get() = claims.lastOrNull()?.menu

    /** Whether the header shows tabs, where the [title] has no room: the content then draws its own bar. */
    internal var tabbed by mutableStateOf(false)

    internal val claimed: Boolean get() = claims.isNotEmpty()

    /**
     * Sets [owner]'s claim, keeping its place among the others. A new [Claim] each time, never equal
     * to the last: Compose keeps a composable lambda's instance and swaps what it captured, so the
     * same instance set again still has to redraw the header.
     */
    internal fun claim(
        owner: Any,
        title: @Composable RowScope.() -> Unit,
        actions: @Composable RowScope.() -> Unit,
        menu: (@Composable ColumnScope.(dismiss: () -> Unit) -> Unit)?,
    ) {
        val claim = Claim(owner, title, actions, menu)
        val at = claims.indexOfFirst { it.owner === owner }
        if (at < 0) claims.add(claim) else claims[at] = claim
    }

    internal fun release(owner: Any) {
        claims.removeAll { it.owner === owner }
    }

    private class Claim(
        val owner: Any,
        val title: @Composable RowScope.() -> Unit,
        val actions: @Composable RowScope.() -> Unit,
        val menu: (@Composable ColumnScope.(dismiss: () -> Unit) -> Unit)?,
    )
}

/** The header slot of the dock panel this is drawn in; null outside a dock panel. */
val LocalPanelHeaderSlot = staticCompositionLocalOf<PanelHeaderSlot?> { null }

/**
 * Puts [title], [actions] and [menu] in the header of the dock panel this is drawn in, while this
 * is composed. Returns false where there is no such header to use (not in a dock panel, or the
 * panel shares its slot with others as tabs): the caller then draws its own bar.
 */
@Composable
fun ClaimPanelHeader(
    title: @Composable RowScope.() -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    menu: (@Composable ColumnScope.(dismiss: () -> Unit) -> Unit)? = null,
): Boolean {
    val slot = LocalPanelHeaderSlot.current ?: return false
    if (slot.tabbed) return false
    val owner = remember(slot) { Any() }
    // Every time the content composes, so the header draws what the content has now.
    SideEffect { slot.claim(owner, title, actions, menu) }
    DisposableEffect(slot) { onDispose { slot.release(owner) } }
    return true
}
