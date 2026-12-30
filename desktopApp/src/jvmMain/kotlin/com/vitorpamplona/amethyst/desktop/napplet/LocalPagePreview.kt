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
package com.vitorpamplona.amethyst.desktop.napplet

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode.PreviewPage

/**
 * The preview panel's page ([PreviewPage]), in Chromium off-screen like the in-app browser's, so
 * menus and toasts draw over it. One [CefLocalPageSession] per page, closed when the panel shows
 * another or goes away; [reloads] going up loads it again.
 */
@Composable
fun LocalPagePreview(
    page: PreviewPage,
    reloads: Int,
    modifier: Modifier,
    host: DesktopNappletHost,
) {
    var attempt by remember(page) { mutableIntStateOf(0) }
    val session = remember(page, attempt) { host.openLocalPage(page.file, page.root) }
    DisposableEffect(session) { onDispose { session.close() } }
    // The count it started at is the page as it loaded: only later ones load it again.
    val loadedAt = remember(session) { reloads }
    LaunchedEffect(session, reloads) { if (reloads != loadedAt) session.reload() }
    val state by session.state.collectAsState()
    Surface(modifier, color = MaterialTheme.colorScheme.background) {
        when (state) {
            CefLocalPageSession.State.Showing -> OffscreenPage(session.view, Modifier.fillMaxSize(), wheelNeedsFocus = false)
            CefLocalPageSession.State.Loading -> LoadingPane(host, null, page.file.name)
            CefLocalPageSession.State.Failed -> EngineFailurePane(host.engine) { attempt++ }
        }
    }
}
