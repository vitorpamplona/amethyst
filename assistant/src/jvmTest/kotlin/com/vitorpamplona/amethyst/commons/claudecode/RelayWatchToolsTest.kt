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

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndConfirm
import com.vitorpamplona.quartz.nip01Core.relay.client.stats.RelayStats
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.server.NostrServer
import com.vitorpamplona.quartz.nip01Core.relay.server.inprocess.InProcessWebSocket
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.FullAuthPolicy
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * relay_diagnostics and relay_watch on the app's own [NostrClient], against in-process relays:
 * [open] serves anyone, [gated] closes every REQ until NIP-42 AUTH, which nobody answers here.
 */
class RelayWatchToolsTest {
    private val open = RelayUrlNormalizer.normalizeOrNull("wss://open.test")!!
    private val gated = RelayUrlNormalizer.normalizeOrNull("wss://gated.test")!!

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val servers =
        mapOf(
            open to NostrServer(EventStore(null)),
            gated to NostrServer(EventStore(null), policyBuilder = { FullAuthPolicy(setOf(gated)) }),
        )

    private object NeverConnects : WebSocket {
        override fun needsReconnect() = false

        override fun connect() {}

        override fun disconnect() {}

        override fun send(msg: String) = false
    }

    private val sockets =
        object : WebsocketBuilder {
            override fun build(
                url: NormalizedRelayUrl,
                out: WebSocketListener,
            ): WebSocket = servers[url]?.let { InProcessWebSocket(it, out) } ?: NeverConnects
        }

    private val client = NostrClient(sockets, scope)
    private val stats = RelayStats(client)
    private val author = NostrSignerInternal(KeyPair())
    private val account = testAccount(NostrSignerInternal(KeyPair()), client, scope)
    private val sessions = RelaySessions()
    private val tools = RelayToolServer({ account }, { sockets }, sessions, relayStatsOf = { stats })

    @AfterTest
    fun tearDown() {
        sessions.closeAll()
        stats.destroy()
        client.close()
        scope.cancel()
    }

    private suspend fun call(
        tool: String,
        json: String,
    ) = tools.call(tool, Json.parseToJsonElement(json).jsonObject)

    private suspend fun seed(vararg texts: String): List<Event> =
        texts.mapIndexed { i, text ->
            author.sign<Event>(EventTemplate(1_700_000_000L + i, 1, arrayOf(arrayOf("t", "watch")), text)).also {
                assertTrue(client.publishAndConfirm(it, setOf(open)), "seeding")
            }
        }

    @Test
    fun watchRecordsTheAppsOwnTrafficWithThatRelayOnly() =
        runBlocking {
            val seeded = seed("a secret-ish note body")

            val started = call(RelayToolServer.WATCH, """{"relay":"${open.url}"}""")
            assertFalse(started.isError, started.text)

            // The app subscribes on its own, as a feed would: not through any assistant tool.
            client.subscribe("feed1", mapOf(open to listOf(Filter(kinds = listOf(1), authors = listOf(author.pubKey))), gated to listOf(Filter(kinds = listOf(1)))))
            // A read returns as soon as something is new: read until the EOSE lands.
            var all = ""
            repeat(10) { if (!all.contains("EOSE")) all += call(RelayToolServer.WATCH_READ, """{"wait_ms":3000}""").text }

            assertContains(all, "→ [\"REQ\",\"feed1\"")
            assertContains(all, "← [\"EVENT\",\"feed1\",{\"id\":\"${seeded[0].id}\"")
            assertContains(all, "content, tags and sig left out")
            assertFalse(all.contains("secret-ish"), all)
            assertContains(all, "[\"EOSE\",\"feed1\"]")
            assertContains(all, "REQ 1")
            // The gated relay's traffic is someone else's watch.
            assertFalse(all.contains("auth-required"), all)

            // Nothing new: the next read says so instead of repeating.
            assertContains(call(RelayToolServer.WATCH_READ, """{"wait_ms":0}""").text, "(nothing new)")

            val stopped = call(RelayToolServer.WATCH_STOP, """{"relay":"${open.url}"}""")
            assertContains(stopped.text, "Stopped watching")
            client.unsubscribe("feed1")
            assertTrue(sessions.watches.all().isEmpty())
            assertTrue(call(RelayToolServer.WATCH_READ, "{}").isError)
        }

    @Test
    fun fullEventsKeepsTheContent() =
        runBlocking {
            seed("whole body please")
            call(RelayToolServer.WATCH, """{"relay":"${open.url}","full_events":true}""")
            client.subscribe("feed2", mapOf(open to listOf(Filter(kinds = listOf(1), authors = listOf(author.pubKey)))))
            var text = ""
            repeat(3) { if (!text.contains("whole body please")) text += call(RelayToolServer.WATCH_READ, """{"wait_ms":3000}""").text }
            assertContains(text, "whole body please")
        }

