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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.printable
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.Nip46PermissionAuthorizer
import com.vitorpamplona.amethyst.commons.connectedApps.signers.AppConnectResult
import com.vitorpamplona.amethyst.commons.connectedApps.signers.AppSignerPolicy
import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrSignerOp
import com.vitorpamplona.amethyst.commons.connectedApps.signers.SignerOpGrant
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46ConsentPrompter
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequest
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestConnect
import kotlin.concurrent.Volatile

/**
 * The app's NIP-46 consent dialogs, answered by `amy bunker`'s [SignerGate] (`--perms`,
 * `--interactive`, `--trust`): the account's [Nip46SignerState][com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46SignerState]
 * asks here what the app would ask its user. Declines everything while no gate is set, so an
 * account loaded by any other verb never answers a client.
 *
 * A first connect is granted [AppSignerPolicy.FULL_TRUST] by an ungated run (amy's default:
 * approve everything) and [AppSignerPolicy.PARANOID] by a gated one, so every operation of that
 * client comes back to the gate; `--trust` names the level itself. It is kept in the account's
 * Connected Apps ledger, as the app keeps it; each operation the gate answers is allowed or denied
 * once. That record is not what holds a gated run to its gate: a client an earlier open run trusted is
 * held by [Nip46SignerState.runGate][com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46SignerState.runGate].
 */
class SignerGateConsent : Nip46ConsentPrompter {
    @Volatile
    var gate: SignerGate? = null

    private fun policy(gate: SignerGate) = gate.trust ?: if (gate.gated) AppSignerPolicy.PARANOID else AppSignerPolicy.FULL_TRUST

    override suspend fun requestConnect(
        coordinate: String,
        clientPubKey: HexKey,
        request: BunkerRequestConnect,
    ): AppConnectResult {
        val gate = gate ?: return AppConnectResult.Cancelled
        return if (gate.confirm("${BunkerLog.nameOf(clientPubKey, request.clientMetadata?.name)} wants to connect")) AppConnectResult.Connected(policy(gate)) else AppConnectResult.Cancelled
    }

    override suspend fun requestNostrConnectConsent(
        coordinate: String,
        name: String?,
        url: String?,
        image: String?,
        requestedOps: List<NostrSignerOp>,
    ): AppConnectResult {
        val gate = gate ?: return AppConnectResult.Cancelled
        val clientPubKey = Nip46PermissionAuthorizer.clientPubKeyOf(coordinate)
        val who = if (clientPubKey == null) printable(name).ifEmpty { "a client" } else BunkerLog.nameOf(clientPubKey, name)
        if (!gate.confirm("$who wants to connect")) return AppConnectResult.Cancelled
        // The client wrote its own list: a `--trust` run grants none of it beyond the level.
        return AppConnectResult.Connected(policy(gate), grantsRequestedOps = gate.trust == null)
    }

    override suspend fun requestOp(
        coordinate: String,
        clientPubKey: HexKey,
        op: NostrSignerOp,
        request: BunkerRequest,
        signer: NostrSigner,
    ): SignerOpGrant {
        val gate = gate ?: return SignerOpGrant.DenyOnce
        return if (gate.allows("${clientPubKey.take(8)}…", request)) SignerOpGrant.AllowOnce else SignerOpGrant.DenyOnce
    }
}
