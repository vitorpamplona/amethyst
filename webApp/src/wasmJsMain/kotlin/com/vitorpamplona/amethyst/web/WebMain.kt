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
package com.vitorpamplona.amethyst.web

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeViewport
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.vitorpamplona.amethyst.commons.icons.symbols.LocalIconFontsReadAhead
import com.vitorpamplona.amethyst.commons.icons.symbols.preloadIconFonts
import com.vitorpamplona.amethyst.commons.model.preferences.WebSecretKey
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.nest_no_app_to_open_link
import com.vitorpamplona.amethyst.commons.resources.web_start_no_storage
import com.vitorpamplona.amethyst.commons.resources.web_start_other_tab
import com.vitorpamplona.amethyst.commons.resources.web_start_sent_to_other_tab
import com.vitorpamplona.amethyst.commons.resources.web_start_storage_failed
import com.vitorpamplona.amethyst.commons.resources.web_storage_failing
import com.vitorpamplona.amethyst.commons.ui.app.AmethystApp
import com.vitorpamplona.amethyst.commons.ui.components.listenForPageFiles
import com.vitorpamplona.amethyst.commons.ui.components.rememberFilePasteClipboard
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.amethyst.commons.ui.note.platform.LocalNotePlatform
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppPlatform
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppServices
import com.vitorpamplona.amethyst.commons.ui.playback.player.LocalPlaybackPlatform
import com.vitorpamplona.amethyst.commons.ui.richtext.DefaultRichTextPlatform
import com.vitorpamplona.amethyst.commons.ui.richtext.LocalRichTextPlatform
import com.vitorpamplona.amethyst.commons.ui.screen.collectDisplaySettings
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystMaterialTheme
import com.vitorpamplona.amethyst.commons.ui.theme.collectAccentColor
import com.vitorpamplona.amethyst.commons.ui.theme.isDarkTheme
import com.vitorpamplona.amethyst.commons.util.BrowserLinkSchemes
import com.vitorpamplona.amethyst.commons.util.BrowserStorageException
import com.vitorpamplona.amethyst.commons.util.BrowserStorageUnavailableException
import com.vitorpamplona.amethyst.commons.util.PersistentFiles
import com.vitorpamplona.amethyst.commons.util.TabLock
import com.vitorpamplona.amethyst.commons.util.TabOwnership
import com.vitorpamplona.amethyst.commons.util.platformSignerNotice
import com.vitorpamplona.amethyst.web.playback.WebPlaybackPlatform
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.LogLevel
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.LocalResourceReader

/**
 * The page's entry point. Everything the browser only answers asynchronously (the tab lock, the
 * encryption key, the files, the settings) is ready before the first frame, so shared code reads it
 * as it does on the other platforms.
 */
@OptIn(DelicateCoroutinesApi::class)
fun main() {
    Log.minLevel = if (isDebugPage()) LogLevel.DEBUG else LogLevel.INFO
    GlobalScope.launch {
        try {
            start()
        } catch (e: BrowserStorageUnavailableException) {
            Log.e("WebMain", "No storage", e)
            showOnStartPage(loadStringRes(Res.string.web_start_no_storage))
        } catch (e: BrowserStorageException) {
            Log.e("WebMain", "Storage failed", e)
            showOnStartPage(loadStringRes(Res.string.web_start_storage_failed) + "\n\n${e.message}")
        }
    }
}

private suspend fun start() {
    if (TabLock.claim() == TabOwnership.OTHER_TAB) {
        showOnStartPage(loadStringRes(if (handOverToRunningTab()) Res.string.web_start_sent_to_other_tab else Res.string.web_start_other_tab))
        // Takes over by itself once the other tab closes.
        while (TabLock.claim() == TabOwnership.OTHER_TAB) delay(OTHER_TAB_RETRY_MS)
        showOnStartPage("")
    }
    withTimeoutOrNull(RESOURCES_PATIENCE_MS) { readStringsAhead() }
    WebSecretKey.open()
    PersistentFiles.open()
    warnBeforeUnloadWhile { PersistentFiles.hasUnsavedChanges }
    platformSignerNotice = WebExtensionSigner::noticeFor
    val modules = WebAppModules.load()
    askForPersistentStorage()
    show(modules)
    registerServiceWorker()
}

