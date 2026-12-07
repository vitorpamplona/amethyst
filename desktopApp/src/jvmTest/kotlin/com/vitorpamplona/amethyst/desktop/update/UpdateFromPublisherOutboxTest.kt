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
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The updater reads releases from the publisher's NIP-65 outbox, not only from its fixed relays:
 * a release that only the outbox relay holds is still found, through the kind:10002 the fixed
 * relay (or, failing that, an index relay) serves.
 */
class UpdateFromPublisherOutboxTest {
    private val publisher = NostrSignerSync()
    private val version = "9.0.0"
    private val target = UpdateTarget("linux-x86_64", listOf(DesktopPackage.APPIMAGE))
    private val fixedUrl = NormalizedRelayUrl("wss://fixed.test.invalid/")
    private val indexUrl = NormalizedRelayUrl("wss://index.test.invalid/")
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

    private fun relayListOf(signer: NostrSignerSync) = AdvertisedRelayListEvent.create(listOf(AdvertisedRelayInfo(outboxUrl, AdvertisedRelayType.BOTH)), signer)

    /** In-process relays told apart by URL, recording which ones the client opened. */
    private class Relays(
        private val byUrl: Map<NormalizedRelayUrl, LaunchFixtureRelay>,
    ) : WebsocketBuilder {
        val opened = mutableSetOf<NormalizedRelayUrl>()

        override fun build(
            url: NormalizedRelayUrl,
            out: WebSocketListener,
        ): WebSocket {
            synchronized(opened) { opened += url }
            return InProcessWebSocket(byUrl.getValue(url).server, out)
        }
    }

    private class Outcome(
        val update: AvailableUpdate?,
        val opened: Set<NormalizedRelayUrl>,
    )

    private fun check(
        fixedEvents: List<Event>,
        indexEvents: List<Event> = emptyList(),
    ): Outcome =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val fixed = LaunchFixtureRelay.open(fixedEvents)
            val index = LaunchFixtureRelay.open(indexEvents)
            val outbox = LaunchFixtureRelay.open(releaseEvents())
            try {
                val relays = Relays(mapOf(fixedUrl to fixed, indexUrl to index, outboxUrl to outbox))
                val client = NostrClient(relays, parentScope = scope)
                val update =
                    Nip82UpdateSource(
                        client = client,
                        relays = listOf(fixedUrl.url),
                        indexRelays = listOf(indexUrl.url),
                        finder = Nip82UpdateFinder(publisher = publisher.pubKey),
                        publisher = publisher.pubKey,
                        idleTimeoutMs = 3_000,
                    ).findUpdate("1.0.0", target)
                Outcome(update, synchronized(relays.opened) { relays.opened.toSet() })
            } finally {
                fixed.close()
                index.close()
                outbox.close()
                scope.cancel()
            }
        }

    @Test
    fun findsAReleaseOnlyThePublishersOutboxHolds() {
        val outcome = check(fixedEvents = listOf(relayListOf(publisher)))
        assertEquals(version, assertNotNull(outcome.update).version)
        // The fixed relay had the list, so the indexers were never asked.
        assertFalse(indexUrl in outcome.opened, "opened ${outcome.opened}")
    }

    @Test
    fun asksTheIndexersWhenTheFixedRelaysLackTheList() {
        val outcome = check(fixedEvents = emptyList(), indexEvents = listOf(relayListOf(publisher)))
        assertEquals(version, assertNotNull(outcome.update).version)
        assertTrue(indexUrl in outcome.opened)
    }

    @Test
    fun withoutARelayListOnlyTheFixedRelaysAreRead() {
        val outcome = check(fixedEvents = emptyList())
        assertNull(outcome.update)
        assertFalse(outboxUrl in outcome.opened, "opened ${outcome.opened}")
    }

    @Test
    fun ignoresARelayListSignedBySomeoneElse() {
        assertNull(check(fixedEvents = listOf(relayListOf(NostrSignerSync()))).update)
    }

    /**
     * A relay serves a list claiming the publisher's pubkey with someone else's signature. The
     * relay's own author filter lets it through, so only the updater's signature check stops it.
     */
    @Test
    fun ignoresAForgedRelayListWithThePublishersPubkey() {
        val real = relayListOf(NostrSignerSync())
        val forged = AdvertisedRelayListEvent(real.id, publisher.pubKey, real.createdAt, real.tags, real.content, real.sig)
        val outcome = check(fixedEvents = listOf(forged))
        assertNull(outcome.update)
        assertFalse(outboxUrl in outcome.opened, "opened ${outcome.opened}")
    }
}
