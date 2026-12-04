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
import com.vitorpamplona.amethyst.commons.connectedApps.signers.AppConnectResult
import com.vitorpamplona.amethyst.commons.connectedApps.signers.AppSignerPolicy
import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrOpDecision
import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrSignerOp
import com.vitorpamplona.amethyst.commons.connectedApps.signers.SignerOpGrant
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequest
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestConnect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/** A `nostrconnect://` link's `perms` never pre-grant the sensitive ops (security review 2026-12-04 #12d). */
class Nip46NostrConnectPermsTest {
    private val appRelay = NormalizedRelayUrl("wss://app-relay.example.com/")

    private object ApproveReasonable : Nip46ConsentPrompter {
        override suspend fun requestConnect(
            coordinate: String,
            clientPubKey: HexKey,
            request: BunkerRequestConnect,
        ) = AppConnectResult.Connected(AppSignerPolicy.REASONABLE)

        override suspend fun requestNostrConnectConsent(
            coordinate: String,
            name: String?,
            url: String?,
            image: String?,
            requestedOps: List<NostrSignerOp>,
        ) = AppConnectResult.Connected(AppSignerPolicy.REASONABLE)

        override suspend fun requestOp(
            coordinate: String,
            clientPubKey: HexKey,
            op: NostrSignerOp,
            request: BunkerRequest,
            signer: NostrSigner,
        ): SignerOpGrant = SignerOpGrant.DenyOnce
    }

    @Test
    fun linkPermsPreGrantOrdinaryOpsButLeaveSensitiveOnesAsking() =
        runBlocking(Dispatchers.Default) {
            val net = Nip46SignerTestNet(listOf(appRelay))
            try {
                val state = net.signerState(emptySet(), consent = ApproveReasonable)
                val app = KeyPair().pubKey.toHexKey()
                val uri = "nostrconnect://$app?relay=${appRelay.url}&secret=s3cret&name=App&perms=sign_event:4,sign_event:3,sign_event:5,sign_event:22242,nip44_decrypt"

                state.connectViaNostrConnect(uri)

                val coordinate = Nip46PermissionAuthorizer.coordinateFor(net.identity.pubKey, app)
                assertEquals(NostrOpDecision.ALLOW, net.ledger.decide(coordinate, NostrSignerOp.SignKind(4)))
                for (op in listOf(NostrSignerOp.SignKind(3), NostrSignerOp.SignKind(5), NostrSignerOp.SignKind(22242), NostrSignerOp.Decrypt)) {
                    assertEquals(null, net.ledger.store.loadOpDecision(coordinate, op), "$op must not be pre-granted")
                    assertEquals(NostrOpDecision.ASK, net.ledger.decide(coordinate, op))
                }
            } finally {
                net.close()
            }
        }
}
