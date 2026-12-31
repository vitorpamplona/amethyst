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
package com.vitorpamplona.amethyst.commons.relays

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.relayClient.BlockedRelayFilteringClient
import com.vitorpamplona.amethyst.commons.relayClient.connectionlimit.relaysAtOnce
import com.vitorpamplona.amethyst.commons.relayClient.diagnostics.kiteDiagnosticParser
import com.vitorpamplona.amethyst.commons.relayClient.diagnostics.relayFrameDecoder
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModelHost
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.RelayAuthenticator
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.MessageDecoder
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob

/**
 * What a crawl on [account]'s behalf needs: which relays to visit, and throwaway clients to visit them
 * with. Runs on [scope], which is a view model's, or the account's own for what outlives the screens.
 */
class AccountCrawler(
    private val account: Account,
    private val host: AccountViewModelHost,
    private val scope: CoroutineScope,
) {
    /**
     * Every known relay worth crawling for a full-history sweep (Relay Sync, Cashu wallet
     * discovery): relays that have connected at least once or were never tried, ordered
     * busiest-first so the most fruitful are queried first.
     */
    fun relays(): List<NormalizedRelayUrl> {
        val stats = host.relayStats.snapshot()

        val relays =
            account.cache.relayHints.relayDB
                .keys()
                .filter { url -> stats[url]?.hasNeverConnected != true }

        val sortMap = relays.associateWith { stats[it]?.receivedBytes }

        return relays.sortedByDescending { sortMap[it] }
    }

    /**
     * A fresh, relay-authenticated [INostrClient] whose received events do NOT
     * land in the production [com.vitorpamplona.amethyst.commons.model.cache.LocalCache] — for
     * crawls (Cashu wallet discovery, the Checkup). The caller must `close()` it.
     */
    fun crawlClient(): INostrClient = authenticated(relayFrameDecoder())

    /** How many relays a crawl may ask at once, of the [most] it would: fewer where the browser limits the connections. */
    fun relaysAtOnce(most: Int): Int = host.connectionLimit.value.relaysAtOnce(most)

    /**
     * [crawlClient] for copying whole histories (Relay Sync, Relay Move): without the
     * duplicate-frame cache, which holds the last 8 to 16 thousand events whole. The follow lists
     * that tag a popular account run to hundreds of KB each, enough to run a phone out of memory.
     */
    fun copyClient(): INostrClient = authenticated(kiteDiagnosticParser())

    /**
     * Like [crawlClient] but never answers a relay's AUTH: the Relay Checkup's privacy probes
     * read through it to see what a stranger would get. The caller must `close()` it.
     */
    fun anonymousClient(): INostrClient = client(relayFrameDecoder(), clientScope())

    // Its own supervisor, so child failures are independent.
    private fun clientScope() = CoroutineScope(scope.coroutineContext + SupervisorJob())

    // Wrapped so crawls never contact this account's NIP-51 kind:10006 blocked relays either.
    private fun client(
        decoder: MessageDecoder,
        clientScope: CoroutineScope,
    ): INostrClient =
        BlockedRelayFilteringClient(
            NostrClient(host.websocketBuilder, clientScope, decoder),
            blockedRelays = { account.blockedRelayList.flow.value },
        )

    private fun authenticated(decoder: MessageDecoder): INostrClient {
        val clientScope = clientScope()
        val client = client(decoder, clientScope)
        // Registers itself with the client.
        RelayAuthenticator(
            client,
            clientScope,
            signWithAllLoggedInUsers = { _, authTemplate, _ ->
                if (account.signer.isWriteable()) {
                    try {
                        listOf(account.signer.sign(authTemplate))
                    } catch (e: Exception) {
                        Log.e("AuthCoordinator", "Failed trying to authenticate a writeable account", e)
                        emptyList()
                    }
                } else {
                    emptyList()
                }
            },
        )
        return client
    }
}
