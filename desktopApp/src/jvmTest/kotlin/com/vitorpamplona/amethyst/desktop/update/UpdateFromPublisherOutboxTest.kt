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
package com.vitorpamplona.amethyst.desktop.update

import com.vitorpamplona.amethyst.commons.appupdate.AvailableUpdate
import com.vitorpamplona.amethyst.commons.appupdate.DesktopAssetNames
import com.vitorpamplona.amethyst.commons.appupdate.DesktopPackage
import com.vitorpamplona.amethyst.commons.appupdate.DesktopRelease
import com.vitorpamplona.amethyst.commons.appupdate.DesktopReleaseEvents
import com.vitorpamplona.amethyst.commons.appupdate.HashedDesktopAsset
import com.vitorpamplona.amethyst.commons.appupdate.Nip82ReleaseEvents
import com.vitorpamplona.amethyst.commons.appupdate.Nip82UpdateFinder
import com.vitorpamplona.amethyst.commons.appupdate.Nip82UpdateSource
import com.vitorpamplona.amethyst.commons.appupdate.UpdateTarget
import com.vitorpamplona.amethyst.desktop.testrelay.LaunchFixtureRelay
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.inprocess.InProcessWebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * The updater reads releases from the publisher's NIP-65 outbox, not only from its fixed relays:
 * a release that only the outbox relay holds is still found, through the kind:10002 the fixed
 * relay serves.
 */
class UpdateFromPublisherOutboxTest {
    private val publisher = NostrSignerSync()
    private val version = "9.0.0"
    private val target = UpdateTarget("linux-x86_64", listOf(DesktopPackage.APPIMAGE))
    private val fixedUrl = NormalizedRelayUrl("wss://fixed.test.invalid/")
    private val outboxUrl = NormalizedRelayUrl("wss://outbox.test.invalid/")

    private fun releaseEvents(): List<Event> {
        val filename = "amethyst-desktop-$version-x86_64.AppImage"
        val asset =
            publisher.sign(
                DesktopReleaseEvents.asset(
                    HashedDesktopAsset(DesktopAssetNames.classify(filename, version)!!, "ab".repeat(32), 10L, "https://updates.test/$filename"),
                    version,
                ),
            )
        return listOf(asset, publisher.sign(Nip82ReleaseEvents.release(DesktopRelease.APP_ID, publisher.pubKey, version, "notes", listOf(asset), null)))
    }

    /** Two in-process relays, told apart by URL: [fixedUrl] gets [fixed], anything else [outbox]. */
    private class TwoRelays(
        private val fixedUrl: NormalizedRelayUrl,
        private val fixed: LaunchFixtureRelay,
        private val outbox: LaunchFixtureRelay,
    ) : WebsocketBuilder {
        override fun build(
            url: NormalizedRelayUrl,
            out: WebSocketListener,
        ): WebSocket = InProcessWebSocket(if (url == fixedUrl) fixed.server else outbox.server, out)
    }

    private fun findWith(fixedEvents: List<Event>): AvailableUpdate? =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                LaunchFixtureRelay.open(fixedEvents).use { fixed ->
                    LaunchFixtureRelay.open(releaseEvents()).use { outbox ->
                        val client = NostrClient(TwoRelays(fixedUrl, fixed, outbox), parentScope = scope)
                        Nip82UpdateSource(
                            client = client,
                            relays = listOf(fixedUrl.url),
                            indexRelays = emptyList(),
                            finder = Nip82UpdateFinder(publisher = publisher.pubKey),
                            publisher = publisher.pubKey,
                            idleTimeoutMs = 3_000,
                        ).findUpdate("1.0.0", target)
                    }
                }
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun findsAReleaseOnlyThePublishersOutboxHolds() {
        val relayList = AdvertisedRelayListEvent.create(listOf(AdvertisedRelayInfo(outboxUrl, AdvertisedRelayType.BOTH)), publisher)
        val update = assertNotNull(findWith(listOf(relayList)))
        assertEquals(version, update.version)
    }

    @Test
    fun withoutARelayListOnlyTheFixedRelaysAreRead() {
        assertNull(findWith(emptyList()))
    }

    @Test
    fun ignoresARelayListSignedBySomeoneElse() {
        val impostor = NostrSignerSync()
        val relayList = AdvertisedRelayListEvent.create(listOf(AdvertisedRelayInfo(outboxUrl, AdvertisedRelayType.BOTH)), impostor)
        assertNull(findWith(listOf(relayList)))
    }
}
