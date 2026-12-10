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
package com.vitorpamplona.amethyst.commons.ui.settings

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.vitorpamplona.amethyst.commons.model.DEFAULT_THREAD_COLORS_ENABLED
import com.vitorpamplona.amethyst.commons.model.DEFAULT_THREAD_LEVEL_COLORS
import com.vitorpamplona.amethyst.commons.model.DEFAULT_THREAD_LINE_GAP_DP
import com.vitorpamplona.amethyst.commons.model.ThreadLevelColor
import com.vitorpamplona.amethyst.commons.model.UiSettingsFlow
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.accent_color_purple
import com.vitorpamplona.amethyst.commons.resources.accent_color_red
import com.vitorpamplona.amethyst.commons.resources.reset_to_default
import com.vitorpamplona.amethyst.commons.resources.thread_colors_enabled
import com.vitorpamplona.amethyst.commons.resources.thread_level_swatch_description
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsScreen
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.getString
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ThreadAppearanceSettingsUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun threadOptionsEditAndResetToDefaults() {
        val prefs = UiSettingsFlow()
        val resetLabel = runBlocking { getString(Res.string.reset_to_default) }
        val toggleTitle = runBlocking { getString(Res.string.thread_colors_enabled) }
        val purpleLabel = runBlocking { getString(Res.string.accent_color_purple) }
        val redLabel = runBlocking { getString(Res.string.accent_color_red) }
        val depth1Purple = runBlocking { getString(Res.string.thread_level_swatch_description, 1, purpleLabel) }

        compose.setContent {
            AmethystPreviewTheme(dark = true) {
                SettingsScreen(prefs)
            }
        }

        // All three reset buttons start disabled while values equal defaults.
        val resets = compose.onAllNodesWithContentDescription(resetLabel)
        assertEquals(3, resets.fetchSemanticsNodes().size)
        for (i in 0..2) {
            resets[i].assertIsNotEnabled()
        }

        // 1. Toggle colored thread lines off, then reset back to default.
        compose.onNodeWithText(toggleTitle).performScrollTo().performClick()
        assertFalse(prefs.threadColorsEnabled.value)
        resets[0].performScrollTo().performClick()
        assertEquals(DEFAULT_THREAD_COLORS_ENABLED, prefs.threadColorsEnabled.value)

        // 2. Increment thread line spacing via stepper, then reset back to default.
        compose.onNodeWithContentDescription("+").performScrollTo().performClick()
        assertEquals(DEFAULT_THREAD_LINE_GAP_DP + 1, prefs.threadLineGapDp.value)
        resets[1].performScrollTo().performClick()
        assertEquals(DEFAULT_THREAD_LINE_GAP_DP, prefs.threadLineGapDp.value)

        // 3. Customize level 1 color to Red, then reset palette back to defaults.
        compose.onNodeWithContentDescription(depth1Purple).performScrollTo().performClick()
        compose.onAllNodesWithContentDescription(redLabel).onLast().performClick()
        assertTrue(prefs.threadLevelColors.value.first() == ThreadLevelColor.RED)
        resets[2].performScrollTo().performClick()
        assertEquals(DEFAULT_THREAD_LEVEL_COLORS, prefs.threadLevelColors.value)
    }
}
