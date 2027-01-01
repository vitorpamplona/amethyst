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
package com.vitorpamplona.amethyst.commons.relayClient.search

import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.cache.ICacheProvider
import com.vitorpamplona.amethyst.commons.relayClient.event.loaders.filterMissingAddressables
import com.vitorpamplona.amethyst.commons.relayClient.event.loaders.potentialRelaysToFindAddress
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip34Git.state.GitRepositoryStateEvent
import com.vitorpamplona.quartz.utils.mapOfSet

/**
 * Where to look for a searched [address]: where it may be found, and [default] as well. Its hints
 * and its author's outbox go stale, and somebody who pasted a link has nothing else on the screen.
 * A repository stays where its own relays are: a private one must not be named elsewhere.
 */
private fun relaysToSearch(
    cache: ICacheProvider,
    note: AddressableNote,
    default: Set<NormalizedRelayUrl>,
): Set<NormalizedRelayUrl> {
    val likely = potentialRelaysToFindAddress(cache, note)
    val isRepository = note.address.kind == GitRepositoryEvent.KIND || note.address.kind == GitRepositoryStateEvent.KIND
    return if (isRepository) likely.ifEmpty { default } else likely + default
}

fun filterByAddress(
    cache: ICacheProvider,
    address: NAddress,
    default: Set<NormalizedRelayUrl>,
): List<RelayBasedFilter> {
    val note = cache.getOrCreateAddressableNote(address.address())

    val list =
        mapOfSet {
            if (note.event == null) {
                relaysToSearch(cache, note, default).forEach { relayUrl ->
                    add(relayUrl, note.address)
                }
            }
        }

    return filterMissingAddressables(list)
}
