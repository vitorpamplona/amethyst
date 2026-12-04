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
package com.vitorpamplona.amethyst.commons.model.nip34Git

import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip34Git.DEFAULT_GRASP_RELAYS
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip34Git.grasp.UserGraspListEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * ngit's default GRASP servers stand in only until the user has a kind 10317. After that the list
 * is the whole answer: a server taken out of it is no longer asked.
 */
class GraspRelayListStateTest {
    private val mine = RelayUrlNormalizer.normalize("wss://grasp.example.com")
    private val second = RelayUrlNormalizer.normalize("wss://second.example.com")

    private fun <T> withState(
        settings: AccountSettings,
        block: suspend (GraspRelayListState, NostrSignerInternal) -> T,
    ): T {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val signer = NostrSignerInternal(settings.keyPair)
            return runBlocking { block(GraspRelayListState(signer, LocalCache, scope, settings), signer) }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun withoutAListTheDefaultsAreAskedAndOnlyAssumed() =
        withState(AccountSettings(KeyPair())) { state, _ ->
            assertEquals(DEFAULT_GRASP_RELAYS, state.flow.value)
            assertEquals(emptySet(), state.flowNoDefaults.value, "the defaults are not the user's own relays")
            assertEquals(DEFAULT_GRASP_RELAYS, state.assumedDefaultsFlow.value)
            assertFalse(state.hasListFlow.value)
        }

    @Test
    fun aSavedListReplacesTheDefaultsInItsOrder() =
        withState(AccountSettings(KeyPair())) { state, _ ->
            val event = state.saveRelayList(listOf(second, mine))
            assertEquals(listOf(second, mine), event.graspsNorm())

            LocalCache.justConsumeMyOwnEvent(event)

            assertEquals(listOf(second, mine), withTimeout(5_000) { state.flow.first { it != DEFAULT_GRASP_RELAYS } }.toList())
            assertEquals(setOf(second, mine), withTimeout(5_000) { state.flowNoDefaults.first { it.isNotEmpty() } })
            assertEquals(emptySet(), withTimeout(5_000) { state.assumedDefaultsFlow.first { it.isEmpty() } })
            assertTrue(withTimeout(5_000) { state.hasListFlow.first { it } })
        }

    @Test
    fun anEmptyListIsHonoredNotReplacedByTheDefaults() =
        withState(AccountSettings(KeyPair())) { state, _ ->
            LocalCache.justConsumeMyOwnEvent(state.saveRelayList(emptyList()))

            assertTrue(withTimeout(5_000) { state.hasListFlow.first { it } })
            assertEquals(emptySet(), withTimeout(5_000) { state.flow.first { it.isEmpty() } }, "an empty list asks no GRASP server")
        }

    @Test
    fun aListThatArrivesIsSavedForTheNextStart() {
        val settings = AccountSettings(KeyPair())
        withState(settings) { state, _ ->
            val event = state.saveRelayList(listOf(mine))
            LocalCache.justConsumeMyOwnEvent(event)
            withTimeout(5_000) {
                while (settings.backupGraspList?.id != event.id) delay(20)
            }
        }
    }

    @Test
    fun theSavedCopyIsAskedFromTheFirstValueBeforeTheRelaysAnswer() {
        val keys = KeyPair()
        // Signed but never seen by the cache: only the copy saved on disk knows it.
        val saved = runBlocking { NostrSignerInternal(keys).sign(UserGraspListEvent.buildNorm(listOf(mine))) }

        withState(AccountSettings(keys, backupGraspList = saved)) { state, _ ->
            assertEquals(setOf(mine), state.flow.value, "no window where ngit's defaults are asked")
            assertEquals(emptySet(), state.assumedDefaultsFlow.value)
            assertTrue(state.hasListFlow.value)
        }
    }

    @Test
    fun anOlderListNeverReplacesTheSavedOne() {
        val settings = AccountSettings(KeyPair())
        withState(settings) { state, signer ->
            val newer = state.saveRelayList(listOf(mine))
            val older = signer.sign(UserGraspListEvent.buildNorm(listOf(second), createdAt = newer.createdAt - 10))

            settings.updateGraspList(newer)
            settings.updateGraspList(older)

            assertEquals(newer.id, settings.backupGraspList?.id)
        }
    }
}
