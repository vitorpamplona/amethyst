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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.account.AccountSessionManager
import com.vitorpamplona.amethyst.commons.browser.BrowserChrome
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.notifications.NotificationClickPlan
import com.vitorpamplona.amethyst.commons.notifications.NotificationClickRules
import com.vitorpamplona.amethyst.commons.privacylock.PrivacyLockSettings
import com.vitorpamplona.amethyst.commons.ui.app.AppRoot
import com.vitorpamplona.amethyst.commons.ui.app.RedialRelaysOnReturn
import com.vitorpamplona.amethyst.commons.ui.connectedApps.consent.Nip46ConsentDialogs
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.DockPanelSpec
import com.vitorpamplona.amethyst.commons.ui.navigation.host.NavDestinations
import com.vitorpamplona.amethyst.commons.ui.navigation.host.UnavailableScreen
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composableFromEndArgs
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.Nav
import com.vitorpamplona.amethyst.commons.ui.platform.AppBottomBar
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.assistant.AssistantWatchIndicator
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.assistant.assistantDestinations
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.assistant.assistantDockPanel
import com.vitorpamplona.amethyst.commons.ui.tor.TorConnectionFailureDialog
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.ios.browser.IosWebLinks
import com.vitorpamplona.amethyst.ios.browser.IosWebPageScreen
import com.vitorpamplona.amethyst.ios.call.IosCallLayer
import com.vitorpamplona.amethyst.ios.napplet.IosNostrAppScreen
import com.vitorpamplona.amethyst.ios.nests.IosNestRoomLayer
import com.vitorpamplona.amethyst.ios.notifications.IosNotificationClicks
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import kotlinx.coroutines.flow.filterNotNull

/**
 * iOS's answers to the shared app root. The window size picks the shell, as everywhere: the bottom
 * bar on a phone, the rail or the drawer on an iPad.
 */
internal class IosAppRoot(
    private val modules: IosAppModules,
) : AppRoot {
    private val host by lazy { IosAccountViewModelHost(modules) }

    // iOS's left-edge swipe is back: on a pushed screen it pops it instead of opening the drawer.
    override val edgeSwipePopsScreens: Boolean get() = true

    override val privacyLockSettings: PrivacyLockSettings get() = modules.privacyLockSettings

    override fun createAccountViewModel(account: Account): AccountViewModel =
        AccountViewModel(
            account = account,
            settings = modules.uiState,
            torSettings = modules.torPrefs.value,
            dataSources = modules.sources,
            httpClientBuilder = modules.roleBasedHttpClientBuilder,
            nip05ClientBuilder = { modules.nip05Client },
            host = host,
        )

    /**
     * While the app is on screen: the relay pool stays connected and re-dials the relays whose
     * route changed, and the Tor route stays collected, which is what runs Tor (TorManager starts
     * it for as long as its status is watched). As on Android, Tor's stuck dialog sits here too.
     */
    @Composable
    override fun AppEffects() {
        modules.relayProxyClientConnector.relayServices.collectAsStateWithLifecycle()
        RedialRelaysOnReturn(modules.relayProxyClientConnector.foreground)
        modules.httpClients.torRoute.collectAsStateWithLifecycle()

        TorConnectionFailureDialog(modules.torManager)
    }

    /**
     * The call screen over the app while a call is up, following the logged-in account's calls, and
     * the audio room the user is in (full screen, or minimized over the app). What the NIP-46 bunker asks
     * comes over them.
     */
    @Composable
    override fun NavigationEffects(
        accountViewModel: AccountViewModel,
        nav: Nav,
        sessionManager: AccountSessionManager,
    ) {
        IosCallLayer(modules.calls, accountViewModel)
        IosNestRoomLayer(modules.nestRooms, accountViewModel, nav)
        Nip46ConsentDialogs(modules.nip46Consent, accountViewModel)
        // Web links opened anywhere in the app (a note, a profile, a setting) open in the in-app browser.
        IosWebLinks.Opener(nav) { modules.nappletHost.browser }
        // A tapped notification (a reminder, a mention, a message) opens what it is about in the account
        // it was for, on a new stack as a link does on Android.
        LaunchedEffect(nav, accountViewModel) {
            IosNotificationClicks.pending.filterNotNull().collect { click ->
                IosNotificationClicks.pending.value = null
                val account = accountViewModel.account
                val savedNpubs = sessionManager.localPreferences.allSavedAccounts().mapTo(HashSet()) { it.npub }
                when (val plan = NotificationClickRules.plan(click, account.signer.pubKey) { hex -> hex.hexToByteArray().toNpub() in savedNpubs }) {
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
        // A napplet as a screen of its own (plans/2026-11-26-ios-napplets.md, N5), as on the desktop.
        destinations.composableFromEndArgs<Route.NostrApp>(capWidth = false) { route -> IosNostrAppScreen(route, nav, modules.nappletHost, accountViewModel) }
        // The in-app browser (plans/2026-11-29-ios-browser.md): a web page as a screen, on WKWebView with
        // the shared chrome, as Android's browser windows and the desktop's page screens.
        destinations.composableFromEndArgs<Route.WebPage>(capWidth = false) { route ->
            IosWebPageScreen(route.id, route.url, route.preferTor, BrowserChrome.Presentation.FULL_SCREEN, nav, modules.nappletHost.browser, accountViewModel)
        }
        // A web app pinned to the bottom bar: the same page as a tab, with the bar under it, as on Android.
        destinations.composableFromEndArgs<Route.WebApp>(capWidth = false) { route ->
            IosWebPageScreen(PINNED_WEB_APP + route.url, route.url, false, BrowserChrome.Presentation.EMBEDDED, nav, modules.nappletHost.browser, accountViewModel) {
                AppBottomBar(route, nav, accountViewModel) { next -> nav.navBottomBar(next) }
            }
        }
        // The NIP-82 software catalogue ("App Store" in the menu) lists apps to download and install,
        // mostly Android ones. An app that offers a store of other apps is rejected by App Review
        // (guideline 3.2.2(i)), so iOS leaves it out; a software app note in a feed still renders,
        // and opening one shows its note (UnavailableScreen).
        destinations.withdraw(listOf(Route.SoftwareApps::class, Route.SoftwareAppDetail::class))
        // Scheduled posts are hidden on iOS (plans/2026-10-09-ios-app.md, B13): iOS runs background
        // work when it decides, so nothing could publish a post at its time. The host keeps no store,
        // which hides the composer's Schedule button; this takes the list and its menu row away.
        destinations.withdraw(listOf(Route.ScheduledPosts::class))
        // No on-device translator yet (TranslationPlatform.None; Apple's Translation framework is
        // Swift-only): the Translations screen only feeds one, so its settings row would do nothing.
        destinations.withdraw(listOf(Route.UserSettings::class))
        // Screens still in jvmAndroid (A4) have ways in from links in notes: the closest screen
        // there is (the note) or a notice, never a crash.
        destinations.unavailable { route -> UnavailableScreen(route, accountViewModel, nav) }
    }

    /** The assistant beside the screen, where the window is wide enough for the dock (an iPad). */
    override fun dockPanels(accountViewModel: AccountViewModel): List<DockPanelSpec> = listOf(assistantDockPanel(modules.assistant))

    /** A relay watch the assistant left running while the user is elsewhere in the app. */
    @Composable
    override fun ShellOverlay(accountViewModel: AccountViewModel) {
        AssistantWatchIndicator(modules.assistant, accountViewModel)
    }

    companion object {
        /** A pinned web app's page id: one page per pinned address, kept while its tab's screen lives. */
        const val PINNED_WEB_APP = "pinned:"
    }
}