    @Test
    fun diagnosticsShowOpenRequestsAndWhatTheRelaySaid() =
        runBlocking {
            client.subscribe("stuck1", mapOf(gated to listOf(Filter(kinds = listOf(4), limit = 7))))
            // Wait for the relay's CLOSED to reach the stats.
            var report = ""
            repeat(50) {
                report = call(RelayToolServer.DIAGNOSE, """{"relay":"${gated.url}"}""").text
                if (report.contains("auth-required")) return@repeat
                delay(100)
            }
            assertContains(report, "wss://gated.test/ in the app's relay pool")
            assertContains(report, "Subscription closed: stuck1 auth-required")
            assertContains(report, "1 connection attempt")
            assertContains(report, "Not watched")

            val unknown = call(RelayToolServer.DIAGNOSE, """{"relay":"not a relay"}""")
            assertTrue(unknown.isError)
        }

    @Test
    fun diagnosticsListTheSubscriptionsTheAppHasOpen() =
        runBlocking {
            client.subscribe("live1", mapOf(open to listOf(Filter(kinds = listOf(1), limit = 3))))
            val report = call(RelayToolServer.DIAGNOSE, """{"relay":"${open.url}"}""").text
            assertContains(report, "- live1: [{\"kinds\":[1],\"limit\":3}]")
        }

    @Test
    fun aFirstReadWaitsForTrafficInsteadOfTheStartLine() =
        runBlocking {
            call(RelayToolServer.WATCH, """{"relay":"${open.url}"}""")
            val started = System.currentTimeMillis()
            val read = call(RelayToolServer.WATCH_READ, """{"wait_ms":600}""")
            assertTrue(System.currentTimeMillis() - started >= 500, "returned before waiting")
            assertContains(read.text, "(nothing new)")
        }

    @Test
    fun aHugeReqIsCutWhenRecorded() =
        runBlocking {
            call(RelayToolServer.WATCH, """{"relay":"${open.url}"}""")
            val authors = List(400) { i -> i.toString().padStart(64, '0') }
            client.subscribe("big1", mapOf(open to listOf(Filter(kinds = listOf(1), authors = authors))))
            val watch = sessions.watches[open]!!
            watch.awaitFrame(0, 5_000)
            val req = watch.log.frames().first { it.label == "REQ" }
            assertTrue(req.text.length < RelayWatch.FRAME_CHARS + 100, "kept ${req.text.length} chars")
            assertContains(req.text, "more characters)")
        }

    @Test
    fun theFrameLogKeepsWithinItsTextBudget() {
        val log = FrameLog(maxFrames = 100, maxChars = 1_000)
        repeat(10) { log.append(SessionFrame.Direction.RECEIVED, "x".repeat(300)) }
        val kept = log.frames()
        assertTrue(kept.sumOf { it.text.length } <= 1_000)
        assertTrue(kept.last().seq == 10L)
        assertTrue(log.droppedUnread() > 0)
        // One frame over the budget on its own still stays.
        log.append(SessionFrame.Direction.RECEIVED, "y".repeat(5_000))
        assertTrue(
            log
                .frames()
                .single()
                .text.length == 5_000,
        )
    }

    @Test
    fun aStopBeforeTheStartLeavesNoListener() {
        val watch = RelayWatch(open, client, fullEvents = false)
        watch.stop()
        watch.start()
        client.subscribe("late1", mapOf(open to listOf(Filter(kinds = listOf(1), limit = 1))))
        Thread.sleep(500)
        assertTrue(watch.log.frames().none { it.label == "REQ" }, watch.log.frames().joinToString { it.text })
    }

    @Test
    fun diagnosticsDoNotAddAStatsEntry() =
        runBlocking {
            val unused = RelayUrlNormalizer.normalizeOrNull("wss://never.used.test")!!
            val report = call(RelayToolServer.DIAGNOSE, """{"relay":"${unused.url}"}""").text
            assertContains(report, "the app hasn't used it")
            assertFalse(unused in stats.snapshot())
        }

    @Test
    fun closingTheAssistantStopsItsWatches() =
        runBlocking {
            call(RelayToolServer.WATCH, """{"relay":"${open.url}"}""")
            val watch = sessions.watches[open]!!
            sessions.closeAll()
            assertTrue(watch.isStopped)
            assertTrue(sessions.watches.all().isEmpty())
        }
}