@OptIn(DelicateCoroutinesApi::class, ExperimentalComposeUiApi::class, ExperimentalResourceApi::class)
private fun show(modules: WebAppModules) {
    val root = WebAppRoot(modules)
    val services = WebAppServices(modules)
    val platform = WebAppPlatform(modules.notifications, modules.calls, { modules.nestRooms }) { modules.nappletHost }
    val notes = WebNotePlatform(modules)
    val playback = WebPlaybackPlatform(modules.keyCache, modules::downloadVideoBytes) { modules.blossomResolver.findServers(it, "video/*")?.serverUrl }
    modules.sessionManager.loginWithDefaultAccountIfLoggedOff()
    keepSelectionInsideTextFields()
    // One notice at a time: snackbars queue, and each further click would add its four seconds.
    var notice: Job? = null
    guardOpenedLinks(BrowserLinkSchemes::isOpenable) {
        if (notice?.isActive != true) {
            notice = GlobalScope.launch { platform.snackbarHostState.showSnackbar(loadStringRes(Res.string.nest_no_app_to_open_link)) }
        }
    }
    listenForPageFiles()
    ComposeViewport(configure = { fontFallbackUrl = FALLBACK_FONTS }) {
        val viewModels =
            remember {
                object : ViewModelStoreOwner {
                    override val viewModelStore = ViewModelStore()
                }
            }
        LaunchedEffect(platform) {
            // Once per outage: it repeats only after the browser stored something again.
            PersistentFiles.writeFailure
                .map { it != null }
                .distinctUntilChanged()
                .filter { it }
                .collect { platform.snackbarHostState.showSnackbar(loadStringRes(Res.string.web_storage_failing), duration = SnackbarDuration.Indefinite, withDismissAction = true) }
        }
        val files = LocalResourceReader.current
        val resources = remember { WebResourceReader(files) }
        CompositionLocalProvider(LocalResourceReader provides resources) {
            val icons = preloadIconFonts()
            // Drawn before they are here, each icon is an empty box: the start page stays until then.
            if (icons == null && !waitedForIcons()) return@CompositionLocalProvider
            LaunchedEffect(Unit) {
                // The first call answers before the app's first frame is drawn, the second after.
                withFrameNanos {}
                withFrameNanos {}
                removeStartPage()
            }
            CompositionLocalProvider(LocalIconFontsReadAhead provides icons) {
                WebTheme(modules) {
                    CompositionLocalProvider(
                        LocalViewModelStoreOwner provides viewModels,
                        LocalClipboard provides rememberFilePasteClipboard(),
                        LocalAppServices provides services,
                        LocalAppPlatform provides platform,
                        LocalNotePlatform provides notes,
                        LocalPlaybackPlatform provides playback,
                        LocalRichTextPlatform provides DefaultRichTextPlatform,
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            AmethystApp(modules.sessionManager, root)
                            SnackbarHost(platform.snackbarHostState, Modifier.align(Alignment.BottomCenter).padding(bottom = 64.dp))
                        }
                    }
                }
            }
        }
    }
}

/** The shared Material theme with the user's choices, following the browser's dark mode. */
@Composable
private fun WebTheme(
    modules: WebAppModules,
    content: @Composable () -> Unit,
) {
    val prefs = modules.uiPrefs
    val theme by prefs.theme.collectAsState()
    val fontFamily by prefs.fontFamily.collectAsState()
    val fontSize by prefs.fontSize.collectAsState()

    AmethystMaterialTheme(
        darkTheme = isDarkTheme(theme),
        accentColor = collectAccentColor(modules.sessionManager, prefs.accentColor),
        fontFamily = fontFamily,
        fontSize = fontSize,
        displaySettings = collectDisplaySettings(modules.uiState),
        content = content,
    )
}

/** The site's own copy of the fonts Compose fetches for emoji and other scripts (`webApp/fallback-fonts.sha256`), so no reader's address goes to Google. */
private const val FALLBACK_FONTS = "fallback-fonts/"

/** How long to wait for the texts, and then for the icons, before showing the app without them. */
private const val RESOURCES_PATIENCE_MS = 5_000L

private const val OTHER_TAB_RETRY_MS = 1_000L

@Composable
private fun waitedForIcons(): Boolean =
    produceState(false) {
        delay(RESOURCES_PATIENCE_MS)
        value = true
    }.value
