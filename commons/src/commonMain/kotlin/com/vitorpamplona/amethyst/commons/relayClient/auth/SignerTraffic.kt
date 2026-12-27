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
package com.vitorpamplona.amethyst.commons.relayClient.auth

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.RelayAuthenticator
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip42RelayAuth.RelayAuthEvent
import com.vitorpamplona.quartz.nip46RemoteSigner.NostrConnectEvent

/**
 * Signs in (NIP-42) to a remote signer's relays with the key this device has towards that signer, for
 * a login that has no account yet. The account's key can't do it: it is behind those very relays. The
 * key used names nobody; the relay already sees it on every NIP-46 message.
 */
fun interface ClientKeyAuth {
    /**
     * Answers the challenges of [relays], read as each arrives, with [clientKey] until the result is
     * closed. Open it before the [NostrSignerRemote][com.vitorpamplona.quartz.nip46RemoteSigner.signer.NostrSignerRemote]
     * is built: that already dials them, and a challenge nobody heard is not sent again.
     */
    fun open(
        relays: () -> Set<NormalizedRelayUrl>,
        clientKey: NostrSignerInternal,
    ): AutoCloseable

    companion object {
        /**
         * For a [client] nobody else answers challenges on. It hears a challenge only as it arrives, so
         * on a shared client, whose relays may have sent theirs long ago, use [AuthCoordinator].
         */
        fun on(client: INostrClient) =
            ClientKeyAuth { relays, clientKey ->
                val authenticator =
                    RelayAuthenticator(client) { relay, template, _ ->
                        if (relay in relays()) listOf(clientKey.sign<RelayAuthEvent>(template)) else emptyList()
                    }
                AutoCloseable { authenticator.destroy() }
            }
    }
}

/**
 * Whether there is nothing but NIP-46 messages between this client and a relay: [filters] read there,
 * [pending] going there. True for a relay dialed before its first request, too: its challenge comes first.
 */
internal fun isOnlySignerTraffic(
    filters: Map<String, List<Filter>>,
    pending: List<Event>,
): Boolean =
    pending.all { it.kind == NostrConnectEvent.KIND } &&
        filters.values.all { perSub -> perSub.all { it.kinds == ONLY_NIP46 } }

private val ONLY_NIP46 = listOf(NostrConnectEvent.KIND)

/** [template] signed with [key], one of this device's own towards a signer or an app. */
internal suspend fun signInWith(
    key: NostrSignerInternal,
    template: EventTemplate<RelayAuthEvent>,
): RelayAuthEvent = key.sign(template)
