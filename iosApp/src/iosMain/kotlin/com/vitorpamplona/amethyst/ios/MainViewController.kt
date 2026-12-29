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
package com.vitorpamplona.amethyst.ios

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.SnackbarHost
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.uikit.OnFocusBehavior
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeUIViewController
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.vitorpamplona.amethyst.commons.model.ThemeType
import com.vitorpamplona.amethyst.commons.ui.app.AmethystApp
import com.vitorpamplona.amethyst.commons.ui.navigation.bottombars.LocalNativeBottomBar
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
import com.vitorpamplona.amethyst.ios.browser.IosUriHandler
import com.vitorpamplona.amethyst.ios.glass.IosGlassBottomBar
import com.vitorpamplona.amethyst.ios.notifications.IosNotificationClicks
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.LogLevel
import platform.UIKit.UIApplication
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIViewController
import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi
import kotlin.time.Duration.Companion.minutes

/**
 * Built once per process: the graph outlives every view controller the system asks for. The crash
 * reporter goes in first, so a crash while building the graph is kept too.
 */
private val modules by lazy {
    configureRuntime()
    IosCrashReports.install(IosBuildInfo.VERSION_NAME)
    IosAppModules(appVersion = IosBuildInfo.VERSION_NAME)
}

/**
 * Called by the Swift app delegate from `application(_:didFinishLaunchingWithOptions:)`, before any
 * window exists. A notification tap that launched the app is delivered only to a delegate set by
 * then, so a reminder tapped while the app was closed still opens its appointment, and a mention its note.
 */
fun installLaunchHandlers() {
    configureRuntime()
    IosNotificationClicks.install()
}

/**
 * Process-wide settings, before anything logs or allocates much:
 * - Logging at Android's levels (Amethyst.DEFAULT_LOG_LEVEL): INFO in a Debug build, WARN in
 *   Release, where relay refusals and failures stay visible. Quartz's default is DEBUG, and every
 *   line that passes goes through NSLog, a synchronous write to the unified log on the calling thread.
 * - Kotlin/Native's timed collection every [REGULAR_GC_INTERVAL] instead of its default 10 s. The
 *   collector is not generational, so each timed run marks the whole heap, LocalCache included:
 *   measured on the simulator, 165 ms of CPU every 10 s with the feed sitting still. Collections
 *   that allocation triggers are unchanged, and a memory warning still runs one at once
 *   (IosAppModules.reclaimMemory).
 */
@OptIn(NativeRuntimeApi::class)
private fun configureRuntime() {
    Log.minLevel = if (IosBuildInfo.DEBUG) LogLevel.INFO else LogLevel.WARN
    GC.regularGCInterval = REGULAR_GC_INTERVAL
}

private val REGULAR_GC_INTERVAL = 1.minutes

/**
 * The whole app as a view controller: what the Swift `@main` in `iosApp/xcode` hosts. It renders the
 * shared [AmethystApp], the same app Android and the desktop run.
 */
@Suppress("ktlint:standard:function-naming", "FunctionName")
fun MainViewController(): UIViewController {
    val root = IosAppRoot(modules)
    val services = IosAppServices(modules)
    val platform = IosAppPlatform(modules)
    modules.startSession()
    return ComposeUIViewController(
        configure = {
            // The shared screens move out of the keyboard's way themselves (imePaddingSafe), as on
            // Android: panning the whole view as well pushed the top bar up by the overlap.
            onFocusBehavior = OnFocusBehavior.DoNothing
        },
    ) {
        val viewModels =
            remember {
                object : ViewModelStoreOwner {
                    override val viewModelStore = ViewModelStore()
                }
            }
        // Web links open in the in-app browser; the rest goes to the system.
        val systemUris = LocalUriHandler.current
        val uris = remember(systemUris) { IosUriHandler(systemUris) }
        IosTheme(modules) {
            CompositionLocalProvider(
                LocalUriHandler provides uris,
                LocalViewModelStoreOwner provides viewModels,
                LocalAppServices provides services,
                LocalAppPlatform provides platform,
                LocalNotePlatform provides IosNotePlatform,
                LocalPlaybackPlatform provides modules.playbackPlatform,
                LocalRichTextPlatform provides DefaultRichTextPlatform,
                // The phone bottom bar as a native Liquid Glass pill, on iOS 26 and up, when the user turns it on.
                LocalNativeBottomBar provides IosGlassBottomBar.takeIf { it.isSupported() },
            ) {
                Box(Modifier.fillMaxSize().dismissKeyboardOnTap()) {
                    AmethystApp(modules.sessionManager, root)
                    // The one Liquid Glass tab bar, drawn where the shown screen's bar slot is.
                    if (IosGlassBottomBar.isSupported()) IosGlassBottomBar.Host()
                    // Toasts, above the home indicator and the keyboard.
                    SnackbarHost(
                        platform.snackbarHostState,
                        Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(bottom = 64.dp),
                    )
                }
            }
        }
    }
}

/** The shared Material theme with the user's choices, following the system's dark mode. */
@Composable
private fun IosTheme(
    modules: IosAppModules,
    content: @Composable () -> Unit,
) {
    val prefs = modules.uiPrefs
    val theme by prefs.theme.collectAsState()
    val fontFamily by prefs.fontFamily.collectAsState()
    val fontSize by prefs.fontSize.collectAsState()

    // Native pieces (status bar, share sheet, pickers, alerts, the AirPlay menu) follow the window's
    // interface style, which follows the phone unless set: match it to the app's own choice, as
    // Android sets its status bar to the app theme.
    LaunchedEffect(theme) {
        @Suppress("DEPRECATION")
        UIApplication.sharedApplication.keyWindow?.overrideUserInterfaceStyle =
            when (theme) {
                ThemeType.DARK -> UIUserInterfaceStyle.UIUserInterfaceStyleDark
                ThemeType.LIGHT -> UIUserInterfaceStyle.UIUserInterfaceStyleLight
                else -> UIUserInterfaceStyle.UIUserInterfaceStyleUnspecified
            }
    }

    AmethystMaterialTheme(
        darkTheme = isDarkTheme(theme),
        accentColor = collectAccentColor(modules.sessionManager, prefs.accentColor),
        fontFamily = fontFamily,
        fontSize = fontSize,
        displaySettings = collectDisplaySettings(modules.uiState),
        content = content,
    )
}
