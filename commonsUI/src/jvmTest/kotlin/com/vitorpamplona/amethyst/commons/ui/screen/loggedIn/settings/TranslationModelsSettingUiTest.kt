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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.vitorpamplona.amethyst.commons.model.ConnectivityType
import com.vitorpamplona.amethyst.commons.model.UiSettingsFlow
import com.vitorpamplona.amethyst.commons.ui.components.LocalTranslationPlatform
import com.vitorpamplona.amethyst.commons.ui.components.TranslationPlatform
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.EmptyNav
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.AfterClass
import org.junit.BeforeClass
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Where the download policy of the translation models lives: on the Translations settings screen,
 * where the language it translates into is picked, and only where the translator downloads models.
 * It used to be the last row of the media section in UI Preferences.
 */
class TranslationModelsSettingUiTest {
    @get:Rule
    val compose = createComposeRule()

    /** A translator that downloads models, as the Play build's ML Kit does. It translates nothing here. */
    private val downloading: TranslationPlatform =
        object : TranslationPlatform by TranslationPlatform.None {
            override val downloadsModels = true
        }

    private fun show(
        platform: TranslationPlatform,
        content: @Composable () -> Unit,
    ) {
        compose.setContent {
            CompositionLocalProvider(LocalTranslationPlatform provides platform) {
                AmethystPreviewTheme(dark = false) { content() }
            }
        }
        compose.waitForIdle()
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun showTranslations(platform: TranslationPlatform): UiSettingsFlow {
        lateinit var uiSettings: UiSettingsFlow
        show(platform) {
            val accountViewModel = mockAccountViewModel()
            uiSettings = accountViewModel.settings.uiSettingsFlow
            UserSettingsScreen(accountViewModel, EmptyNav())
        }
        return uiSettings
    }

    @Test
    fun thePolicyIsOnTheTranslationsScreenAndAPickIsSaved() {
        val uiSettings = showTranslations(downloading)

        assertTrue(shown("Translation Models"), "the screen names the setting")
        assertTrue(shown("Download the language models that translate notes"), "the screen says what it is for")
        compose.onNodeWithText("Wi-Fi").assertIsSelected()

        compose.onNodeWithText("Never").performClick()

        compose.onNodeWithText("Never").assertIsSelected()
        assertEquals(ConnectivityType.NEVER, uiSettings.automaticallyDownloadTranslationModels.value)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    companion object {
        // The preview account and the screen's rows collect on Dispatchers.Main, which a headless
        // JVM lacks. Set for the whole class: the compose rule closes its scene after per-test
        // @After methods run.
        @JvmStatic
        @BeforeClass
        fun mainDispatcher() = Dispatchers.setMain(Dispatchers.Unconfined)

        @JvmStatic
        @AfterClass
        fun resetMainDispatcher() = Dispatchers.resetMain()
    }

    @Test
    fun aTranslatorWithoutDownloadsLeavesTheScreenAsItWas() {
        showTranslations(TranslationPlatform.None)

        assertTrue(shown("Translate To"))
        assertFalse(shown("Translation Models"), "the row promises nothing a platform without model downloads can do")
    }

    @Test
    fun uiPreferencesNoLongerCarriesTheRow() {
        show(downloading) { SettingsScreen(UiSettingsFlow()) }

        assertTrue(shown("Image Preview"), "the media section is still there")
        assertFalse(shown("Translation Models"), "the row moved to the Translations settings")
    }
}
