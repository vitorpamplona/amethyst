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
package com.vitorpamplona.amethyst.commons.ui.navigation.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import com.vitorpamplona.amethyst.commons.model.navigation.NavArrangement
import com.vitorpamplona.amethyst.commons.ui.app.AppRoot
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.Nav
import com.vitorpamplona.amethyst.commons.ui.navigation.tabs.ScreenTabStrip
import com.vitorpamplona.amethyst.commons.ui.navigation.windows.ScreenWindows
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/**
 * What a navigation layout adds around the main screen, so the shell asks once instead of testing
 * the layout at each slot: a [topStrip] over the main screen (the tabs), and the [windows] the main
 * window declares (screens in windows of their own). Each is null where the layout has none. What
 * sits beside the main screen is the dock's, the same in every layout.
 */
@Immutable
class LayoutChrome(
    val topStrip: (@Composable () -> Unit)? = null,
    val windows: (@Composable () -> Unit)? = null,
) {
    companion object {
        val None = LayoutChrome()
    }
}

/**
 * Whether the screen is drawn under the tab strip, whose tab already names it: a screen whose bar
 * would only repeat that name (a section's title) leaves it out. False on a phone, in the stack
 * layout and in a window of its own, where nothing else names the screen.
 */
val LocalScreenNamedByTab = staticCompositionLocalOf { false }

/**
 * The chrome of [nav]'s layout. The tab strip and the windows follow what [nav] holds, which
 * catches up with a new layout one frame later.
 */
@Composable
fun rememberLayoutChrome(
    nav: Nav,
    accountViewModel: AccountViewModel,
    root: AppRoot,
): LayoutChrome {
    val arrangement = nav.stacks.arrangement
    return remember(arrangement, nav, accountViewModel, root) {
        when (arrangement) {
            NavArrangement.TABS -> {
                LayoutChrome(
                    topStrip = { ScreenTabStrip(nav, accountViewModel) },
                    // A tab can be moved out to a window of its own.
                    windows = { ScreenWindows(nav, accountViewModel, root) },
                )
            }

            // The stack has windows only for the composers moved out of it.
            NavArrangement.WINDOWS, NavArrangement.STACK -> {
                LayoutChrome(windows = { ScreenWindows(nav, accountViewModel, root) })
            }
        }
    }
}
