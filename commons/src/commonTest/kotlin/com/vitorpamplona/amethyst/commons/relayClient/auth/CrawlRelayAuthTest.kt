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

import com.vitorpamplona.amethyst.commons.relayauth.RelayAuthDecision
import com.vitorpamplona.amethyst.commons.relayauth.RelayAuthPolicy
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A crawl (Event Sync, Cashu discovery) dials every relay the cache ever heard of, most of them
 * named by other people. It authenticates as the account only where the account's own policy
 * (the relay-auth ledger) would without asking, and never prompts.
 */
class CrawlRelayAuthTest {
    private val mine = NormalizedRelayUrl("wss://mine.example.com/")
    private val stranger = NormalizedRelayUrl("wss://stranger.example.com/")
    private val approved = NormalizedRelayUrl("wss://approved.example.com/")

    private fun ledger(
        policy: RelayAuthPolicy,
        store: InMemoryRelayAuthPermissionStore = InMemoryRelayAuthPermissionStore(),
    ) = RelayAuthPermissionLedger(
        store = store,
        globalPolicy = { policy },
        sessionGrants = RelayAuthSessionGrants(),
        isInMyRelayList = { it == mine.url },
    )

    @Test
    fun underDecidePerRelayAStrangersRelayIsNotAuthenticatedAndNothingAsks() =
        runTest {
            assertFalse(crawlMayAuthenticate(ledger(RelayAuthPolicy.CUSTOM), stranger, setOf(mine)))
        }

    @Test
    fun theUsersOwnRelayIsAuthenticated() =
        runTest {
            assertTrue(crawlMayAuthenticate(ledger(RelayAuthPolicy.CUSTOM), mine, setOf(mine)))
            assertTrue(crawlMayAuthenticate(ledger(RelayAuthPolicy.ALWAYS), mine, setOf(mine)))
        }

    @Test
    fun neverMeansNever() =
        runTest {
            assertFalse(crawlMayAuthenticate(ledger(RelayAuthPolicy.NEVER), mine, setOf(mine)))
        }

    @Test
    fun aRelayTheUserApprovedIsAuthenticatedAndOneTheyBlockedIsNot() =
        runTest {
            val store = InMemoryRelayAuthPermissionStore()
            store.storeDecision(approved.url, RelayAuthDecision.ALLOW)
            store.storeDecision(mine.url, RelayAuthDecision.DENY)
            assertTrue(crawlMayAuthenticate(ledger(RelayAuthPolicy.CUSTOM, store), approved, setOf(mine)))
            assertFalse(crawlMayAuthenticate(ledger(RelayAuthPolicy.ALWAYS, store), mine, setOf(mine)))
        }
}
