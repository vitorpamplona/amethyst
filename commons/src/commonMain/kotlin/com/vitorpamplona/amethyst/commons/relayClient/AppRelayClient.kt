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
package com.vitorpamplona.amethyst.commons.relayClient

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.CoroutineScope

/**
 * The relay client every front end runs (Android, desktop, iOS and amy): the platform's pool
 * [base], then the active account's NIP-51 kind:10006 blocked relays subtracted from every REQ,
 * COUNT and publish ([BlockedRelayFilteringClient]), then a copy of every publish and every event
 * new to the cache sent to its local relays ([LocalRelayCopyClient], outside the blocked filter so
 * a blocked local relay stays blocked).
 *
 * [activeAccount] is read on every call, so an account switch applies at once; null (logged off)
 * blocks nothing and copies nowhere.
 */
fun buildAppRelayClient(
    base: INostrClient,
    activeAccount: () -> Account?,
    scope: CoroutineScope,
): LocalRelayCopyClient =
    buildAppRelayClient(
        base = base,
        blockedRelays = { activeAccount()?.blockedRelayList?.flow?.value ?: emptySet() },
        localRelays = { activeAccount()?.localRelayList?.flow?.value ?: emptySet() },
        scope = scope,
    )

/** [buildAppRelayClient] over explicit relay sets, for a front end whose lists are not an [Account]'s. */
fun buildAppRelayClient(
    base: INostrClient,
    blockedRelays: () -> Set<NormalizedRelayUrl>,
    localRelays: () -> Set<NormalizedRelayUrl>,
    scope: CoroutineScope,
): LocalRelayCopyClient =
    LocalRelayCopyClient(
        BlockedRelayFilteringClient(base, blockedRelays),
        provider = localRelays,
        scope = scope,
    )
