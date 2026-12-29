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

import com.vitorpamplona.amethyst.commons.account.AccountInfo
import com.vitorpamplona.amethyst.commons.model.location.DeviceLocation
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationDismissal
import com.vitorpamplona.amethyst.commons.relays.eventsync.FileCopyCheckpoints
import com.vitorpamplona.amethyst.commons.relays.health.RelayHealthStore
import com.vitorpamplona.amethyst.commons.service.lnurl.LnurlHttpTransport
import com.vitorpamplona.amethyst.commons.service.pow.PoWJobFailure
import com.vitorpamplona.amethyst.commons.service.uploads.MediaUploader
import com.vitorpamplona.amethyst.commons.tor.MoneyOpRelayRouting
import com.vitorpamplona.amethyst.commons.tor.TorRelayEvaluation
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModelHost
import com.vitorpamplona.amethyst.commons.wot.onboarding.KtorTrustProviderHttp
import com.vitorpamplona.amethyst.commons.wot.onboarding.TrustProviderHttp
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.RelayAuthSnapshot
import com.vitorpamplona.quartz.nip01Core.relay.client.stats.RelayStats
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.nip19Bech32.bech32.bechToBytes
import kotlinx.collections.immutable.PersistentMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import platform.Foundation.NSURL
import platform.UIKit.UIApplication

/** What the shared account ViewModel asks of the platform, from [IosAppModules]. */
internal class IosAccountViewModelHost(
    private val modules: IosAppModules,
) : AccountViewModelHost {
    // UIApplicationDidReceiveMemoryWarningNotification, what Android reads from onTrimMemory; the
    // modules prune the cache on the same warning.
    override val memoryPressure: Flow<Unit> get() = modules.memoryPressure

    override val localBlossomCacheAvailable: Flow<Boolean> get() = flowOf(false)

    override val powPublishFailures: Flow<PoWJobFailure> get() = modules.powPublishQueue.failures

    override val relayStats: RelayStats get() = modules.relayStats

    // Relay health and latency for the relay screens, as on Android and the desktop.
    override val relayHealth: RelayHealthStore get() = modules.relayLatencyMonitor.store

    override fun relaySyncCheckpoints(pubKey: HexKey) = FileCopyCheckpoints.ofAccount(modules.filesPath, pubKey)

    override val websocketBuilder: WebsocketBuilder get() = modules.websocketBuilder

    override val lnurlTransport: LnurlHttpTransport get() = modules.lnurlTransport

    // A zap or payment's ad hoc relays follow the money-operations Tor setting, as on Android.
    override val moneyOpRelays: MoneyOpRelayRouting get() = modules.torRelayState

    override val torRelayEvaluation: StateFlow<TorRelayEvaluation> get() = modules.torRelayState.flow

    override val relayAuthState: StateFlow<PersistentMap<NormalizedRelayUrl, RelayAuthSnapshot>>
        get() = modules.authCoordinator.receiver.authStateFlow

    override val mediaUploader: MediaUploader get() = modules.mediaUploader

    override val savedAccounts: Flow<Set<HexKey>> =
        modules.sessionStore
            .accountsFlow()
            .map { toPubKeys(it) }
            .onStart { emit(toPubKeys(modules.sessionStore.allSavedAccounts())) }

    override val deviceLocation: DeviceLocation get() = modules.deviceLocation

    // Web of Trust provider sign-ups (Brainstorm's API) over the NIP-05 role, as on Android.
    override val trustProviderHttp: TrustProviderHttp by lazy { KtorTrustProviderHttp(modules.roleBasedHttpClientBuilder::ktorClientForNip05) }

    // The key-backup nudge for a freshly generated key, stored with the account as on the desktop.
    override suspend fun hasBackedUpKeys(npub: String): StateFlow<Boolean> = modules.sessionStore.hasBackedUpKeysFlow(npub)

    override suspend fun setHasBackedUpKeys(
        npub: String,
        value: Boolean,
    ) = modules.sessionStore.setHasBackedUpKeys(value, npub)

    override fun dismissNotificationFor(eventId: HexKey) = IosNotificationSubjects.dismiss(NotificationDismissal.OfEvent(eventId))

    override fun dismissNotificationsReadUpTo(
        npub: String,
        createdAt: Long,
    ) = IosNotificationSubjects.dismiss(NotificationDismissal.OfTab(npub.bechToBytes().toHexKey(), createdAt))

    override fun dismissConversationReadUpTo(
        npub: String,
        route: String,
        readUpTo: Long,
    ) = IosNotificationSubjects.dismiss(NotificationDismissal.OfConversation(npub.bechToBytes().toHexKey(), route, readUpTo))

    override fun openLightningWallet(invoice: String): Boolean {
        val url = NSURL.URLWithString("lightning:$invoice") ?: return false
        val app = UIApplication.sharedApplication
        if (!app.canOpenURL(url)) return false
        app.openURL(url, options = emptyMap<Any?, Any?>(), completionHandler = null)
        return true
    }

    private fun toPubKeys(accounts: List<AccountInfo>?): Set<HexKey> =
        accounts
            ?.mapNotNull {
                try {
                    it.npub.bechToBytes().toHexKey()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    null
                }
            }?.toSet() ?: emptySet()
}
