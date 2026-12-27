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
package com.vitorpamplona.amethyst.commons.ui.note.creators.userSuggestions

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip05DnsIdentifiers.INip05Client
import com.vitorpamplona.quartz.nip05DnsIdentifiers.KeyInfoSet
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Id
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05KeyInfo
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class UserSuggestionStateNamecoinTest {
    @Test
    fun initiallyDisabledBitNeverCallsTheBackend() =
        runTest {
            val enabled = MutableStateFlow(false)
            val nip05 = DeferredNip05Client()
            val state = suggestionState(nip05, enabled)
            val emissions = collectResolutions(state)

            state.processCurrentWord("alice.bit")
            settlePicker()
            state.processCurrentWord("m@alice.bit")
            settlePicker()

            assertTrue(nip05.calls.isEmpty())
            assertTrue(emissions.isNotEmpty())
            assertTrue(emissions.all { it == null })
        }

    @Test
    fun disableDropsSuspendedBitSuccessAndReenableResolvesTheSameQuery() =
        runTest {
            val enabled = MutableStateFlow(true)
            val nip05 = DeferredNip05Client()
            val suspended = CompletableDeferred<Nip05KeyInfo?>()
            nip05.handler = { withContext(NonCancellable) { suspended.await() } }
            val state = suggestionState(nip05, enabled)
            val emissions = collectResolutions(state)

            state.processCurrentWord("alice.bit")
            settlePicker()
            assertEquals(listOf(Nip05Id("_", "alice.bit")), nip05.calls)

            enabled.value = false
            settlePicker()
            suspended.complete(Nip05KeyInfo(PUBKEY, emptyList()))
            settlePicker()

            assertTrue(emissions.none { it?.pubkeyHex == PUBKEY })
            assertNull(emissions.last())

            nip05.handler = { Nip05KeyInfo(PUBKEY, emptyList()) }
            enabled.value = true
            settlePicker()

            assertEquals(listOf(Nip05Id("_", "alice.bit"), Nip05Id("_", "alice.bit")), nip05.calls)
            assertEquals(PUBKEY, emissions.last()?.pubkeyHex)

            enabled.value = false
            settlePicker()

            assertNull(emissions.last())
            assertEquals(2, nip05.calls.size)
        }

    @Test
    fun ordinaryNip05KeepsResolvingAcrossNamecoinToggles() =
        runTest {
            val enabled = MutableStateFlow(false)
            val nip05 = DeferredNip05Client()
            nip05.handler = { Nip05KeyInfo(PUBKEY, emptyList()) }
            val state = suggestionState(nip05, enabled)
            val emissions = collectResolutions(state)

            state.processCurrentWord("alice@example.com")
            settlePicker()
            assertEquals(PUBKEY, emissions.last()?.pubkeyHex)

            enabled.value = true
            settlePicker()
            assertEquals(PUBKEY, emissions.last()?.pubkeyHex)

            enabled.value = false
            settlePicker()
            assertEquals(PUBKEY, emissions.last()?.pubkeyHex)
            assertEquals(1, nip05.calls.size)
            assertTrue(nip05.calls.all { it == Nip05Id("alice", "example.com") })
        }

    private fun TestScope.suggestionState(
        nip05: DeferredNip05Client,
        enabled: Flow<Boolean>,
    ): UserSuggestionState {
        val account = mockk<Account>(relaxed = true)
        every { account.cache } returns LocalCache
        every { account.searchRelayList.flow } returns MutableStateFlow(emptySet())
        every { account.indexerRelayList.flow } returns MutableStateFlow(emptySet())
        every { account.followPlusAllMineWithSearch.flow } returns MutableStateFlow(emptySet())
        return UserSuggestionState(
            account = account,
            nip05Client = nip05,
            namecoinEnabled = enabled,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )
    }

    private fun TestScope.collectResolutions(state: UserSuggestionState): MutableList<User?> {
        val emissions = mutableListOf<User?>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            state.nip05ResolutionFlow.collect { emissions += it }
        }
        return emissions
    }

    private fun TestScope.settlePicker() {
        advanceTimeBy(1_000)
        runCurrent()
    }

    private class DeferredNip05Client : INip05Client {
        val calls = mutableListOf<Nip05Id>()
        var handler: suspend (Nip05Id) -> Nip05KeyInfo? = { null }

        override suspend fun get(nip05: Nip05Id): Nip05KeyInfo? {
            calls += nip05
            return handler(nip05)
        }

        override suspend fun verify(
            nip05: Nip05Id,
            hexKey: HexKey,
        ): Boolean = get(nip05)?.pubkey == hexKey

        override suspend fun load(nip05: Nip05Id): KeyInfoSet? = null

        override suspend fun list(domain: String): KeyInfoSet = KeyInfoSet(emptyMap(), emptyMap())
    }

    private companion object {
        const val PUBKEY = "deadbeefdeadbeefdeadbeefdeadbeefdeadbeefdeadbeefdeadbeefdeadbeef"
    }
}
