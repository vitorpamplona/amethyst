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
package com.vitorpamplona.amethyst.desktop.app

import com.vitorpamplona.amethyst.commons.browser.BrowserHistoryRegistry
import com.vitorpamplona.amethyst.commons.browser.BrowserIconRegistry
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.Nip46ClientStore
import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrSignerPermissionStore
import com.vitorpamplona.amethyst.commons.cordn.BlossomCordnBlobStore
import com.vitorpamplona.amethyst.commons.favorites.FavoriteAppsRegistry
import com.vitorpamplona.amethyst.commons.frontpage.FrontPagePrinters
import com.vitorpamplona.amethyst.commons.frontpage.FrontPageScheduler
import com.vitorpamplona.amethyst.commons.hosting.HostingHttp
import com.vitorpamplona.amethyst.commons.hosting.HostingSecrets
import com.vitorpamplona.amethyst.commons.hosting.OkHttpHostingHttp
import com.vitorpamplona.amethyst.commons.model.dock.DockLayoutPreferences
import com.vitorpamplona.amethyst.commons.model.preferences.AppPreferenceStores
import com.vitorpamplona.amethyst.commons.model.preferences.DrawerSectionCollapsePreferences
import com.vitorpamplona.amethyst.commons.model.preferences.NamecoinSettingsStore
import com.vitorpamplona.amethyst.commons.model.preferences.OtsSettingsStore
import com.vitorpamplona.amethyst.commons.model.preferences.PaneWidthPreferences
import com.vitorpamplona.amethyst.commons.napplet.permissions.NappletPermissionLedger
import com.vitorpamplona.amethyst.commons.nip34Git.translations.StringPreviewSource
import com.vitorpamplona.amethyst.commons.nip34Git.translations.StringPreviewSources
import com.vitorpamplona.amethyst.commons.relayClient.auth.AuthCoordinator
import com.vitorpamplona.amethyst.commons.relayManagement.Nip86Executor
import com.vitorpamplona.amethyst.commons.relayManagement.Nip86Retriever
import com.vitorpamplona.amethyst.commons.routstr.RoutstrService
import com.vitorpamplona.amethyst.commons.scheduledposts.ScheduledPostStore
import com.vitorpamplona.amethyst.commons.service.AppServices
import com.vitorpamplona.amethyst.commons.service.BlossomServerFinder
import com.vitorpamplona.amethyst.commons.service.namecoin.NamecoinClients
import com.vitorpamplona.amethyst.commons.service.pow.PoWPublishQueue
import com.vitorpamplona.amethyst.commons.service.upload.BlossomBlobClient
import com.vitorpamplona.amethyst.commons.service.upload.blossom.BlossomMirrorQueue
import com.vitorpamplona.amethyst.commons.tor.ManualTorRotationResult
import com.vitorpamplona.amethyst.commons.tor.TorServiceStatus
import com.vitorpamplona.amethyst.commons.tor.TorSettingsFlow
import com.vitorpamplona.cordn.client.CordnBlobStore
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinNameResolver
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.concurrent.atomic.AtomicReference

/** The app-wide stores the shared screens read on desktop, all from [modules]. */
class DesktopAppServices(
    private val modules: DesktopAppModules,
) : AppServices {
    override val favoriteApps: FavoriteAppsRegistry get() = modules.favoriteApps

    override val browserHistory: BrowserHistoryRegistry get() = modules.browserHistory

    override val browserIcons: BrowserIconRegistry get() = modules.browserIcons

    override val nappletPermissionLedger: NappletPermissionLedger get() = modules.nappletPermissionLedger

    override val signerPermissionStore: NostrSignerPermissionStore get() = modules.signerPermissionStore

    override val torSettings: TorSettingsFlow get() = modules.torPrefs.value

    override suspend fun rotateTorCircuits(): ManualTorRotationResult = modules.torManager.rotateCircuitsManually()

    override val torBootstrapped: Flow<Boolean> get() = modules.torManager.status.map { it.isFullyBootstrapped }

    override val torStatus: Flow<TorServiceStatus> get() = modules.torManager.status

    override val torStuck: Flow<Boolean> get() = modules.torManager.connectionFailure

    override val drawerSectionCollapsePrefs: DrawerSectionCollapsePreferences get() = modules.drawerSectionCollapsePrefs

    override val paneWidthPrefs: PaneWidthPreferences get() = modules.paneWidthPrefs

    override val dockLayoutPrefs: DockLayoutPreferences get() = modules.dockLayoutPrefs

    override val scheduledPostStore: ScheduledPostStore get() = modules.scheduledPostStore

    override val frontPagePrinters: FrontPagePrinters get() = modules.frontPagePrinters

    override val routstr: RoutstrService get() = modules.routstr

    override val frontPageScheduler: FrontPageScheduler get() = modules.frontPageScheduler

    override val appStores: AppPreferenceStores get() = modules.appStores

    override val namecoinResolver: NamecoinNameResolver get() = modules.namecoinServices.resolver

    override val namecoinSettings: NamecoinSettingsStore get() = modules.namecoinPrefs

    override val namecoinClients: NamecoinClients get() = modules.namecoinServices

    override val otsSettings: OtsSettingsStore get() = modules.otsPrefs

    override val nip86Executor: Nip86Executor by lazy { Nip86Retriever(modules::okHttpClientForRelay) }

    override val hostingHttp: HostingHttp by lazy { OkHttpHostingHttp(modules.roleBasedHttpClientBuilder::okHttpClientForNip05) }

    override val stringPreviews: StringPreviewSource by lazy { StringPreviewSources.of(modules.roleBasedHttpClientBuilder::okHttpClientForImage) }

    override val hostingSecrets: HostingSecrets get() = modules.hostingSecrets

    override val nip46ClientStore: Nip46ClientStore get() = modules.nip46ClientStore

    override suspend fun takeCrashReport(): String? = modules.crashReportCache.loadAndDelete()

    private val reportToSend = AtomicReference<String?>(null)

    /** Hands the rebuilt window a report the user chose to send from the crash window. */
    fun sendCrashReport(report: String) = reportToSend.set(report)

    override fun takeCrashReportToSend(): String? = reportToSend.getAndSet(null)

    override fun blossomClient(serverBaseUrl: String): BlossomBlobClient = modules.blossomClient(serverBaseUrl)

    override val blossomMirrorQueue: BlossomMirrorQueue get() = modules.blossomMirrorQueue

    override fun cordnBlobStore(servers: List<String>): CordnBlobStore = BlossomCordnBlobStore(servers, modules::blossomClient)

    override val authCoordinator: AuthCoordinator get() = modules.authCoordinator

    override val powPublishQueue: PoWPublishQueue get() = modules.powPublishQueue

    override val blossomServerFinder: BlossomServerFinder =
        object : BlossomServerFinder {
            override fun cachedServerUrl(blossomUri: String): String? = modules.blossomResolver.cachedFindServer(blossomUri)?.serverUrl

            override suspend fun findServerUrl(blossomUri: String): String? = modules.blossomResolver.findServers(blossomUri)?.serverUrl
        }
}
