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
package com.vitorpamplona.amethyst.desktop.platform

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assume.assumeFalse
import org.junit.Rule
import java.awt.GraphicsEnvironment
import javax.swing.JFrame
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class ClickToActivateTest {
    @get:Rule
    val compose = createComposeRule()

    private var clicks = 0

    private fun inTheBackground() {
        assumeFalse(GraphicsEnvironment.isHeadless())
        val window = JFrame()
        val unfocused =
            object : WindowInfo {
                override val isWindowFocused = false
            }
        compose.setContent {
            Box(Modifier.size(100.dp).testTag("root").clickToActivate(window, unfocused)) {
                Box(Modifier.fillMaxSize().clickable { clicks++ })
            }
        }
    }

    @Test
    fun aMouseClickOnlyBringsTheWindowForward() {
        inTheBackground()
        compose.onNodeWithTag("root").performMouseInput { click() }
        compose.runOnIdle { assertEquals(0, clicks) }
    }

    @Test
    fun aFingerActsAtOnce() {
        inTheBackground()
        compose.onNodeWithTag("root").performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, clicks) }
    }
}
