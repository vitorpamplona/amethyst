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
package com.vitorpamplona.amethyst.commons.model.nip46Signer

import com.vitorpamplona.amethyst.commons.connectedApps.nip46.Nip46PermissionAuthorizer
import com.vitorpamplona.amethyst.commons.connectedApps.signers.AppSignerPolicy
import com.vitorpamplona.amethyst.commons.domain.nip46.FollowSignerRelaysUseCase
import com.vitorpamplona.amethyst.commons.domain.nip46.NostrConnectLoginUseCase
import com.vitorpamplona.amethyst.commons.domain.nip46.SignerRelaysAnswer
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerClientMetadata
import com.vitorpamplona.quartz.nip46RemoteSigner.NostrConnectURI
import com.vitorpamplona.quartz.nip46RemoteSigner.signer.NostrSignerRemote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Amethyst's signer moving a `nostrconnect://` app off the relays the app picked and onto the
 * account's inbox relays (NIP-46 `switch_relays`), with Amethyst's own client on the other end.
 */
class Nip46SignerSwitchRelaysTest {
    private val appRelay = NormalizedRelayUrl("wss://app-relay.example.com/")
    private val inboxRelay = NormalizedRelayUrl("wss://inbox.example.com/")
    private val runRelay = NormalizedRelayUrl("wss://run.example.com/")

    private class Paired(
        val state: Nip46SignerState,
        val app: NostrSignerRemote,
        val coordinate: String,
    )

    /** Pairs an app whose code offered [appRelay], with the signer listening on [inboxRelay]. */
    private suspend fun pairApp(
        setup: Nip46SignerTestNet,
        prepare: (Nip46SignerState) -> Unit = {},
    ): Paired {
        val code = NostrConnectLoginUseCase.generateUri(KeyPair(), listOf(appRelay.url), BunkerClientMetadata(name = "App"))
        val coordinate = Nip46PermissionAuthorizer.coordinateFor(setup.identity.pubKey, code.ephemeralKeyPair.pubKey.toHexKey())
        // Already trusted, so pairing skips the consent dialog; used just now, so the idle prune keeps it.
        setup.ledger.setPolicy(coordinate, AppSignerPolicy.FULL_TRUST)
        setup.ledger.updateLastUsed(coordinate)

        val state = setup.signerState(setOf(inboxRelay))
        prepare(state)
        val login = setup.scope.async { NostrConnectLoginUseCase.awaitAndLogin(code, setup.client) }
        // The code's subscription is open before the signer answers.
        setup.awaitSubscribed(appRelay, code.ephemeralKeyPair.pubKey.toHexKey())
        assertIs<Nip46SignerState.ConnectResult.Connected>(state.connectViaNostrConnect(code.uri))
        return Paired(state, withTimeout(20_000) { login.await() }.signer, coordinate)
    }

    @Test
    fun aNostrConnectAppIsMovedToTheInboxRelaysAndTheAppRelayIsDropped() =
        runBlocking(Dispatchers.Default) {
            val setup = Nip46SignerTestNet(listOf(appRelay, inboxRelay))
            try {
                val paired = pairApp(setup)
                val state = paired.state
                val app = paired.app
                val coordinate = paired.coordinate
                assertEquals(setOf(appRelay, inboxRelay), state.listeningRelays.value, "listening where the app picked")

                assertEquals(setOf(inboxRelay), withTimeout(20_000) { app.switchRelays() })
                // Told to move, not yet seen there: the app's relay stays in case the answer was lost.
                assertEquals(setOf(appRelay.url), setup.clientStore.load(coordinate)?.relays)

                // The app's next request arrives on the inbox relay and is answered: now the app relay
                // is forgotten, without restarting the listener under that request.
                withTimeout(20_000) { app.ping() }
                withTimeout(10_000) {
                    while (setup.clientStore
                            .load(coordinate)
                            ?.relays
                            ?.isNotEmpty() != false
                    ) {
                        delay(50)
                    }
                }
                assertTrue(appRelay in state.listeningRelays.value, "dropped at the next launch, not mid-request")

                // The next launch listens on the inbox relays only.
                val relaunched = setup.signerState(setOf(inboxRelay))
                withTimeout(10_000) { relaunched.listeningRelays.first { it == setOf(inboxRelay) } }

                // Asked again (next launch), it is already home.
                assertNull(withTimeout(20_000) { app.switchRelays() })
                app.closeSubscription()
            } finally {
                setup.close()
            }
        }

