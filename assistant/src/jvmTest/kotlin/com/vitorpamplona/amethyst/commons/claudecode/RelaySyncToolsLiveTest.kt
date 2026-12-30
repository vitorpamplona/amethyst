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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventSync
import com.vitorpamplona.amethyst.commons.relays.eventsync.SyncDates
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The Relay Sync tools on real view models, as a phone has them: the screen's, and the one Android's
 * system assistant drives. The relays here take the connection and never answer.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RelaySyncToolsLiveTest {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val mine = "ws://192.0.2.10:7001/"
    private val source = NormalizedRelayUrl("ws://192.0.2.11:7002/")
    private val keyPair = KeyPair()
    private val account = testAccount(NostrSignerInternal(keyPair), EmptyNostrClient(), scope, setOf(mine))
    private val keptAlive = CopyOnWriteArrayList<EventSync>()

    private val host = TestHost(scope, keptAlive)

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() {
        scope.cancel()
        Dispatchers.resetMain()
    }

    private fun viewModel(account: Account = this.account) = testViewModel(account, scope, host)

    private suspend fun AccountToolServer.ask(
        tool: String,
        arguments: String = "{}",
    ) = call(tool, Json.parseToJsonElement(arguments).jsonObject)

    @Test
    fun theAssistantStartsStopsAndResumesTheSyncTheScreenShows() =
        runBlocking<Unit> {
            LocalCache.relayHints.relayDB.put(source, source)
            val screen = viewModel()
            val gemini = viewModel()
            assertSame(screen.eventSync, gemini.eventSync)
            val tools = AccountToolServer(gemini)

            assertTrue("none is waiting" in tools.ask("relay_sync_status").text)
            assertTrue("no unfinished" in tools.ask("resume_relay_sync").text)
            assertTrue("No relay sync is running" in tools.ask("stop_relay_sync").text)

            val started = tools.ask("start_relay_sync", """{"since":"2026-01-01","until":"2026-01-31"}""")
            assertTrue("from 2026-01-01 to 2026-01-31" in started.text, started.text)
            val running = assertIs<EventSync.SyncState.Running>(withTimeout(5_000) { screen.eventSync.syncState.first { it is EventSync.SyncState.Running } })
            assertEquals(31L * 86_400 - 1, assertNotNull(running.untilFilter) - assertNotNull(running.sinceFilter), "the last day is part of it")
            assertEquals(SyncDates.ALL_TIME, screen.eventSync.dates.value, "the screen keeps its own choice")
            withTimeout(5_000) { while (keptAlive.isEmpty()) delay(10) }
            assertSame(screen.eventSync, keptAlive.single())
            assertTrue("already running" in tools.ask("start_relay_sync").text)

            assertTrue("sync stopped" in tools.ask("stop_relay_sync").text)
            assertIs<EventSync.SyncState.Done>(screen.eventSync.syncState.value, "over by the time it answers")
            val status = tools.ask("relay_sync_status").text
            assertTrue("resume_relay_sync goes on from where it left off (from 2026-01-01 to 2026-01-31)" in status, status)

            assertTrue("resumed" in tools.ask("resume_relay_sync").text)
            withTimeout(5_000) { screen.eventSync.syncState.first { it is EventSync.SyncState.Running } }
            val _ = tools.ask("stop_relay_sync")

            // A new one takes the place of the unfinished one, and says so before and after.
            assertTrue(phrase(CardKey.SYNC_REPLACES) in assertNotNull(tools.card("start_relay_sync", Json.parseToJsonElement("{}").jsonObject)).lines)
            val again = tools.ask("start_relay_sync").text
            assertTrue("takes the place of the unfinished sync" in again, again)
            val _ = tools.ask("stop_relay_sync")
        }

    @Test
    fun datesThatMakeNoSenseStartNothing() =
        runBlocking<Unit> {
            val viewModel = viewModel()
            val tools = AccountToolServer(viewModel)
            listOf(
                """{"last_days":0}""",
                """{"since":"last week"}""",
                """{"since":"2026-02-01","until":"2026-01-01"}""",
                """{"last_days":3,"all_time":true}""",
                """{"last_days":"thirty"}""",
                """{"since":1767225600}""",
                """{"until":"1960-01-01"}""",
            ).forEach {
                val result = tools.ask("start_relay_sync", it)
                assertTrue(result.isError, "$it: ${result.text}")
            }
            delay(100)
            assertIs<EventSync.SyncState.Idle>(viewModel.eventSync.syncState.value)
        }

    @Test
    fun theCardNamesTheDates() {
        val viewModel = viewModel()
        val tools = AccountToolServer(viewModel)

        fun card(arguments: String) = assertNotNull(tools.card("start_relay_sync", Json.parseToJsonElement(arguments).jsonObject)).lines

        assertEquals(listOf(phrase(CardKey.SYNC_EVENTS)), card("{}"))
        assertEquals(listOf(phrase(CardKey.SYNC_EVENTS)), card("""{"since":null}"""), "null is absent")
        assertEquals(listOf(phrase(CardKey.SYNC_EVENTS), counted(CardCountKey.SYNC_LAST_DAYS, 30)), card("""{"last_days":30}"""))
        assertEquals(listOf(phrase(CardKey.SYNC_EVENTS), phrase(CardKey.SYNC_BETWEEN, verbatim("2026-01-01"), verbatim("2026-01-31"))), card("""{"since":"2026-01-01","until":"2026-01-31"}"""))
        // The dates picked on the screen are what a start without any covers.
        viewModel.eventSync.dates.value = SyncDates.Last(7)
        assertEquals(listOf(phrase(CardKey.SYNC_EVENTS), counted(CardCountKey.SYNC_LAST_DAYS, 7)), card("{}"))
        assertEquals(listOf(phrase(CardKey.SYNC_EVENTS)), card("""{"all_time":true}"""))
    }

    @Test
    fun anotherLoginOfTheSameKeyGetsASyncOfItsOwn() {
        val again = testAccount(NostrSignerInternal(keyPair), EmptyNostrClient(), scope, setOf(mine))
        assertNotSame(viewModel().eventSync, viewModel(again).eventSync)
    }
}
