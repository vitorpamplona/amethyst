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
package com.vitorpamplona.amethyst.commons.relayClient.dvms

import androidx.compose.runtime.Stable
import com.vitorpamplona.amethyst.commons.model.IAccount
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.relayClient.AccountScopedQuery
import com.vitorpamplona.amethyst.commons.relayClient.composeSubscriptionManagers.ComposeSubscriptionManager
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.PerUniqueIdEoseManager
import com.vitorpamplona.amethyst.commons.relays.SincePerRelayMap
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

/**
 * One DVM screen waiting for the reply to its [request], which was sent to [sentTo]. A refresh is a
 * new request and so a new state.
 */
@Stable
class DvmReplyQueryState(
    val request: Note,
    val dvmPubKey: HexKey,
    val sentTo: Set<NormalizedRelayUrl>,
    override val account: IAccount,
) : AccountScopedQuery

/** The DVM content-discovery screen's reply subscription: see [filterDvmReplies]. */
@Stable
class DvmReplyFilterAssembler(
    client: INostrClient,
) : ComposeSubscriptionManager<DvmReplyQueryState>() {
    val group = listOf(DvmReplySubAssembler(client, ::allKeys))

    override fun invalidateKeys() = invalidateFilters()

    override fun invalidateFilters() = group.forEach { it.invalidateFilters() }

    override fun destroy() = group.forEach { it.destroy() }
}

/** One REQ per request id; it reads no `since`, so it names no cursor holder. */
class DvmReplySubAssembler(
    client: INostrClient,
    allKeys: () -> Set<DvmReplyQueryState>,
) : PerUniqueIdEoseManager<DvmReplyQueryState, HexKey>(client, allKeys) {
    override fun updateFilter(
        key: DvmReplyQueryState,
        since: SincePerRelayMap?,
    ): List<RelayBasedFilter> = filterDvmReplies(key.request, key.dvmPubKey, key.sentTo, since)

    override fun id(key: DvmReplyQueryState) = key.request.idHex
}
