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
package com.vitorpamplona.amethyst.commons.domain.nip46

import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.EoseMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip46RemoteSigner.signer.NostrSignerRemote
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Knows when [remote]'s answers can be heard. Kind 24133 is ephemeral: a relay that is still opening
 * the response subscription (one that refuses it until the client signs in, NIP-42, above all) drops
 * a signer's quick answer, and the signer ignores the request when it is sent again. So the first
 * request on a relay waits for the EOSE that says the subscription is open.
 *
 * Create it before [NostrSignerRemote.openSubscription], or it misses that EOSE.
 */
class SignerAnswersWatch(
    private val remote: NostrSignerRemote,
) : AutoCloseable {
    private val listening = MutableStateFlow<Set<NormalizedRelayUrl>>(emptySet())

    private val listener =
        object : RelayConnectionListener {
            override suspend fun onIncomingMessage(
                relay: IRelayClient,
                msgStr: String,
                msg: Message,
            ) {
                if (msg is EoseMessage && msg.subId == remote.subscription.subId) listening.update { it + relay.url }
            }

            override fun onDisconnected(relay: IRelayClient) = listening.update { it - relay.url }
        }

    init {
        remote.client.addConnectionListener(listener)
    }

    /**
     * Waits until every relay of [remote] that is connected delivers answers, for at most
     * [timeoutMs]: a relay may never send an EOSE, and is then asked anyway.
     */
    suspend fun await(timeoutMs: Long = TIMEOUT_MS) {
        withTimeoutOrNull(timeoutMs) {
            combine(listening, remote.client.connectedRelaysFlow()) { open, connected ->
                val up = remote.relays.filter { it in connected }
                up.isNotEmpty() && open.containsAll(up)
            }.first { it }
        }
    }

    override fun close() = remote.client.removeConnectionListener(listener)

    companion object {
        const val TIMEOUT_MS = 3_000L
    }
}