    /** The app tries the move on a second connection first, then asks again on the one it works with. */
    @Test
    fun anAppThatChecksTheNewRelaysFirstMovesThisSessionToo() =
        runBlocking(Dispatchers.Default) {
            val setup = Nip46SignerTestNet(listOf(appRelay, inboxRelay))
            try {
                val paired = pairApp(setup)
                assertEquals(SignerRelaysAnswer.Moved(setOf(inboxRelay)), FollowSignerRelaysUseCase.execute(paired.app))
                assertEquals(setOf(inboxRelay), paired.app.relays)
                setup.awaitOwnRelays(paired.coordinate, emptySet())
                paired.app.closeSubscription()
            } finally {
                setup.close()
            }
        }

    @Test
    fun noInboxRelayThatWouldCarryTheSessionMeansStay() =
        runBlocking(Dispatchers.Default) {
            val setup = Nip46SignerTestNet(listOf(appRelay, inboxRelay), acceptsSignerTraffic = false)
            try {
                val paired = pairApp(setup)
                val state = paired.state
                val app = paired.app
                val coordinate = paired.coordinate
                assertNull(withTimeout(20_000) { app.switchRelays() })
                assertEquals(setOf(appRelay), app.relays)
                assertEquals(setOf(appRelay.url), setup.clientStore.load(coordinate)?.relays)
                assertTrue(appRelay in state.listeningRelays.value)
                app.closeSubscription()
            } finally {
                setup.close()
            }
        }

    /** Waits until the store holds [relays] as the app's own. */
    private suspend fun Nip46SignerTestNet.awaitOwnRelays(
        coordinate: String,
        relays: Set<NormalizedRelayUrl>,
    ) = withTimeout(10_000) {
        while (clientStore.load(coordinate)?.relays != relays.mapTo(HashSet()) { it.url }) delay(50)
    }

    /** `amy bunker RELAY` told the app to move to the account's inbox relays, which that run doesn't use. */
    @Test
    fun anAppIsMovedToTheRunsOwnRelaysAndStaysReachableWithoutThem() =
        runBlocking(Dispatchers.Default) {
            val setup = Nip46SignerTestNet(listOf(appRelay, inboxRelay, runRelay))
            try {
                val paired = pairApp(setup) { it.listenOnlyOn(setOf(runRelay)) }
                val app = paired.app
                assertEquals(setOf(appRelay, runRelay), paired.state.listeningRelays.value)

                assertEquals(setOf(runRelay), withTimeout(20_000) { app.switchRelays() })
                withTimeout(20_000) { app.ping() }
                setup.awaitOwnRelays(paired.coordinate, setOf(runRelay))
                paired.state.setEnabled(false)
                withTimeout(10_000) { paired.state.subscribedOn.first { it.isEmpty() } }

                // The next run is back on the inbox relays, and still answers the app where it is.
                val kept = paired.state.settings.nip46TransportKey.value
                val next = setup.signerState(setOf(inboxRelay), AccountSettings(setup.identity.keyPair, nip46TransportKey = MutableStateFlow(kept)))
                next.setEnabled(true)
                withTimeout(10_000) { next.subscribedOn.first { it == setOf(inboxRelay, runRelay) } }
                assertEquals(setOf(inboxRelay), withTimeout(20_000) { app.switchRelays() })
                app.closeSubscription()
            } finally {
                setup.close()
            }
        }

    @Test
    fun anInboxRelayThatIsDownIsNotOffered() =
        runBlocking(Dispatchers.Default) {
            val setup = Nip46SignerTestNet(listOf(appRelay))
            try {
                val paired = pairApp(setup)
                assertNull(withTimeout(20_000) { paired.app.switchRelays() })
                assertEquals(setOf(appRelay), paired.app.relays)
                paired.app.closeSubscription()
            } finally {
                setup.close()
            }
        }

    @Test
    fun theAddressNamesTheRunsRelaysAlone() =
        runBlocking(Dispatchers.Default) {
            val setup = Nip46SignerTestNet(listOf(inboxRelay))
            try {
                val state = setup.signerState(setOf(inboxRelay))

                fun named(address: String) = NostrConnectURI.parseBunker(address)?.relays
                state.listenAlsoOn(setOf(runRelay))
                assertEquals(setOf(inboxRelay, runRelay), named(state.bunkerUri()))
                state.listenOnlyOn(setOf(runRelay))
                assertEquals(setOf(runRelay), named(state.bunkerUri()))
                assertEquals(setOf(runRelay), named(state.rotateAddress()))
            } finally {
                setup.close()
            }
        }
}
