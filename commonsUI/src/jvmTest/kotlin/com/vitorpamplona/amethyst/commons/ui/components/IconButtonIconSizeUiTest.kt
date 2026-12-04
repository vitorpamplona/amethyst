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
package com.vitorpamplona.amethyst.commons.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertLeftPositionInRootIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import org.junit.Rule
import kotlin.test.Test

/**
 * The icon inside an [IconButton]: on a platform with smaller buttons (desktop's 32 dp) it is
 * 20 dp unless a call site made the button itself larger, and on a platform without (phones) it is
 * whatever its call site asks for.
 */
class IconButtonIconSizeUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Composable
    private fun Case(
        tag: String,
        buttonModifier: Modifier = Modifier,
        iconModifier: Modifier = Modifier,
    ) {
        IconButton(onClick = {}, modifier = buttonModifier) {
            Icon(MaterialSymbols.Search, contentDescription = null, modifier = Modifier.testTag(tag).then(iconModifier))
        }
    }

    private fun assertSize(
        tag: String,
        size: Dp,
    ) {
        compose.onNodeWithTag(tag, useUnmergedTree = true).assertWidthIsEqualTo(size).assertHeightIsEqualTo(size)
    }

    @Test
    fun desktopButtonsDrawTheirIconsAt20dpUnlessMadeLarger() {
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                CompositionLocalProvider(LocalIconButtonSize provides 32.dp, LocalIconButtonIconSize provides 20.dp) {
                    Row {
                        Case("default")
                        Case("headerSized", iconModifier = Modifier.size(28.dp))
                        Case("small", iconModifier = Modifier.size(16.dp))
                        Case("playButton", buttonModifier = Modifier.size(80.dp), iconModifier = Modifier.size(40.dp))
                        Case("skipButton", buttonModifier = Modifier.size(48.dp), iconModifier = Modifier.size(32.dp))
                        Case("largeUnsized", buttonModifier = Modifier.size(80.dp))
                    }
                }
            }
        }
        assertSize("default", 20.dp)
        assertSize("headerSized", 20.dp)
        assertSize("small", 16.dp)
        assertSize("playButton", 40.dp)
        assertSize("skipButton", 32.dp)
        assertSize("largeUnsized", 24.dp)
    }

    @Test
    fun phoneButtonsKeepTheirCallSitesIconSizes() {
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                Row {
                    Case("default")
                    Case("headerSized", iconModifier = Modifier.size(28.dp))
                    Case("small", iconModifier = Modifier.size(16.dp))
                }
            }
        }
        assertSize("default", 24.dp)
        assertSize("headerSized", 28.dp)
        assertSize("small", 16.dp)
    }

    private val vector = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).build()

    @Test
    fun desktopButtonsFitVectorIconsToo() {
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                CompositionLocalProvider(LocalIconButtonSize provides 32.dp, LocalIconButtonIconSize provides 20.dp) {
                    Row {
                        IconButton(onClick = {}) { Icon(vector, null, Modifier.testTag("vectorDefault")) }
                        IconButton(onClick = {}) { Icon(vector, null, Modifier.testTag("vectorLarge").size(28.dp)) }
                    }
                }
            }
        }
        assertSize("vectorDefault", 20.dp)
        assertSize("vectorLarge", 20.dp)
    }

    @Composable
    private fun ComposerButtons() {
        EditFieldLeadingIcons {
            Case("first")
            Case("second")
        }
    }

    @Test
    fun phoneComposerButtonsDoNotOverlapAndKeepTheirIconsInPlace() {
        compose.setContent {
            AmethystPreviewTheme(dark = false) { ComposerButtons() }
        }
        // Material's 48 dp buttons overlapped by 12 dp put the icons at 12 and 48 dp.
        compose.onNodeWithTag("first", useUnmergedTree = true).assertLeftPositionInRootIsEqualTo(12.dp)
        compose.onNodeWithTag("second", useUnmergedTree = true).assertLeftPositionInRootIsEqualTo(48.dp)
        assertSize("first", 24.dp)
    }

    @Test
    fun desktopComposerButtonsKeepTheDesktopSize() {
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                CompositionLocalProvider(LocalIconButtonSize provides 32.dp, LocalIconButtonIconSize provides 20.dp) { ComposerButtons() }
            }
        }
        compose.onNodeWithTag("first", useUnmergedTree = true).assertLeftPositionInRootIsEqualTo(12.dp)
        compose.onNodeWithTag("second", useUnmergedTree = true).assertLeftPositionInRootIsEqualTo(44.dp)
        assertSize("second", 20.dp)
    }
}
