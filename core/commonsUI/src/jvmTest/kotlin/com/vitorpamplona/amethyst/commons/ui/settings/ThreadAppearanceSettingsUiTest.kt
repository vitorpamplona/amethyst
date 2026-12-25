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

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.filter
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.model.DEFAULT_THREAD_COLORS_ENABLED
import com.vitorpamplona.amethyst.commons.model.DEFAULT_THREAD_LEVEL_COLORS
import com.vitorpamplona.amethyst.commons.model.DEFAULT_THREAD_LINE_GAP_DP
import com.vitorpamplona.amethyst.commons.model.ThreadLevelColor
import com.vitorpamplona.amethyst.commons.model.UiSettingsFlow
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.accent_color_purple
import com.vitorpamplona.amethyst.commons.resources.accent_color_red
import com.vitorpamplona.amethyst.commons.resources.bottom_bar_settings_restore_default
import com.vitorpamplona.amethyst.commons.resources.thread_colors_enabled
import com.vitorpamplona.amethyst.commons.resources.thread_level_colors
import com.vitorpamplona.amethyst.commons.resources.thread_level_swatch_description
import com.vitorpamplona.amethyst.commons.resources.thread_line_gap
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

    private val restoreLabel = runBlocking { getString(Res.string.bottom_bar_settings_restore_default) }
    private val toggleTitle = runBlocking { getString(Res.string.thread_colors_enabled) }
    private val gapTitle = runBlocking { getString(Res.string.thread_line_gap) }
    private val colorsTitle = runBlocking { getString(Res.string.thread_level_colors) }
    private val purpleLabel = runBlocking { getString(Res.string.accent_color_purple) }
    private val redLabel = runBlocking { getString(Res.string.accent_color_red) }
    private val depth1Purple = runBlocking { getString(Res.string.thread_level_swatch_description, 1, purpleLabel) }

    private fun mountSettings(prefs: UiSettingsFlow = UiSettingsFlow()): UiSettingsFlow {
        compose.setContent {
            AmethystPreviewTheme(dark = true) {
                SettingsScreen(prefs)
            }
        }
        return prefs
    }

    private fun clickIncrementGap() {
        val siblings =
            compose
                .onNodeWithText(gapTitle)
                .performScrollTo()
                .onParent()
                .onChildren()
        val nodes = siblings.fetchSemanticsNodes()
        val titleIdx = nodes.indexOfFirst { it.config.getOrNull(SemanticsProperties.Text)?.any { s -> s.text == gapTitle } == true }
        val colorsIdx = nodes.indexOfFirst { it.config.getOrNull(SemanticsProperties.Text)?.any { s -> s.text == colorsTitle } == true }
        assertTrue(titleIdx >= 0 && colorsIdx > titleIdx, "expected '$gapTitle' before '$colorsTitle' in same container")
        val stepperIdx = (titleIdx + 1 until colorsIdx).single { nodes[it].children.size == 3 }
        siblings[stepperIdx]
            .onChildren()
            .filter(hasClickAction())
            .onLast()
            .performClick()
    }

    @Test
    fun toggleSwitchesThreadColorsAndEnablesRestoreDefault() {
        val prefs = mountSettings()

        compose.onNodeWithText(restoreLabel).performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText(toggleTitle).performScrollTo().performClick()

        assertFalse(prefs.threadColorsEnabled.value)
        compose.onNodeWithText(restoreLabel).performScrollTo().assertIsEnabled()
    }

    @Test
    fun gapStepperIncrementsLineSpacing() {
        val prefs = mountSettings()

        clickIncrementGap()

        assertEquals(DEFAULT_THREAD_LINE_GAP_DP + 1, prefs.threadLineGapDp.value)
    }

    @Test
    fun colorSwatchesExposeSemanticsTouchTargetAndUpdatePalette() {
        val prefs = mountSettings()

        compose
            .onNodeWithContentDescription(depth1Purple)
            .performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()

        compose
            .onNode(hasContentDescription(purpleLabel) and hasAnyAncestor(isPopup()))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assertIsSelected()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)

        compose
            .onNode(hasContentDescription(redLabel) and hasAnyAncestor(isPopup()))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assertIsNotSelected()
            .performClick()

        assertEquals(ThreadLevelColor.RED, prefs.threadLevelColors.value.first())
    }

    @Test
    fun restoreDefaultResetsAllThreadSettingsAndDisablesItself() {
        val prefs = mountSettings()

        clickIncrementGap()
        compose.onNodeWithContentDescription(depth1Purple).performScrollTo().performClick()
        compose.onNode(hasContentDescription(redLabel) and hasAnyAncestor(isPopup())).performClick()
        compose.onNodeWithText(toggleTitle).performScrollTo().performClick()

        compose
            .onNodeWithText(restoreLabel)
            .performScrollTo()
            .assertIsEnabled()
            .performClick()

        assertEquals(DEFAULT_THREAD_COLORS_ENABLED, prefs.threadColorsEnabled.value)
        assertEquals(DEFAULT_THREAD_LINE_GAP_DP, prefs.threadLineGapDp.value)
        assertEquals(DEFAULT_THREAD_LEVEL_COLORS, prefs.threadLevelColors.value)
        compose.onNodeWithText(restoreLabel).performScrollTo().assertIsNotEnabled()
    }
}
