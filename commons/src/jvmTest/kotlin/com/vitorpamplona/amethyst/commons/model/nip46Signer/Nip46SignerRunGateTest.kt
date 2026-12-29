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
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.Nip46RunGate
import com.vitorpamplona.amethyst.commons.connectedApps.signers.AppSignerPolicy
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip46RemoteSigner.signer.NostrSignerRemote
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A run's gate ([Nip46SignerState.runGate]) and its end, for a client the ledger fully trusts. */
class Nip46SignerRunGateTest {
    private val inboxRelay = NormalizedRelayUrl("wss://inbox.example.com/")

    /** Runs [body] with a signer that is on and an app its ledger has at FULL_TRUST. */
    private fun withTrustedApp(body: suspend (Nip46SignerState, NostrSignerRemote) -> Unit) =
        runBlocking(Dispatchers.Default) {
            val net = Nip46SignerTestNet(listOf(inboxRelay))
            try {
                val key = KeyPair()
                val coordinate = Nip46PermissionAuthorizer.coordinateFor(net.identity.pubKey, key.pubKey.toHexKey())
                net.ledger.updateLastUsed(coordinate)
                net.ledger.setPolicy(coordinate, AppSignerPolicy.FULL_TRUST)
                val state = net.signerState(setOf(inboxRelay))
                state.startForRun()
                withTimeout(10_000) { state.subscribedOn.first { it.isNotEmpty() } }
                val app = NostrSignerRemote.fromBunkerUri(state.bunkerUri(), NostrSignerInternal(key), net.client)
                app.openSubscription()
                body(state, app)
                app.closeSubscription()
            } finally {
                net.close()
            }
        }

    private suspend fun sign(app: NostrSignerRemote) = withTimeout(20_000) { app.sign<Event>(TimeUtils.now(), 1, emptyArray(), "x") }

    @Test
    fun theGateHoldsATrustedApp() =
        withTrustedApp { state, app ->
            assertEquals(1, sign(app).kind)
            state.runGate = Nip46RunGate { _, _ -> false }
            assertFailsWith<SignerExceptions.ManuallyUnauthorizedException> { sign(app) }
        }

    /** The listener outlives the call that stops it: what it still answers in between is a refusal. */
    @Test
    fun aRequestArrivingWhileTheRunEndsIsRefused() =
        withTrustedApp { state, app ->
            state.runGate = Nip46RunGate.DENY_ALL
            assertFailsWith<SignerExceptions.ManuallyUnauthorizedException> { sign(app) }
            state.stopAnswering()
            assertTrue(state.runGate === Nip46RunGate.DENY_ALL, "never back to what the ledger remembers")
            withTimeout(10_000) { state.subscribedOn.first { it.isEmpty() } }
            assertFalse(state.settings.nip46SignerEnabled.value, "a run is never saved as on")
        }

    /** The operator says yes to a prompt left open after the run ended. */
    @Test
    fun aYesGivenAfterTheRunEndedIsRefused() =
        withTrustedApp { state, app ->
            val asked = CompletableDeferred<Unit>()
            val answer = CompletableDeferred<Boolean>()
            state.runGate =
                Nip46RunGate { _, _ ->
                    asked.complete(Unit)
                    answer.await()
                }
            val signed = state.scope.async { runCatching { sign(app) } }
            withTimeout(10_000) { asked.await() }
            state.runGate = Nip46RunGate.DENY_ALL
            answer.complete(true)
            assertTrue(signed.await().exceptionOrNull() is SignerExceptions.ManuallyUnauthorizedException)
        }
}
