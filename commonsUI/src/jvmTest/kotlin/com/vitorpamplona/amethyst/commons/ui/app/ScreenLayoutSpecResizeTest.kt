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
package com.vitorpamplona.amethyst.commons.ui.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.ui.layouts.NavigationStyle
import com.vitorpamplona.amethyst.commons.ui.layouts.ScreenLayoutSpec
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A window being resized changes its container size every frame. The shell reads the layout tier
 * through [AppRoot.rememberScreenLayoutSpec], so that read must recompose its caller only when the
 * tier changes, not once per size change.
 */
@OptIn(ExperimentalTestApi::class)
class ScreenLayoutSpecResizeTest {
    private class ResizableWindow : WindowInfo {
        var size by mutableStateOf(IntSize(1400, 900))
        override val isWindowFocused: Boolean = true
        override val containerSize: IntSize get() = size
    }

    private val root =
        object : AppRoot {
            override fun createAccountViewModel(account: Account): AccountViewModel = error("unused")
        }

    @Test
    fun resizingWithinATierDoesNotRecomposeTheReader() =
        runComposeUiTest {
            val window = ResizableWindow()
            var compositions = 0
            var spec: ScreenLayoutSpec? = null
            setContent {
                CompositionLocalProvider(LocalWindowInfo provides window, LocalDensity provides Density(1f)) {
                    val current = root.rememberScreenLayoutSpec()
                    SideEffect {
                        compositions++
                        spec = current
                    }
                }
            }
            waitForIdle()
            assertEquals(1, compositions)
            assertEquals(NavigationStyle.PERMANENT_DRAWER, spec?.navigationStyle)

            // A drag across 200 widths, all of them wide enough for the drawer and the dock.
            repeat(200) { i ->
                window.size = IntSize(1400 + i, 900)
                waitForIdle()
            }
            println("ScreenLayoutSpecResizeTest: compositions after 200 resizes within a tier = $compositions")
            assertEquals(1, compositions)

            // Crossing into the rail tier is a change the shell must see.
            window.size = IntSize(700, 900)
            waitForIdle()
            assertEquals(2, compositions)
            assertEquals(NavigationStyle.NAV_RAIL, spec?.navigationStyle)
        }
}
