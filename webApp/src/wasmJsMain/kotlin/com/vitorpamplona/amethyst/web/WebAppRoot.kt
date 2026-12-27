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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.account.AccountSessionManager
import com.vitorpamplona.amethyst.commons.account.anyBunkerRunning
import com.vitorpamplona.amethyst.commons.keystorage.KeyStorageController
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationClickPlan
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationClickRules
import com.vitorpamplona.amethyst.commons.moderation.notifications.PermissionState
import com.vitorpamplona.amethyst.commons.privacylock.PrivacyLockSettings
import com.vitorpamplona.amethyst.commons.ui.app.AppRoot
import com.vitorpamplona.amethyst.commons.ui.app.RedialRelaysOnReturn
import com.vitorpamplona.amethyst.commons.ui.connectedApps.consent.Nip46ConsentDialogs
import com.vitorpamplona.amethyst.commons.ui.keystorage.KeyNotKeptDialog
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.DockPanelSpec
import com.vitorpamplona.amethyst.commons.ui.navigation.host.NavDestinations
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composableFromBottomArgs
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composableFromEndArgs
import com.vitorpamplona.amethyst.commons.ui.navigation.host.UnavailableScreen
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.Nav
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.assistant.AssistantWatchIndicator
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.assistant.assistantDestinations
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.assistant.assistantDockPanel
import com.vitorpamplona.amethyst.commons.ui.wallet.BrowserWalletPrompts
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.web.call.WebCallLayer
import com.vitorpamplona.amethyst.web.napplet.WebNostrAppScreen
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import kotlinx.coroutines.flow.filterNotNull

/** The web's answers to the shared app root. The window size picks the shell, as everywhere. */
class WebAppRoot(
    private val modules: WebAppModules,
) : AppRoot {
    private val host by lazy { WebAccountViewModelHost(modules) }

    override val privacyLockSettings: PrivacyLockSettings get() = modules.privacyLockSettings

    override val keyStorage: KeyStorageController get() = modules.keyStorageController

    override fun createAccountViewModel(account: Account): AccountViewModel =
        AccountViewModel(
            account = account,
            settings = modules.uiState,
            torSettings = modules.torSettings,
            dataSources = modules.graph.sources,
            httpClientBuilder = modules.roleBasedHttpClientBuilder,
            nip05ClientBuilder = { modules.nip05Client },
            host = host,
        )

    /**
     * The relay pool stays connected while the tab is shown, and redials what dropped on the way back.
     * With notifications on it stays connected in a hidden tab too: that is when they are for. So it
     * does while an account signs for other apps, which ask from a tab of their own.
     */
    @Composable
    override fun AppEffects() {
        val wantsNotifications by modules.notifications.settings.enabled
            .collectAsState()
        val permission by modules.notifications.dispatcher.permission
            .collectAsState()
        val signsForApps by remember { modules.accountsCache.anyBunkerRunning() }.collectAsState(false)
        val relayServices = modules.relayConnector.relayServices
        if (signsForApps || (wantsNotifications && permission == PermissionState.Granted)) relayServices.collectAsState() else relayServices.collectAsStateWithLifecycle()
        RedialRelaysOnReturn(modules.relayConnector.foreground)
        KeyNotKeptDialog(modules.sessionStore.keyVaultFailure, description = null, onDismiss = modules.sessionStore::clearKeyVaultFailure)
        BrowserWalletPrompts()
    }

    /** The browser's back and forward buttons and its address bar follow the screens, and a clicked notification opens what it was about. */
    @Composable
    override fun NavigationEffects(
        accountViewModel: AccountViewModel,
        nav: Nav,
        sessionManager: AccountSessionManager,
    ) {
        BrowserHistoryEffect(nav)
        if (canPlayAudioRooms()) WebNestRoomLayer(modules.nestRooms, accountViewModel, nav, modules.relayConnector.relayServices)
        WebCallLayer(modules.calls, accountViewModel, modules.relayConnector.relayServices)
        IncomingSharesEffect(nav)
        Nip46ConsentDialogs(modules.nip46Consent, accountViewModel)
        LaunchedEffect(nav, accountViewModel) {
            val clicks = modules.notifications.clicks
            clicks.pending.filterNotNull().collect { click ->
                clicks.pending.value = null
                val account = accountViewModel.account
                val saved = sessionManager.localPreferences.allSavedAccounts().mapTo(HashSet()) { it.npub }
                when (val plan = NotificationClickRules.plan(click, account.signer.pubKey) { hex -> hex.hexToByteArray().toNpub() in saved }) {
                    is NotificationClickPlan.Open -> {
                        NotificationClickRules.routeFor(plan.target, account)?.let { nav.newStack(it) }
                    }

                    is NotificationClickPlan.SwitchAndOpen -> {
                        sessionManager.checkAndSwitchUserSync(plan.account.hexToByteArray().toNpub()) { switched ->
                            plan.target?.let { NotificationClickRules.routeFor(it, switched) }
                        }
                    }

                    NotificationClickPlan.ShowOnly -> {}
                }
            }
        }
    }

    override fun registerDestinations(
        destinations: NavDestinations,
        accountViewModel: AccountViewModel,
    ) {
        // The assistant on the user's AI key, as on Android (its menu entry shows once the route has a screen).
        destinations.assistantDestinations(modules.assistant, accountViewModel)
        destinations.withdraw(
            listOf(
                // Nothing publishes a post at its time once the tab is closed.
                Route.ScheduledPosts::class,
                // The Translations screen only feeds an on-device translator, and there is none here.
                Route.UserSettings::class,
            ),
        )
        // A browser without WebCodecs or an audio thread can't play an audio room.
        if (!canPlayAudioRooms()) destinations.withdraw(listOf(Route.Nests::class, Route.NestLobby::class, Route.EditNestsServers::class))
        // Napplets, nSites and webxdc apps, each in a sandboxed frame.
        destinations.composableFromEndArgs<Route.NostrApp>(capWidth = false) { WebNostrAppScreen(it, nav, modules.nappletHost, accountViewModel) }
        destinations.composableFromBottomArgs<Route.ScanQrImage> { SharedQrImageScreen(it.uri, accountViewModel, nav) }
        destinations.unavailable { route -> UnavailableScreen(route, accountViewModel, nav) }
    }

    /** The assistant beside the screen, where the window is wide enough for the dock. */
    override fun dockPanels(accountViewModel: AccountViewModel): List<DockPanelSpec> = listOf(assistantDockPanel(modules.assistant))

    /** A relay watch the assistant left running while the user is elsewhere in the app. */
    @Composable
    override fun ShellOverlay(accountViewModel: AccountViewModel) {
        AssistantWatchIndicator(modules.assistant, accountViewModel)
    }
}
