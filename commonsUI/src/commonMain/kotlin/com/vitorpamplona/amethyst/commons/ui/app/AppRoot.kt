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
package com.vitorpamplona.amethyst.commons.ui.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntOffset
import com.vitorpamplona.amethyst.commons.account.AccountSessionManager
import com.vitorpamplona.amethyst.commons.appupdate.AppUpdateController
import com.vitorpamplona.amethyst.commons.keystorage.KeyStorageController
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.NavigationLayoutType
import com.vitorpamplona.amethyst.commons.privacylock.PrivacyLockSettings
import com.vitorpamplona.amethyst.commons.ui.layouts.ScreenLayoutSpec
import com.vitorpamplona.amethyst.commons.ui.layouts.screenLayoutSpecFor
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.DockPanelSpec
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.PanelWindowSpec
import com.vitorpamplona.amethyst.commons.ui.navigation.host.NavDestinations
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.Nav
import com.vitorpamplona.amethyst.commons.ui.navigation.windows.ScreenWindowSpec
import com.vitorpamplona.amethyst.commons.ui.translations.ScreenGrabber
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * What [AmethystApp] needs from the front end that hosts it: how to build the logged-in account's
 * view model, the screens only that platform has, and the platform's own effects and layers around
 * the shared shell. Android's Activity and the desktop window each hand one in.
 */
@Stable
interface AppRoot {
    /**
     * A picture of the whole window, popups and dialogs included, for pointing at a label to fix
     * its translation ([LabelPointerHost]). Null: the root's own layer, which misses what the
     * platform draws in windows of their own.
     */
    val screenGrabber: ScreenGrabber? get() = null

    /** Builds the logged-in account's view model. Runs once per account: its store keeps the result. */
    fun createAccountViewModel(account: Account): AccountViewModel

    /**
     * The navigation tier for the window as the platform measures it. The default reads the
     * composition's container, which on a desktop window is the window's content area.
     */
    @Composable
    fun rememberScreenLayoutSpec(): ScreenLayoutSpec {
        // The container size is snapshot state that changes on every frame of a window resize.
        // Reading it inside derivedStateOf keeps the caller (the whole shell) from recomposing
        // until the resulting tier actually changes.
        val windowInfo = LocalWindowInfo.current
        val density = LocalDensity.current
        val spec =
            remember(windowInfo, density) {
                derivedStateOf(structuralEqualityPolicy()) {
                    val size = windowInfo.containerSize
                    with(density) {
                        screenLayoutSpecFor(
                            windowWidthDp =
                                size.width
                                    .toDp()
                                    .value
                                    .toInt(),
                            windowHeightDp =
                                size.height
                                    .toDp()
                                    .value
                                    .toInt(),
                        )
                    }
                }
            }
        return spec.value
    }

    /** Effects for as long as the app is on screen, logged in or not: relay and HTTP lifecycles, Tor alerts. */
    @Composable
    fun AppEffects() {}

    /** Effects that follow the logged-in account: push registration, the signer app's launcher. */
    @Composable
    fun LoggedInEffects(accountViewModel: AccountViewModel) {}

    /** Registers the destinations whose screens only this platform has. */
    fun registerDestinations(
        destinations: NavDestinations,
        accountViewModel: AccountViewModel,
    ) {}

    /** Layers drawn over the navigation host inside the shell, such as embedded app surfaces. */
    @Composable
    fun ShellOverlay(accountViewModel: AccountViewModel) {}

    /**
     * One OS window holding [content]: a screen of the windows layout, or a tab moved out. Only a
     * front end that offers [NavigationLayoutType.WINDOWS] (see `AppPlatform.navigationLayouts`)
     * draws it.
     */
    @Composable
    fun ScreenWindow(
        window: ScreenWindowSpec,
        content: @Composable () -> Unit,
    ) {}

    /**
     * The dock panels only this platform has (the assistant, the devices), shown after the shared
     * ones (the notification feed). Asked once per account.
     */
    fun dockPanels(accountViewModel: AccountViewModel): List<DockPanelSpec> = emptyList()

    /** Whether this front end can give a dock panel an OS window of its own ([PanelWindow]). */
    val supportsPanelWindows: Boolean get() = false

    /** The main window's content origin on the screen, in pixels, where a front end knows it. */
    fun mainWindowScreenOrigin(): IntOffset? = null

    /**
     * One OS window holding a dock panel popped out of the dock. [content] gets the modifier the
     * panel's header should carry so dragging it moves the window, and docks the panel when it is
     * dropped on the main window. Only a front end with [supportsPanelWindows] draws it.
     */
    @Composable
    fun PanelWindow(
        window: PanelWindowSpec,
        content: @Composable (headerDrag: Modifier) -> Unit,
    ) {}

    /** Whether the drawer's edge swipe should wait, e.g. while an embedded surface drags a selection. */
    fun suspendEdgeSwipe(): Boolean = false

    /**
     * Whether a swipe in from the leading edge is the platform's back gesture (iOS). Then on a
     * pushed screen that swipe pops it, and only the root screens open the drawer with it.
     */
    val edgeSwipePopsScreens: Boolean get() = false

    /** Hosts beside the shell: routing what the app was opened with, call screens, platform alerts. */
    @Composable
    fun NavigationEffects(
        accountViewModel: AccountViewModel,
        nav: Nav,
        sessionManager: AccountSessionManager,
    ) {}

    /** The destination on top, by its route's serial name without arguments; null once none is. */
    fun onScreen(serialName: String?) {}

    /** The privacy lock's settings, loaded before the first frame; null runs the app without a lock. */
    val privacyLockSettings: PrivacyLockSettings? get() = null

    /** Whether the wallet blurs while the window is not focused, once its lock is on (the desktop). */
    val blurWalletWhenUnfocused: Boolean get() = false

    /**
     * Key storage the user deals with (the desktop's OS keyring or password file): its status,
     * the questions it asks, Key Backup. Null where keys are kept without asking.
     */
    val keyStorage: KeyStorageController? get() = null

    /**
     * The app's own updater, where the app updates itself (the desktop); null where a store does,
     * and until the platform has built it (off the main thread).
     */
    val appUpdates: StateFlow<AppUpdateController?> get() = NoAppUpdates
}

private val NoAppUpdates: StateFlow<AppUpdateController?> = MutableStateFlow(null)
