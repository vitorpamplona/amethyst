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
package com.vitorpamplona.amethyst.commons.ui.navigation.drawer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.vitorpamplona.amethyst.commons.ui.components.LocalIconButtonIconSize
import com.vitorpamplona.amethyst.commons.ui.components.LocalIconButtonSize
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.EmptyNav
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.ui.theme.DrawerSectionHeaderModifier
import com.vitorpamplona.amethyst.commons.ui.theme.Size22Modifier
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Rule
import org.junit.rules.ExternalResource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DrawerStatusRowUiTest {
    // The status row follows the account's pending edits, collected on the main dispatcher. Outside
    // the compose rule, so the dispatcher is still there when the scene closes.
    @get:Rule(order = 0)
    val mainDispatcher =
        object : ExternalResource() {
            override fun before() = Dispatchers.setMain(Dispatchers.Unconfined)

            override fun after() = Dispatchers.resetMain()
        }

    @get:Rule(order = 1)
    val compose = createComposeRule()

    @Test
    fun statusDisplayRowShowsTextAndEditsOnlyOnPencilTap() {
        var edits = 0
        compose.setContent {
            AmethystPreviewTheme(dark = true) {
                StatusDisplayRow(savedStatus = "Not responsible for lost sats.") {
                    edits++
                }
            }
        }

        compose.onNodeWithText("Not responsible for lost sats.").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()

        compose.onNodeWithText("Not responsible for lost sats.").performClick()
        assertEquals(0, edits)

        compose.onNodeWithContentDescription("Update your status").performClick()
        assertEquals(1, edits)
    }

    @Test
    fun statusDisplayRowShowsPlaceholderWhenEmpty() {
        var edits = 0
        compose.setContent {
            AmethystPreviewTheme(dark = true) {
                StatusDisplayRow(savedStatus = "   ") {
                    edits++
                }
            }
        }

        compose.onNodeWithText("Update your status").assertIsDisplayed()
        compose.onNodeWithContentDescription("Update your status").performClick()
        assertEquals(1, edits)
    }

    @Test
    fun previewStatusEditBarOpensEditBoxOnPencilAndCancelsBackToRow() {
        val dockedNav =
            object : INav by EmptyNav() {
                override val isDrawerDocked: Boolean = true
            }
        compose.setContent {
            AmethystPreviewTheme(dark = true) {
                val accountViewModel = mockAccountViewModel()
                PreviewStatusEditBar(
                    savedStatus = "Not responsible for lost sats.",
                    accountViewModel = accountViewModel,
                    nav = dockedNav,
                )
            }
        }

        compose.onNodeWithText("Not responsible for lost sats.").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()

        compose.onNodeWithContentDescription("Update your status").performClick()
        compose.onNode(hasSetTextAction()).assertIsDisplayed()

        compose.onNodeWithContentDescription("Cancel").performClick()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithText("Not responsible for lost sats.").assertIsDisplayed()
    }

    @Test
    fun pencilCenterAlignsWithDrawerSectionCaretOnDesktop() {
        compose.setContent {
            AmethystPreviewTheme(dark = true) {
                CompositionLocalProvider(
                    LocalIconButtonSize provides 32.dp,
                    LocalIconButtonIconSize provides 20.dp,
                ) {
                    Column(Modifier.width(300.dp)) {
                        StatusDisplayRow(savedStatus = "Not responsible for lost sats.") {}
                        Row(DrawerSectionHeaderModifier) {
                            Spacer(Modifier.weight(1f))
                            Box(Size22Modifier.testTag("caret"))
                        }
                    }
                }
            }
        }

        val pencilBounds = compose.onNodeWithContentDescription("Update your status", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val caretBounds = compose.onNodeWithTag("caret").getUnclippedBoundsInRoot()
        val pencilCenter = (pencilBounds.left + pencilBounds.right) / 2
        val caretCenter = (caretBounds.left + caretBounds.right) / 2
        assertEquals(caretCenter, pencilCenter)
    }

    @Test
    fun pencilCenterAlignsWithDrawerSectionCaretOnPhone() {
        compose.setContent {
            AmethystPreviewTheme(dark = true) {
                Column(Modifier.width(300.dp)) {
                    StatusDisplayRow(savedStatus = "Not responsible for lost sats.") {}
                    Row(DrawerSectionHeaderModifier) {
                        Spacer(Modifier.weight(1f))
                        Box(Size22Modifier.testTag("caret"))
                    }
                }
            }
        }

        val pencilBounds = compose.onNodeWithContentDescription("Update your status", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val caretBounds = compose.onNodeWithTag("caret").getUnclippedBoundsInRoot()
        val pencilCenter = (pencilBounds.left + pencilBounds.right) / 2
        val caretCenter = (caretBounds.left + caretBounds.right) / 2
        assertEquals(caretCenter, pencilCenter)
    }

    @Test
    fun pencilTouchTargetDoesNotPadTheStatusRow() {
        var edits = 0
        compose.setContent {
            AmethystPreviewTheme(dark = true) {
                Column(Modifier.width(300.dp).padding(vertical = 40.dp)) {
                    StatusDisplayRow(savedStatus = "Not responsible for lost sats.", modifier = Modifier.testTag("row")) { edits++ }
                }
            }
        }

        val row = compose.onNodeWithTag("row").getUnclippedBoundsInRoot()
        val text = compose.onNodeWithText("Not responsible for lost sats.", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals(text.height, row.height)

        // The target overhangs the row: taps on its top and bottom edges, outside the row, still edit.
        val pencil = compose.onNodeWithContentDescription("Update your status")
        assertTrue(pencil.getUnclippedBoundsInRoot().height > row.height)
        pencil.performTouchInput { click(Offset(centerX, 2f)) }
        pencil.performTouchInput { click(Offset(centerX, height - 2f)) }
        assertEquals(2, edits)

        pencil.performMouseInput { click(center) }
        assertEquals(3, edits)
    }
}
