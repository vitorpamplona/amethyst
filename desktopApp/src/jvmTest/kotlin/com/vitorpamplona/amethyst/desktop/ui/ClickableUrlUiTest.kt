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
package com.vitorpamplona.amethyst.desktop.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import com.vitorpamplona.amethyst.commons.ui.components.ClickableUrl
import com.vitorpamplona.amethyst.commons.ui.components.ClickableUrlOrBlossom
import com.vitorpamplona.amethyst.commons.ui.components.util.getText
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClickableUrlUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val clipboard = RecordingClipboard()
    private val uriHandler = RecordingUriHandler()

    private fun setContent(
        displayedUrl: String,
        targetUrl: String = displayedUrl,
    ) {
        compose.setContent {
            CompositionLocalProvider(
                LocalClipboard provides clipboard,
                LocalUriHandler provides uriHandler,
            ) {
                ClickableUrlOrBlossom(displayedUrl, targetUrl)
            }
        }
    }

    @Test
    fun tapOpensTheUrlWithoutCopyingIt() {
        setContent("example.com", "https://example.com")

        compose.onNodeWithText("example.com").performClick()
        compose.waitForIdle()

        assertEquals(listOf("https://example.com"), uriHandler.opened)
        assertNull(runBlocking { clipboard.getText() })
    }

    @Test
    fun mouseHoldCopiesTheUrlWithoutOpeningIt() {
        val url = "https://example.com/path"
        compose.setContent {
            CompositionLocalProvider(
                LocalClipboard provides clipboard,
                LocalUriHandler provides uriHandler,
            ) {
                ClickableUrl(url, underline = true)
            }
        }

        compose.onNodeWithText(url).performMouseInput { longClick() }
        compose.waitForIdle()

        assertEquals(url, runBlocking { clipboard.getText() })
        assertTrue(uriHandler.opened.isEmpty())
    }

    @Test
    fun longPressCopiesTheNormalizedTargetWithoutOpeningIt() {
        setContent("example.com")

        compose.onNodeWithText("example.com").performTouchInput { longClick() }
        compose.waitForIdle()

        assertEquals("https://example.com", runBlocking { clipboard.getText() })
        assertTrue(uriHandler.opened.isEmpty())
    }

    @Test
    fun longPressCopiesTheExactUrlWithoutOpeningIt() {
        val url = "https://example.com@evil.test/path?next=https%3A%2F%2Fother.test"
        setContent("example.com", url)

        compose.onNodeWithText("example.com").performTouchInput { longClick() }
        compose.waitForIdle()

        assertEquals(url, runBlocking { clipboard.getText() })
        assertTrue(uriHandler.opened.isEmpty())
    }
}

@OptIn(ExperimentalComposeUiApi::class)
private class RecordingClipboard : Clipboard {
    private var clipEntry: ClipEntry? = null

    override suspend fun getClipEntry(): ClipEntry? = clipEntry

    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        this.clipEntry = clipEntry
    }
}

private class RecordingUriHandler : UriHandler {
    val opened = mutableListOf<String>()

    override fun openUri(uri: String) {
        opened += uri
    }
}
