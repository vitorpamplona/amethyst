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
package com.vitorpamplona.amethyst.commons.ui.content

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import kotlin.test.Test

/** A link's label is the author's: when it names another site, or hides a pairing link, the reader sees where it goes. */
@OptIn(ExperimentalTestApi::class)
class MaskedLinkUiTest {
    @Test
    fun aLabelNamingAnotherSiteShowsTheRealHost() =
        runComposeUiTest {
            setContent { AmethystPreviewTheme(dark = false) { RenderPlainMarkdown("Log in at [https://paypal.com](https://evil.example/login) now", onLinkClick = {}, cached = false) } }
            onNodeWithText("(evil.example)", substring = true).assertExists()
        }

    @Test
    fun aPairingLinkShowsItsScheme() =
        runComposeUiTest {
            setContent { AmethystPreviewTheme(dark = false) { RenderPlainMarkdown("[Open your feed](nostrconnect://abc?relay=wss://r.example)", onLinkClick = {}, cached = false) } }
            onNodeWithText("(nostrconnect:)", substring = true).assertExists()
        }

    @Test
    fun anOrdinaryLinkIsDrawnAsWritten() =
        runComposeUiTest {
            setContent { AmethystPreviewTheme(dark = false) { RenderPlainMarkdown("[read more](https://example.com/post) and [example.com](https://www.example.com/a)", onLinkClick = {}, cached = false) } }
            onNodeWithText("read more", substring = true).assertExists()
            onAllNodesWithText("(", substring = true).assertCountEquals(0)
        }
}
