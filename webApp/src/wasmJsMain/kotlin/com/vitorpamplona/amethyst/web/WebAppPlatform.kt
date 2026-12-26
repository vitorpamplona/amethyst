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

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import com.vitorpamplona.amethyst.commons.account.ui.login.LoginViewModel
import com.vitorpamplona.amethyst.commons.favorites.FavoriteApp
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.qrcode.ui.scanner.BrowserQrScannerDialog
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.web_notifications
import com.vitorpamplona.amethyst.commons.resources.web_notifications_blocked
import com.vitorpamplona.amethyst.commons.resources.web_notifications_description
import com.vitorpamplona.amethyst.commons.ui.map.TileGeocacheMapTab
import com.vitorpamplona.amethyst.commons.ui.map.TileGeohashLocationPickerContent
import com.vitorpamplona.amethyst.commons.ui.map.TileGeohashLocationPickerDialog
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.DeviceAroundMeLocationLabel
import com.vitorpamplona.amethyst.commons.ui.platform.AppLauncher
import com.vitorpamplona.amethyst.commons.ui.platform.AppPlatform
import com.vitorpamplona.amethyst.commons.ui.platform.Toaster
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.qrcode.ScanOutcome
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SystemNotificationSettings
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.coroutines.launch
import com.vitorpamplona.amethyst.commons.ui.navigation.bottombars.AppBottomBar as SharedAppBottomBar

/** The web's [AppPlatform]: the shared bars and maps, a browser tab for web links, and no Tor, which a page can't use. */
class WebAppPlatform(
    private val notifications: WebNotifications,
) : AppPlatform {
    override val appVersionName: String get() = WebBuildInfo.VERSION_NAME

    override val appFlavor: String get() = "web"

    override val supportsTor: Boolean get() = false

    // Only Chromium tells a page that the connection is mobile data.
    override val detectsMeteredConnections: Boolean get() = isMeteredConnection()

    override val supportsRemoteSignerLogin: Boolean get() = true

    // A NIP-07 extension holds the key as a signer app does on Android: the same place in the login form.
    @Composable
    override fun rememberHasExternalSignerLogin(): Boolean = rememberHasBrowserExtension()

    @Composable
    override fun ExternalSignerLoginButton(loginViewModel: LoginViewModel) = BrowserExtensionLoginButton(loginViewModel)

    /** Where the shared app's toasts show: a snackbar over the bottom of the page (WebMain). */
    val snackbarHostState = SnackbarHostState()

    @Composable
    override fun rememberToaster(): Toaster {
        val scope = rememberCoroutineScope()
        return remember(scope) {
            Toaster { message, long ->
                scope.launch {
                    snackbarHostState.showSnackbar(message, duration = if (long) SnackbarDuration.Long else SnackbarDuration.Short)
                }
            }
        }
    }

    @Composable
    override fun GeohashLocationPickerDialog(
        initialGeohash: String?,
        onDismiss: () -> Unit,
        onConfirm: (String) -> Unit,
        precision: Int?,
    ) = TileGeohashLocationPickerDialog(initialGeohash, onDismiss, onConfirm, precision)

    @Composable
    override fun GeohashLocationPickerContent(
        initialGeohash: String?,
        confirmLabel: String,
        onConfirm: (String) -> Unit,
        modifier: Modifier,
    ) = TileGeohashLocationPickerContent(initialGeohash, confirmLabel, onConfirm, modifier)

    // A browser without notifications has no switch for them.
    @Composable
    override fun NotificationDeliverySettings(accountViewModel: AccountViewModel) {
        if (!canNotify()) return
        SystemNotificationSettings(
            settings = notifications.settings,
            dispatcher = notifications.dispatcher,
            title = Res.string.web_notifications,
            description = Res.string.web_notifications_description,
            blocked = Res.string.web_notifications_blocked,
        )
    }

    @Composable
    override fun QrCodeScannerDialog(
        onDismiss: () -> Unit,
        onScan: (String) -> ScanOutcome,
    ) = BrowserQrScannerDialog(onDismiss, onScan)

    override val hasGeocacheMap: Boolean get() = true

    @Composable
    override fun GeocacheMapTab(
        feedContentState: FeedContentState,
        accountViewModel: AccountViewModel,
        nav: INav,
    ) = TileGeocacheMapTab(feedContentState, accountViewModel, nav)

    @Composable
    override fun AroundMeLocationLabel() = DeviceAroundMeLocationLabel()

    // The shared bar, imported under another name: inside this override the bare name is the override.
    @Composable
    override fun AppBottomBar(
        selectedRoute: Route?,
        nav: INav,
        accountViewModel: AccountViewModel,
        onClick: (Route) -> Unit,
    ) = SharedAppBottomBar(selectedRoute, nav, accountViewModel, onClick)

    @Composable
    override fun rememberAppLauncher(): AppLauncher = WebAppLauncher
}

/** Web apps and links open in a browser tab. Napplets and nSites don't run here: a page has no sandbox to put them in yet. */
private object WebAppLauncher : AppLauncher {
    override fun launch(
        app: FavoriteApp,
        stillLoading: String,
        nav: INav?,
    ) {
        if (app is FavoriteApp.WebApp) launchUrl(app.url, preferTor = false, nav = nav)
    }

    // A page meant for Tor never opens in a tab that would not use it.
    override fun launchUrl(
        url: String,
        preferTor: Boolean,
        nav: INav?,
    ) {
        if (!preferTor && (url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true))) openInNewTab(url)
    }
}
