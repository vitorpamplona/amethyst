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
package com.vitorpamplona.amethyst.desktop.ui.media

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.ui.components.ContentWarningGate
import com.vitorpamplona.amethyst.commons.ui.components.SensitivityWarning
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Before
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertTrue

class SensitivityWarningUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val showSensitiveContent = MutableStateFlow<Boolean?>(null)
    private lateinit var accountViewModel: AccountViewModel

    @Before
    fun setUp() {
        showSensitiveContent.value = null
        accountViewModel = mockk(relaxed = true)
        every { accountViewModel.showSensitiveContent() } returns showSensitiveContent
    }

    @Test
    fun mediaWarningCanBeRehiddenAndRevealedAgain() {
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                ContentWarningGate(
                    isSensitive = true,
                    reasons = setOf("Spoiler"),
                    preloadUrls = emptyList(),
                    accountViewModel = accountViewModel,
                ) {
                    Text(SENSITIVE_IMAGE)
                }
            }
        }

        assertRevealRehideCycle()
    }

    @Test
    fun generalWarningCanBeRehiddenAndRevealedAgain() {
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                SensitivityWarning("Spoiler", accountViewModel) {
                    Text(SENSITIVE_IMAGE)
                }
            }
        }

        assertRevealRehideCycle()
    }

    @Test
    fun globallyShownSensitiveMediaCanStillBeHiddenLocally() {
        showSensitiveContent.value = true
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                ContentWarningGate(
                    isSensitive = true,
                    reasons = setOf("Spoiler"),
                    preloadUrls = emptyList(),
                    accountViewModel = accountViewModel,
                ) {
                    Text(SENSITIVE_IMAGE)
                }
            }
        }

        compose.onNodeWithText(SENSITIVE_IMAGE).assertIsDisplayed()
        compose.onNodeWithContentDescription(HIDE_SENSITIVE_CONTENT).assertIsDisplayed().performClick()
        compose.onNodeWithText(SENSITIVE_IMAGE).assertDoesNotExist()
        compose.onNodeWithText(SHOW_ANYWAY).assertIsDisplayed()
        assertTrue(showSensitiveContent.value == true)
    }

    @Test
    fun revealedMediaRetainsGateSizing() {
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                Box(Modifier.size(width = 200.dp, height = 300.dp)) {
                    ContentWarningGate(
                        isSensitive = true,
                        reasons = setOf("Spoiler"),
                        preloadUrls = emptyList(),
                        accountViewModel = accountViewModel,
                        modifier = Modifier.fillMaxWidth().aspectRatio(2f),
                    ) {
                        Box(Modifier.fillMaxSize().testTag(REVEALED_MEDIA))
                    }
                }
            }
        }

        compose.onNodeWithText(SHOW_ANYWAY).performClick()
        compose
            .onNodeWithTag(REVEALED_MEDIA)
            .assertWidthIsEqualTo(200.dp)
            .assertHeightIsEqualTo(100.dp)
        compose.onNodeWithContentDescription(HIDE_SENSITIVE_CONTENT).assertIsDisplayed()
    }

    @Test
    fun nonSensitiveMediaDoesNotGetAHideButton() {
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                ContentWarningGate(
                    isSensitive = false,
                    reasons = emptySet(),
                    preloadUrls = emptyList(),
                    accountViewModel = accountViewModel,
                ) {
                    Text(SENSITIVE_IMAGE)
                }
            }
        }

        compose.onNodeWithText(SENSITIVE_IMAGE).assertIsDisplayed()
        compose.onNodeWithContentDescription(HIDE_SENSITIVE_CONTENT).assertDoesNotExist()
    }

    private fun assertRevealRehideCycle() {
        compose.onNodeWithText(SHOW_ANYWAY).assertIsDisplayed()
        compose.onNodeWithText(SENSITIVE_IMAGE).assertDoesNotExist()

        compose.onNodeWithText(SHOW_ANYWAY).performClick()
        compose.onNodeWithText(SENSITIVE_IMAGE).assertIsDisplayed()
        compose.onNodeWithContentDescription(HIDE_SENSITIVE_CONTENT).assertIsDisplayed().performClick()

        compose.onNodeWithText(SENSITIVE_IMAGE).assertDoesNotExist()
        compose.onNodeWithText(SHOW_ANYWAY).assertIsDisplayed()
        compose.onNodeWithContentDescription(HIDE_SENSITIVE_CONTENT).assertDoesNotExist()

        compose.onNodeWithText(SHOW_ANYWAY).performClick()
        compose.onNodeWithText(SENSITIVE_IMAGE).assertIsDisplayed()
        compose.onNodeWithContentDescription(HIDE_SENSITIVE_CONTENT).assertIsDisplayed()
    }

    private companion object {
        const val SENSITIVE_IMAGE = "Sensitive image"
        const val SHOW_ANYWAY = "Show Anyway"
        const val HIDE_SENSITIVE_CONTENT = "Hide sensitive content"
        const val REVEALED_MEDIA = "revealed media"
    }
}
