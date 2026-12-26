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
package com.vitorpamplona.amethyst.commons.relayClient.reqCommand.account.nip59GiftWraps

import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.chats.ChatFeedType
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetScreenHarness
import com.vitorpamplona.amethyst.commons.muteSets.awaitValue
import com.vitorpamplona.amethyst.commons.muteSets.testAccount
import com.vitorpamplona.amethyst.commons.relayClient.reqCommand.account.AccountQueryState
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.EphemeralGiftWrapEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

/**
 * The gift wraps and the ephemeral ones go out as two REQs. relay.nostr.com asks for the login the gift
 * wraps need only when a REQ asks for nothing else; asked for both, it answered an empty EOSE and the
 * inbox stayed empty after a cold start.
 */
class GiftWrapSubscriptionsTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val keyPair = KeyPair()
    private val client = MuteSetScreenHarness.RecordingClient(scope = scope)
    private val account = testAccount(AccountSettings(keyPair), NostrSignerInternal(keyPair), client, scope)
    private val keys = setOf(AccountQueryState(account, emptySet()))
    private val wraps = AccountGiftWrapsEoseManager(client) { keys }
    private val ephemeral = AccountEphemeralWrapsEoseManager(client) { keys }

    @AfterTest
    fun tearDown() {
        wraps.destroy()
        ephemeral.destroy()
        scope.cancel()
    }

    /** Asks both managers as the app does: through their bundler, which never runs two updates at once. */
    private fun refresh() {
        wraps.invalidateFilters()
        ephemeral.invalidateFilters()
    }

    /** The kinds of every open REQ, one entry per subscription and relay. */
    private fun openReqs(): List<Pair<NormalizedRelayUrl, Set<Int>>> =
        client.reqs.values.flatMap { req ->
            req.map { (relay, filters) -> relay to filters.flatMap { it.kinds.orEmpty() }.toSet() }
        }

    private fun relaysAskedFor(kind: Int) = openReqs().filter { kind in it.second }.map { it.first }.toSet()

    /** The account's relays and the managers' updates arrive from other threads. */
    private suspend fun awaitThat(
        what: String,
        condition: () -> Boolean,
    ) {
        withTimeoutOrNull(30_000) { while (!condition()) delay(10) } ?: fail("never happened: $what. Open: ${openReqs()}")
    }

    @Test
    fun everyDmRelayGetsBothKindsInSeparateReqs() =
        runBlocking {
            val dmRelays = account.dmRelays.flow.awaitValue { it.isNotEmpty() }
            refresh()

            awaitThat("both kinds asked for on every DM relay") {
                relaysAskedFor(GiftWrapEvent.KIND) == dmRelays && relaysAskedFor(EphemeralGiftWrapEvent.KIND) == dmRelays
            }
            assertEquals(emptyList(), openReqs().filter { it.second.size > 1 }, "no REQ mixes the two")
        }

    @Test
    fun turningNip17OffStopsAskingForEphemeralWraps() =
        runBlocking {
            refresh()
            awaitThat("ephemeral wraps asked for while NIP-17 is on") { relaysAskedFor(EphemeralGiftWrapEvent.KIND).isNotEmpty() }

            // No refresh here: the manager watches the toggle itself.
            account.settings.setChatFeedEnabled(ChatFeedType.NIP17, false)

            awaitThat("ephemeral wraps no longer asked for") { relaysAskedFor(EphemeralGiftWrapEvent.KIND).isEmpty() }
        }
}
