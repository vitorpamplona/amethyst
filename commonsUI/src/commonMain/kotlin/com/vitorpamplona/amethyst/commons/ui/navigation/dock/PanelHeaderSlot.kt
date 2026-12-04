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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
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
    internal var title: (@Composable RowScope.() -> Unit)? by mutableStateOf(null)
    internal var actions: (@Composable RowScope.() -> Unit)? by mutableStateOf(null)
    internal var menu: (@Composable ColumnScope.(dismiss: () -> Unit) -> Unit)? by mutableStateOf(null)

    /** Whether the header shows tabs, where the [title] has no room: the content then draws its own bar. */
    internal var tabbed by mutableStateOf(false)

    internal val claimed: Boolean get() = title != null || actions != null || menu != null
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
    val currentTitle by rememberUpdatedState(title)
    val currentActions by rememberUpdatedState(actions)
    val currentMenu by rememberUpdatedState(menu)
    val hasMenu = menu != null
    DisposableEffect(slot, hasMenu) {
        slot.title = { currentTitle() }
        slot.actions = { currentActions() }
        slot.menu = if (hasMenu) ({ dismiss -> currentMenu?.invoke(this, dismiss) }) else null
        onDispose {
            slot.title = null
            slot.actions = null
            slot.menu = null
        }
    }
    return true
}
