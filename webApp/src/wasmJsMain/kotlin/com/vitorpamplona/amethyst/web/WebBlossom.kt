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
package com.vitorpamplona.amethyst.web

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.relayClient.event.EventFinderQueryState
import com.vitorpamplona.amethyst.commons.relayClient.user.UserFinderQueryState
import com.vitorpamplona.amethyst.commons.service.upload.blossom.bud10.BlossomUriResolver
import com.vitorpamplona.amethyst.commons.service.upload.blossom.bud10.ktorBlobHead
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nipB7Blossom.BlossomServersEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart

/**
 * BUD-10 on the web: finds a server that holds the blob of a `blossom:` URI from the URI's hints and
 * the author's and the user's Blossom server lists, as the desktop does. A server that doesn't let
 * pages read it is only the last resort, and is marked so.
 */
fun webBlossomResolver(modules: WebAppModules): BlossomUriResolver =
    BlossomUriResolver(
        loggedInUsers = { listOfNotNull(modules.sessionManager.loggedInAccount()?.pubKey) },
        blossomServers = { addresses ->
            modules.sessionManager
                .loggedInAccount()
                ?.let { account -> addresses.map { modules.blossomServersAt(it, account) } }
                .orEmpty()
        },
        scope = modules.applicationIOScope,
        head = ktorBlobHead(modules.roleBasedHttpClientBuilder),
    )

/** The server list at [address], kept loaded from relays while the flow is collected. */
private fun WebAppModules.blossomServersAt(
    address: Address,
    account: Account,
): Flow<BlossomServersEvent> {
    val note = LocalCache.getOrCreateAddressableNote(address)

    val userSub = UserFinderQueryState(note.author ?: LocalCache.getOrCreateUser(address.pubKeyHex), account)
    val noteSub = EventFinderQueryState(note, account)

    return note
        .flow()
        .metadata.stateFlow
        .onStart {
            graph.sources.userFinder.subscribe(userSub)
            graph.sources.eventFinder.subscribe(noteSub)
        }.onCompletion {
            graph.sources.eventFinder.unsubscribe(noteSub)
            graph.sources.userFinder.unsubscribe(userSub)
        }.mapNotNull { it.note.event as? BlossomServersEvent }
}
