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
package com.vitorpamplona.amethyst.ui.platform

import com.vitorpamplona.amethyst.Amethyst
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
import com.vitorpamplona.amethyst.commons.keystorage.SecureKeyStorage
import com.vitorpamplona.amethyst.commons.keystorage.SecureKeyStorageVault
import com.vitorpamplona.amethyst.commons.model.dock.DockLayoutPreferences
import com.vitorpamplona.amethyst.commons.model.location.DeviceLocation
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
import com.vitorpamplona.amethyst.commons.service.ai.AltTextSuggester
import com.vitorpamplona.amethyst.commons.service.namecoin.NamecoinClients
import com.vitorpamplona.amethyst.commons.service.pow.PoWPublishQueue
import com.vitorpamplona.amethyst.commons.service.upload.BlossomBlobClient
import com.vitorpamplona.amethyst.commons.service.upload.blossom.BlossomMirrorQueue
import com.vitorpamplona.amethyst.commons.tor.ManualTorRotationResult
import com.vitorpamplona.amethyst.commons.tor.TorServiceStatus
import com.vitorpamplona.amethyst.commons.tor.TorSettingsFlow
import com.vitorpamplona.amethyst.service.ai.MLKitImageLabelService
import com.vitorpamplona.amethyst.service.calendar.CalendarReminderWorker
import com.vitorpamplona.amethyst.service.location.CachedReversedGeoLocations
import com.vitorpamplona.cordn.client.CordnBlobStore
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinNameResolver
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * [AppServices] over the main process's app modules. Every member is a getter, so installing
 * this object costs nothing and is safe in the `:napplet` process, where `Amethyst.instance` is
 * never built, as long as nothing there reads it.
 */
object AndroidAppServices : AppServices {
    override val favoriteApps: FavoriteAppsRegistry get() = Amethyst.instance.favoriteApps

    override val browserHistory: BrowserHistoryRegistry get() = Amethyst.instance.browserHistory

    override val browserIcons: BrowserIconRegistry get() = Amethyst.instance.browserIcons

    override val nappletPermissionLedger: NappletPermissionLedger get() = Amethyst.instance.nappletPermissionLedger

    override val signerPermissionStore: NostrSignerPermissionStore get() = Amethyst.instance.signerPermissionStore

    override val torSettings: TorSettingsFlow get() = Amethyst.instance.torPrefs.value

    override suspend fun rotateTorCircuits(): ManualTorRotationResult = Amethyst.instance.torManager.rotateCircuitsManually()

    override val torBootstrapped: Flow<Boolean> get() =
        Amethyst.instance.torManager.status
            .map { it.isFullyBootstrapped }

    // The manager's own status: one TorServiceStatus for every front end now, Bootstrapping
    // included (the shared UI treats it as still connecting, see isHoldingRelays).
    override val torStatus: Flow<TorServiceStatus> get() = Amethyst.instance.torManager.status

    // The failure the 60s Tor dialog shows. It already measures across the self-heal restarts,
    // which pass through Off and would restart a plain timer on the status.
    override val torStuck: Flow<Boolean> get() = Amethyst.instance.torManager.connectionFailure

    override val drawerSectionCollapsePrefs: DrawerSectionCollapsePreferences get() = Amethyst.instance.drawerSectionCollapsePrefs

    override val paneWidthPrefs: PaneWidthPreferences get() = Amethyst.instance.paneWidthPrefs

    override val dockLayoutPrefs: DockLayoutPreferences get() = Amethyst.instance.dockLayoutPrefs

    override val scheduledPostStore: ScheduledPostStore get() = Amethyst.instance.scheduledPostStore

    override val frontPagePrinters: FrontPagePrinters get() = Amethyst.instance.frontPagePrinters

    override val routstr: RoutstrService get() = Amethyst.instance.routstr

    override val frontPageScheduler: FrontPageScheduler get() = Amethyst.instance.frontPageScheduler

    override val appStores: AppPreferenceStores get() = Amethyst.instance.appStores

    override fun cordnBlobStore(servers: List<String>): CordnBlobStore = BlossomCordnBlobStore(servers, Amethyst.instance::blossomClient)

    override fun blossomClient(serverBaseUrl: String): BlossomBlobClient = Amethyst.instance.blossomClient(serverBaseUrl)

    override val blossomMirrorQueue: BlossomMirrorQueue get() = Amethyst.instance.blossomMirrorQueue

    override fun setCalendarRemindersScheduled(enabled: Boolean) {
        val context = Amethyst.instance.appContext
        if (enabled) CalendarReminderWorker.schedule(context) else CalendarReminderWorker.cancel(context)
    }

    override val namecoinResolver: NamecoinNameResolver get() = Amethyst.instance.namecoinResolver

    override val namecoinSettings: NamecoinSettingsStore get() = Amethyst.instance.namecoinPrefs

    override val namecoinClients: NamecoinClients get() = Amethyst.instance.namecoinServices

    override val otsSettings: OtsSettingsStore get() = Amethyst.instance.otsPrefs

    override val nip46ClientStore: Nip46ClientStore get() = Amethyst.instance.nip46ClientStore

    override val nip86Executor: Nip86Executor by lazy { Nip86Retriever(Amethyst.instance::okHttpClientForRelay) }

    override val hostingHttp: HostingHttp by lazy { OkHttpHostingHttp(Amethyst.instance.roleBasedHttpClientBuilder::okHttpClientForNip05) }

    override val stringPreviews: StringPreviewSource by lazy { StringPreviewSources.of(Amethyst.instance.roleBasedHttpClientBuilder::okHttpClientForImage) }

    override val hostingSecrets: HostingSecrets by lazy { HostingSecrets(SecureKeyStorageVault(SecureKeyStorage.create(Amethyst.instance.appContext))) }

    override val blossomServerFinder: BlossomServerFinder = AndroidBlossomServerFinder

    override val deviceLocation: DeviceLocation get() = Amethyst.instance.locationManager

    override fun cachedPlaceName(geohash: String): String? = CachedReversedGeoLocations.cached(geohash)

    override fun createAltTextSuggester(): AltTextSuggester = MLKitImageLabelService(Amethyst.instance.appContext)

    override val authCoordinator: AuthCoordinator get() = Amethyst.instance.authCoordinator

    override val powPublishQueue: PoWPublishQueue get() = Amethyst.instance.powPublishQueue

    override suspend fun takeCrashReport(): String? = Amethyst.instance.crashReportCache.loadAndDelete()
}

/** [BlossomServerFinder] over the app's BUD-10 resolver, read lazily (main process only). */
private object AndroidBlossomServerFinder : BlossomServerFinder {
    override fun cachedServerUrl(blossomUri: String): String? =
        Amethyst.instance.blossomResolver
            .cachedFindServer(blossomUri)
            ?.serverUrl

    override suspend fun findServerUrl(blossomUri: String): String? =
        Amethyst.instance.blossomResolver
            .findServers(blossomUri)
            ?.serverUrl
}
