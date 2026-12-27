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
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vitorpamplona.amethyst.web

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vitorpamplona.amethyst.commons.account.ui.login.LoginViewModel
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.napplet.webxdc.WebxdcApp
import com.vitorpamplona.amethyst.commons.qrcode.ui.scanner.BrowserQrScannerDialog
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.napplet_desktop_open_failed
import com.vitorpamplona.amethyst.commons.resources.nsite_open_failed
import com.vitorpamplona.amethyst.commons.resources.web_notifications
import com.vitorpamplona.amethyst.commons.resources.web_notifications_blocked
import com.vitorpamplona.amethyst.commons.resources.web_notifications_description
import com.vitorpamplona.amethyst.commons.resources.webxdc_open_failed
import com.vitorpamplona.amethyst.commons.speech.SpeechEngine
import com.vitorpamplona.amethyst.commons.ui.map.TileGeocacheMapTab
import com.vitorpamplona.amethyst.commons.ui.map.TileGeohashLocationPickerContent
import com.vitorpamplona.amethyst.commons.ui.map.TileGeohashLocationPickerDialog
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.LocalAppNav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.DeviceAroundMeLocationLabel
import com.vitorpamplona.amethyst.commons.ui.platform.AppLauncher
import com.vitorpamplona.amethyst.commons.ui.platform.AppPlatform
import com.vitorpamplona.amethyst.commons.ui.platform.InlineNappletStatus
import com.vitorpamplona.amethyst.commons.ui.platform.Toaster
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.qrcode.ScanOutcome
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SystemNotificationSettings
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.wallet.BrowserWalletProbe
import com.vitorpamplona.amethyst.commons.ui.wallet.WalletAppProbe
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.web.call.WebCallCoordinator
import com.vitorpamplona.amethyst.web.napplet.WebAppLauncher
import com.vitorpamplona.amethyst.web.napplet.WebHeldNappletPane
import com.vitorpamplona.amethyst.web.napplet.WebHeldPaperSession
import com.vitorpamplona.amethyst.web.napplet.WebInlineNappletPane
import com.vitorpamplona.amethyst.web.napplet.WebNappletHost
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip5aStaticWebsites.tags.PathTag
import com.vitorpamplona.quartz.nip5dNapplets.NappletManifest
import com.vitorpamplona.quartz.nipACWebRtcCalls.tags.CallType
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.launch
import com.vitorpamplona.amethyst.commons.ui.navigation.bottombars.AppBottomBar as SharedAppBottomBar
import kotlin.js.ExperimentalWasmJsInterop

/** The web's [AppPlatform]: the shared bars and maps, a browser tab for web links, and no Tor, which a page can't use. */
class WebAppPlatform internal constructor(
    private val notifications: WebNotifications,
    private val calls: WebCallCoordinator,
    private val nestRooms: () -> WebNestRoomCoordinator,
    private val nappletHost: () -> WebNappletHost,
) : AppPlatform {
    override val appVersionName: String get() = WebBuildInfo.VERSION_NAME

    override val appFlavor: String get() = "web"

    override val supportsTor: Boolean get() = false

    // Only Chromium tells a page that the connection is mobile data.
    override val detectsMeteredConnections: Boolean get() = isMeteredConnection()

    override val supportsRemoteSignerLogin: Boolean get() = true

    override val signsInBackground: Boolean get() = false

    override val webOrigin: String get() = pageOrigin()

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

    @Composable
    override fun CalendarReminderDelivery() = CalendarRemindersNeed(notifications)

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

    /** The chat's call buttons. The browser asks for the microphone and the camera while it opens them. */
    @Composable
    override fun rememberCallStarter(
        peers: Set<HexKey>,
        callType: CallType,
    ): (() -> Unit)? = if (calls.callsAvailable) remember(peers, callType) { { calls.startCall(peers, callType) } } else null

    override val speech: SpeechEngine? = if (canSpeak()) WebSpeech else null

    @Composable
    override fun SpeakNameButton(name: String) = WebSpeakNameButton(name)

    override val hasGeocacheMap: Boolean get() = true

    override val walletApps: WalletAppProbe = BrowserWalletProbe()

    @Composable
    override fun GeocacheMapTab(
        feedContentState: FeedContentState,
        accountViewModel: AccountViewModel,
        nav: INav,
    ) = TileGeocacheMapTab(feedContentState, accountViewModel, nav)

    @Composable
    override fun AroundMeLocationLabel() = DeviceAroundMeLocationLabel()

    override fun openNestRoom(addressValue: String) {
        if (canPlayAudioRooms()) nestRooms().open(addressValue)
    }

    // The shared bar, imported under another name: inside this override the bare name is the override.
    @Composable
    override fun AppBottomBar(
        selectedRoute: Route?,
        nav: INav,
        accountViewModel: AccountViewModel,
        onClick: (Route) -> Unit,
    ) = SharedAppBottomBar(selectedRoute, nav, accountViewModel, onClick)

    @Composable
    override fun rememberAppLauncher(): AppLauncher {
        val toaster = rememberToaster()
        val nappletFailed = stringRes(Res.string.napplet_desktop_open_failed)
        val siteFailed = stringRes(Res.string.nsite_open_failed)
        val webxdcFailed = stringRes(Res.string.webxdc_open_failed)
        val appNav = LocalAppNav.current
        return remember(toaster, nappletFailed, siteFailed, webxdcFailed, appNav) { WebAppLauncher(nappletHost, toaster, nappletFailed, siteFailed, webxdcFailed, appNav) }
    }

    @Composable
    override fun PrefetchNappletFiles(
        author: String,
        identifier: String,
        paths: List<PathTag>,
        servers: List<String>,
    ) {
        LaunchedEffect(author, identifier, paths, servers) { runCatchingCancellable { nappletHost().prefetch(author, identifier, paths, servers) } }
    }

    // A sandboxed frame in the note, on the same session core as an app screen.
    override val runsNappletsInline: Boolean get() = true

    @Composable
    override fun InlineNappletSurface(
        manifest: NappletManifest,
        instanceId: String,
        onStatus: (InlineNappletStatus) -> Unit,
        modifier: Modifier,
    ) {
        val host = nappletHost()
        WebInlineNappletPane(host, instanceId, onStatus, modifier) { host.openInline(manifest, instanceId) }
    }

    @Composable
    override fun InlineWebxdcSurface(
        app: WebxdcApp,
        postId: HexKey,
        poster: HexKey,
        instanceId: String,
        onStatus: (InlineNappletStatus) -> Unit,
        modifier: Modifier,
    ) {
        val host = nappletHost()
        WebInlineNappletPane(host, instanceId, onStatus, modifier) { host.openInlineWebxdc(app, postId, poster, instanceId) }
    }

    @Composable
    override fun InlinePaperSurface(
        html: String,
        title: String,
        instanceId: String,
        onStatus: (InlineNappletStatus) -> Unit,
        modifier: Modifier,
        takesWheel: Boolean,
    ) {
        val host = nappletHost()
        // Held by the screen's back-stack entry: a tab switch and back keeps the page where the reader left it.
        val holder = viewModel(key = "front-page-paper") { WebHeldPaperSession(host) }
        val session = remember(holder, instanceId, html, title) { holder.open(instanceId, html, title) }
        WebHeldNappletPane(session, instanceId, onStatus, modifier, fillsScreen = takesWheel)
    }
}
