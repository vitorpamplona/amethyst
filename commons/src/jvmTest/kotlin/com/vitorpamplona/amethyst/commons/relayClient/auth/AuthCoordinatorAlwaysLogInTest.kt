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

import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.muteSets.testAccount
import com.vitorpamplona.amethyst.commons.relayauth.RelayAuthPolicy
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip42RelayAuth.RelayAuthEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** What "Log in to all relays" leaves behind on the account the relay asked about. */
class AuthCoordinatorAlwaysLogInTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val relay = NormalizedRelayUrl("wss://asks.example/")

    @AfterTest
    fun tearDown() = scope.cancel()

    /** Reading the account's inbox: a login the user is asked about, and not one granted by itself. */
    private class ReadingInbox(
        val me: HexKey,
        inner: INostrClient = EmptyNostrClient(),
    ) : INostrClient by inner {
        override fun activeRequests(url: NormalizedRelayUrl) = mapOf("a" to listOf(Filter(tags = mapOf("p" to listOf(me)))))
    }

    /** Answers the prompt after [meanwhile]; how many logins were signed, and the policy left. */
    private fun answerAfter(meanwhile: (AuthCoordinator, ScreenAuthAccount) -> Unit): Pair<Int, RelayAuthPolicy> =
        runBlocking {
            val keys = KeyPair()
            val client = ReadingInbox(keys.pubKey.toHexKey())
            val settings = AccountSettings(keys, defaultRelayAuthPolicy = MutableStateFlow(RelayAuthPolicy.CUSTOM))
            val screen = ScreenAuthAccount(testAccount(settings, NostrSignerInternal(keys), client, scope))
            val coordinator = AuthCoordinator(client, scope, RelayAuthPromptBus(timeoutMs = 5_000))
            coordinator.subscribe(screen)

            val round = async(Dispatchers.IO) { coordinator.receiver.signWithAllLoggedInUsers(relay, RelayAuthEvent.build(relay, "c"), true) }
            val prompt = withTimeout(10_000) { coordinator.promptBus.prompts.first() }
            meanwhile(coordinator, screen)
            prompt.markShown()
            prompt.respond(UserAuthChoice.ALWAYS_ALLOW_EVERYWHERE)

            withTimeout(20_000) { round.await() }.size to settings.defaultRelayAuthPolicy.value
        }

    @Test
    fun theAnswerLogsInAndSticks() = assertEquals(1 to RelayAuthPolicy.ALWAYS, answerAfter { _, _ -> })

    /** A notification's window closes, or the user switches accounts, with the prompt still up. */
    @Test
    fun itSticksOnAnAccountNoLongerWatched() =
        assertEquals(
            1 to RelayAuthPolicy.ALWAYS,
            answerAfter { coordinator, screen -> coordinator.unsubscribe(screen) },
        )

    /** Its prompt was queued, then it chose never, then another prompt was answered for all accounts. */
    @Test
    fun anAccountThatChoseNeverMeanwhileKeepsIt() =
        assertEquals(
            0 to RelayAuthPolicy.NEVER,
            answerAfter { _, screen -> screen.account.changeDefaultRelayAuthPolicy(RelayAuthPolicy.NEVER) },
        )
}
