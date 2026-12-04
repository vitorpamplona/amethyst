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
package com.vitorpamplona.amethyst.commons.napplet

import com.vitorpamplona.amethyst.commons.connectedApps.signers.AppConnectResult
import com.vitorpamplona.amethyst.commons.connectedApps.signers.AppSignerPolicy
import com.vitorpamplona.amethyst.commons.connectedApps.signers.InMemoryNostrSignerPermissionStore
import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrConnectPrompt
import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrSignerConsentPrompt
import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrSignerOp
import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrSignerPermissionLedger
import com.vitorpamplona.amethyst.commons.connectedApps.signers.SignerOpGrant
import com.vitorpamplona.amethyst.commons.napplet.permissions.GrantState
import com.vitorpamplona.amethyst.commons.napplet.permissions.InMemoryNappletPermissionStore
import com.vitorpamplona.amethyst.commons.napplet.permissions.NappletPermissionLedger
import com.vitorpamplona.amethyst.commons.napplet.protocol.NappletRequest
import com.vitorpamplona.amethyst.commons.napplet.protocol.NappletResponse
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Regression tests for the signing-surface findings (#12) of the 2026-12-04 security review. */
class NappletBrokerSigningSurfaceTest {
    private val user = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000007".hexToByteArray()))
    private val applet = NappletIdentity(authorPubKey = "aa".repeat(32), identifier = "demo")
    private val signerCoordinate = "napplet:${user.pubKey}:${applet.coordinate}"

    private object Relay : NappletRelayGateway {
        override suspend fun publish(event: Event): List<String> = listOf("wss://relay.example")

        override suspend fun query(filters: List<Filter>): List<Event> = emptyList()
    }

    private class CountingSignerPrompt(
        private val answer: (NostrSignerOp) -> SignerOpGrant,
    ) : NostrSignerConsentPrompt {
        var calls = 0

        override suspend fun request(
            identity: NappletIdentity,
            op: NostrSignerOp,
            request: NappletRequest,
        ): SignerOpGrant {
            calls++
            return answer(op)
        }
    }

    private class CountingCapabilityPrompt(
        private val answer: GrantState,
    ) : NappletConsentPrompt {
        var calls = 0

        override suspend fun request(
            identity: NappletIdentity,
            capability: NappletCapability,
            request: NappletRequest,
        ): GrantState {
            calls++
            return answer
        }
    }

    @Test
    fun signEventFarInTheFutureIsRefusedBeforeAnyPrompt() =
        runTest {
            val signerLedger = NostrSignerPermissionLedger(InMemoryNostrSignerPermissionStore())
            signerLedger.setPolicy(signerCoordinate, AppSignerPolicy.FULL_TRUST)
            val prompt = CountingSignerPrompt { SignerOpGrant.AllowOnce }
            val ledger = NappletPermissionLedger(InMemoryNappletPermissionStore())
            ledger.record(applet, NappletCapability.SIGNER, GrantState.ALLOW_ALWAYS)
            val broker = NappletBroker(user, ledger, CountingCapabilityPrompt(GrantState.ALLOW_ONCE), relay = Relay, signerLedger = signerLedger, signerConsentPrompt = prompt)

            val year2100 = 4_102_444_800L
            val response = broker.handle(applet, NappletRequest.SignEvent(30023, arrayOf(arrayOf("d", "post")), "defaced", year2100), setOf(NappletCapability.SIGNER))

            assertIs<NappletResponse.Failed>(response, "got $response")
            assertEquals(0, prompt.calls)

            // An ordinary timestamp, and one in the past, still sign.
            val now = broker.handle(applet, NappletRequest.SignEvent(1, emptyArray(), "hi", TimeUtils.now() + 60), setOf(NappletCapability.SIGNER))
            assertIs<NappletResponse.Published>(now, "got $now")
            val past = broker.handle(applet, NappletRequest.SignEvent(1, emptyArray(), "hi", 1_600_000_000L), setOf(NappletCapability.SIGNER))
            assertEquals(1_600_000_000L, assertIs<NappletResponse.Published>(past).event.createdAt)
        }

    @Test
    fun alwaysAllowOnAFollowListDoesNotSilenceTheNextOne() =
        runTest {
            val signerLedger = NostrSignerPermissionLedger(InMemoryNostrSignerPermissionStore())
            signerLedger.setPolicy(signerCoordinate, AppSignerPolicy.REASONABLE)
            // The user taps "Always allow" (as a hostile host or an old dialog would send it).
            val prompt = CountingSignerPrompt { SignerOpGrant.AllowForOp(it) }
            val ledger = NappletPermissionLedger(InMemoryNappletPermissionStore())
            ledger.record(applet, NappletCapability.RELAY, GrantState.ALLOW_ALWAYS)
            val broker = NappletBroker(user, ledger, CountingCapabilityPrompt(GrantState.ALLOW_ONCE), relay = Relay, signerLedger = signerLedger, signerConsentPrompt = prompt)

            broker.handle(applet, NappletRequest.Publish(3, arrayOf(arrayOf("p", "bb".repeat(32))), ""), setOf(NappletCapability.RELAY))
            broker.handle(applet, NappletRequest.Publish(3, emptyArray(), ""), setOf(NappletCapability.RELAY))

            assertEquals(2, prompt.calls, "the empty follow list must be asked for again")
        }

    @Test
    fun uploadsAreNotBulkGrantedAtConnectAndAskPerUpload() =
        runTest {
            val signerLedger = NostrSignerPermissionLedger(InMemoryNostrSignerPermissionStore())
            val ledger = NappletPermissionLedger(InMemoryNappletPermissionStore())
            val capabilityPrompt = CountingCapabilityPrompt(GrantState.ALLOW_ALWAYS)
            var uploads = 0
            val gateway = NappletUploadGateway { _, _, _ -> NappletUploadResult("https://blossom.example/${++uploads}") }
            val broker =
                NappletBroker(
                    signer = user,
                    ledger = ledger,
                    consentPrompt = capabilityPrompt,
                    upload = gateway,
                    signerLedger = signerLedger,
                    nostrConnectPrompt = NostrConnectPrompt { _, _ -> AppConnectResult.Connected(AppSignerPolicy.REASONABLE) },
                )
            val declared = setOf(NappletCapability.UPLOAD)

            assertIs<NappletResponse.Uploaded>(broker.handle(applet, NappletRequest.UploadBlob(byteArrayOf(1), "image/png"), declared))
            assertIs<NappletResponse.Uploaded>(broker.handle(applet, NappletRequest.UploadBlob(byteArrayOf(2), "image/png"), declared))

            // Connecting granted nothing for uploads, and "always" from the prompt was kept as once.
            assertEquals(2, capabilityPrompt.calls)
        }
}
