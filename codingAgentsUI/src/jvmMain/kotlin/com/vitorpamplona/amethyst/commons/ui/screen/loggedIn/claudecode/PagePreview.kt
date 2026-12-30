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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.dock.PanelId
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.claude_code_open_in_browser
import com.vitorpamplona.amethyst.commons.resources.claude_code_page_preview
import com.vitorpamplona.amethyst.commons.resources.claude_code_page_preview_empty
import com.vitorpamplona.amethyst.commons.resources.claude_code_page_preview_gone
import com.vitorpamplona.amethyst.commons.resources.dock_maximize
import com.vitorpamplona.amethyst.commons.resources.refresh
import com.vitorpamplona.amethyst.commons.ui.components.HoverTooltip
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.DockController
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.DockPanelScope
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.DockPanelSpec
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.PanelPlacement
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/**
 * A page on this computer to show in the preview panel: [file], with what it may load from
 * beside it under [root] (the session's folder, or the file's own folder when it is elsewhere).
 */
@Immutable
data class PreviewPage(
    val file: File,
    val root: File,
) {
    companion object {
        /** [page], allowed to load what sits under [cwd] when it is there itself, else beside it. */
        fun of(
            page: File,
            cwd: String?,
        ): PreviewPage {
            val folder = cwd?.let { runCatching { File(it).canonicalFile }.getOrNull() }
            val root = folder?.takeIf { page.canonicalPath.startsWith(it.path + File.separator) } ?: page.canonicalFile.parentFile
            return PreviewPage(page.canonicalFile, root)
        }
    }
}

/**
 * The page the dock's preview panel shows: a page a coding agent wrote (an HTML prototype, an
 * SVG chart), drawn in the app instead of handed to the browser. A platform that can draw web
 * pages sets [view] (the desktop's Chromium) and adds [PagePreviewDockPanel]; where none is set,
 * pages still open in the browser.
 */
object PagePreview {
    /** What the panel shows: the page the user last asked to see. */
    var page by mutableStateOf<PreviewPage?>(null)
        private set

    /** Counts the times the page was asked for again, or changed on disk: each one loads it anew. */
    var reloads by mutableIntStateOf(0)
        private set

    /** Draws [PreviewPage] and loads it again when the count it is given goes up. Set by the platform. */
    var view by mutableStateOf<(@Composable (page: PreviewPage, reloads: Int, modifier: Modifier) -> Unit)?>(null)

    /** Whether pages can be shown in the app here: a platform view, and a dock to hold the panel. */
    fun canShow(dock: DockController?): Boolean = view != null && dock?.has(PanelId.PAGE_PREVIEW) == true

    /** Shows [next] in the panel, and brings the panel up. The same page again is reloaded. */
    fun show(
        next: PreviewPage,
        dock: DockController,
    ) {
        if (next == page) reload() else page = next
        dock.show(PanelId.PAGE_PREVIEW)
    }

    fun reload() {
        reloads++
    }
}

/**
 * The preview panel: the page [PagePreview] holds, beside the coding chat that made it, the way
 * an IDE shows a web preview beside the editor. It loads the page again when the agent rewrites
 * the file, and its header opens the page in the browser.
 */
val PagePreviewDockPanel =
    DockPanelSpec(
        id = PanelId.PAGE_PREVIEW,
        icon = MaterialSymbols.Language,
        title = Res.string.claude_code_page_preview,
        defaultWidth = PAGE_PREVIEW_WIDTH,
        name = { _ -> PagePreview.page?.file?.name ?: stringRes(Res.string.claude_code_page_preview) },
        // Beside the coding chat, which takes the whole width.
        besideFullWidth = true,
        ownColumn = true,
        available = { PagePreview.page != null },
        actions = { scope ->
            val page = PagePreview.page
            if (page != null) {
                // The page over the whole window, a click away. Maximized, the header's own Restore takes it back.
                if (scope.placement == PanelPlacement.DOCKED || scope.placement == PanelPlacement.OVERLAY) {
                    HoverTooltip(stringRes(Res.string.dock_maximize)) {
                        IconButton(onClick = { scope.dock.toggleMaximized(scope.id) }, modifier = Modifier.size(36.dp)) {
                            Icon(MaterialSymbols.OpenInFull, contentDescription = stringRes(Res.string.dock_maximize), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                        }
                    }
                }
                val open = rememberArtifactOpener()
                HoverTooltip(stringRes(Res.string.refresh)) {
                    IconButton(onClick = PagePreview::reload, modifier = Modifier.size(36.dp)) {
                        Icon(MaterialSymbols.Refresh, contentDescription = stringRes(Res.string.refresh), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                    }
                }
                HoverTooltip(stringRes(Res.string.claude_code_open_in_browser)) {
                    IconButton(onClick = { open.inBrowser(page.file) }, modifier = Modifier.size(36.dp)) {
                        Icon(
                            MaterialSymbols.AutoMirrored.OpenInNew,
                            contentDescription = stringRes(Res.string.claude_code_open_in_browser),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        },
        content = { scope -> PagePreviewContent(scope) },
    )

@Composable
private fun PagePreviewContent(scope: DockPanelScope) {
    val page = PagePreview.page
    val view = PagePreview.view
    // The dock keeps it open across restarts, but nothing is asked for yet then: it folds rather
    // than take room beside every screen with only a note in it.
    LaunchedEffect(page == null, scope.placement) {
        if (page == null && scope.placement == PanelPlacement.DOCKED) scope.dock.fold(scope.id)
    }
    if (page == null || view == null) {
        PreviewMessage(stringRes(Res.string.claude_code_page_preview_empty))
        return
    }
    // A new page is a new view, with a fresh count of its own changes.
    key(page) {
        var changes by remember { mutableIntStateOf(0) }
        var exists by remember { mutableStateOf(true) }
        // The agent rewrites the file as it works: each change on disk shows at once.
        LaunchedEffect(Unit) {
            var last = withContext(Dispatchers.IO) { page.file.lastModified() }
            while (true) {
                delay(FILE_CHECK_MS)
                val now = withContext(Dispatchers.IO) { page.file.lastModified() }
                // 0 while the file is gone (a rewrite in two steps): kept until it is back.
                exists = now != 0L
                if (now != 0L && now != last) {
                    last = now
                    changes++
                }
            }
        }
        if (!exists) {
            PreviewMessage(stringRes(Res.string.claude_code_page_preview_gone, page.file.name))
        } else {
            view(page, PagePreview.reloads + changes, Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun PreviewMessage(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.grayText, textAlign = TextAlign.Center)
    }
}

/** Opens [page] in the preview panel where the app can show it, else in the browser. */
@Composable
internal fun rememberPageShower(cwd: String?): (File) -> Unit {
    val open = rememberArtifactOpener()
    return remember(open, cwd) { { page: File -> open.file(page, cwd) } }
}

/** How often the panel looks at the page's file for a change. */
private const val FILE_CHECK_MS = 1_000L

private const val PAGE_PREVIEW_WIDTH = 560f
