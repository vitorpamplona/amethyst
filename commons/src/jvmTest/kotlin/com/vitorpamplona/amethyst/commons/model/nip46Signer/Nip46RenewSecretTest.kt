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

import com.vitorpamplona.amethyst.commons.connectedApps.signers.AppConnectResult
import com.vitorpamplona.amethyst.commons.connectedApps.signers.AppSignerPolicy
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestConnect
import com.vitorpamplona.quartz.nip46RemoteSigner.signer.NostrSignerRemote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNotEquals

/**
 * "Forget" and "New pairing secret" are two actions: one secret may have been given to many apps, so
 * forgetting one leaves it, and renewing it leaves the paired ones. Nobody is asked here, as in an
 * ungated `amy bunker`, so the secret is all that keeps a client out.
 */
class Nip46RenewSecretTest {
    private val inbox = NormalizedRelayUrl("wss://inbox.example.com/")

    private object LetsAnyoneIn : Nip46ConsentPrompter by Nip46ConsentPrompter.Unanswered {
        override suspend fun requestConnect(
            coordinate: String,
            clientPubKey: HexKey,
            request: BunkerRequestConnect,
        ): AppConnectResult = AppConnectResult.Connected(AppSignerPolicy.FULL_TRUST)
    }

    private fun withSigner(block: suspend (Nip46SignerState, (String, KeyPair) -> NostrSignerRemote) -> Unit) =
        runBlocking(Dispatchers.Default) {
            val net = Nip46SignerTestNet(listOf(inbox))
            val opened = mutableListOf<NostrSignerRemote>()
            try {
                val state = net.signerState(setOf(inbox), consent = LetsAnyoneIn)
                state.setEnabled(true)
                withTimeout(10_000) { state.subscribedOn.first { inbox in it } }
                block(state) { uri, key ->
                    NostrSignerRemote.fromBunkerUri(uri, NostrSignerInternal(key), net.client).also {
                        it.openSubscription()
                        opened += it
                    }
                }
            } finally {
                opened.forEach { it.closeSubscription() }
                net.close()
            }
        }

    private suspend fun NostrSignerRemote.signsANote() = assertEquals("hi", sign<TextNoteEvent>(1L, TextNoteEvent.KIND, emptyArray(), "hi").content)

    @Test
    fun forgetLeavesTheSecretForTheOtherApps() =
        withSigner { state, app ->
            val link = state.bunkerUri()
            val key = KeyPair()
            val client = app(link, key)
            client.connect()
            client.signsANote()

            state.forgetClient(client.signer.pubKey)
            assertEquals(link, state.bunkerUri())
            assertFails { client.signsANote() }

            // Another app was given the same link and hasn't used it yet.
            app(link, KeyPair()).run {
                connect()
                signsANote()
            }
            // So the forgotten one can use it again too: only a new secret keeps it out.
            client.connect()
        }

    @Test
    fun aNewSecretKeepsThePairedAppsAndVoidsTheOldLink() =
        withSigner { state, app ->
            val old = state.bunkerUri()
            val pairedKey = KeyPair()
            val paired = app(old, pairedKey)
            paired.connect()
            val forgotten = app(old, KeyPair())
            forgotten.connect()
            state.forgetClient(forgotten.signer.pubKey)

            state.regenerateSecret()
            val new = state.bunkerUri()
            assertNotEquals(old, new)
            assertEquals(old.substringBefore("?"), new.substringBefore("?"), "the address key stays")

            paired.signsANote()
            // A restarted app sends connect again, with the secret it saved.
            app(old, pairedKey).run {
                connect()
                signsANote()
            }

            assertFails("the forgotten app's saved secret") { forgotten.connect() }
            assertFails { forgotten.signsANote() }
            assertFails("the old link, unused") { app(old, KeyPair()).connect() }
            app(new, KeyPair()).run {
                connect()
                signsANote()
            }
        }
}
