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
package com.vitorpamplona.geode.limits

import com.vitorpamplona.geode.InProcessRelays
import com.vitorpamplona.geode.RelayEngine
import com.vitorpamplona.geode.config.RuntimeConfig
import com.vitorpamplona.geode.config.RuntimeConfigData
import com.vitorpamplona.geode.config.StaticConfig
import com.vitorpamplona.geode.mirror.MirrorDirection
import com.vitorpamplona.geode.mirror.MirrorUpstream
import com.vitorpamplona.geode.mirror.MirrorWorker
import com.vitorpamplona.geode.ratelimit.Notes
import com.vitorpamplona.geode.ratelimit.RateLimitedGeode
import com.vitorpamplona.geode.ratelimit.RawSocket
import com.vitorpamplona.geode.testing.preload
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.ClosedMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.CountMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.OkMessage
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation.RelayInformationLimitation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** `[limits]` as clients see it over a real websocket and real HTTP, and who it doesn't apply to. */
class RequestLimitsTest {
    private val http = OkHttpClient.Builder().build()
    private val notes = Notes()
    private val opened = mutableListOf<AutoCloseable>()

    private fun <T : AutoCloseable> T.closing() = also { opened += it }

    private fun geode(vararg limits: String) = RateLimitedGeode((listOf("[limits]") + limits).joinToString("\n")).closing()

    private fun socket(relay: RateLimitedGeode) = RawSocket(relay.server.url, http).closing()

    @AfterTest
    fun tearDown() = opened.asReversed().forEach { it.close() }

    /** Labels of every frame up to and including the first of [until]. */
    private fun RawSocket.labelsUntil(vararg until: String): List<String> {
        val labels = mutableListOf<String>()
        do labels += RawSocket.wire(next())[0].toString().trim('"') while (labels.last() !in until)
        return labels
    }

    @Test
    fun aReqGetsAtMostAPage() {
        val relay = geode("max_limit = 3")
        runBlocking { relay.engine.preload(List(10) { notes.next() }) }
        val ws = socket(relay)

        listOf("""{"kinds":[1]}""", """{"kinds":[1],"limit":9}""", """{"kinds":[1],"limit":-1}""").forEach { filter ->
            ws.send("""["REQ","s",$filter]""")
            assertEquals(3, ws.labelsUntil("EOSE", "CLOSED").count { it == "EVENT" }, filter)
        }
        ws.send("""["REQ","s",{"kinds":[1],"limit":2}]""")
        assertEquals(2, ws.labelsUntil("EOSE", "CLOSED").count { it == "EVENT" })
    }

    @Test
    fun aCountIsNotCutToAPage() {
        val relay = geode("max_limit = 3")
        runBlocking { relay.engine.preload(List(10) { notes.next() }) }
        val ws = socket(relay)
        ws.send("""["COUNT","c",{"kinds":[1]}]""")
        assertEquals(10, ws.nextMessage<CountMessage>("COUNT").result.count)
    }

    @Test
    fun oneSubscriptionTooManyIsRefusedUntilOneCloses() {
        val ws = socket(geode("max_subscriptions = 2"))
        listOf("a", "b").forEach {
            ws.send("""["REQ","$it",{"kinds":[1]}]""")
            ws.next("EOSE")
        }

        ws.send("""["REQ","c",{"kinds":[1]}]""")
        val refused = ws.nextMessage<ClosedMessage>("CLOSED", "EOSE")
        assertEquals("c", refused.subId)
        assertTrue(refused.message.startsWith("rate-limited: "), refused.message)

        ws.send("""["REQ","a",{"kinds":[7]}]""")
        ws.next("EOSE")
        ws.send("""["CLOSE","a"]""")
        ws.send("""["REQ","c",{"kinds":[1]}]""")
        ws.next("EOSE")
    }

    @Test
    fun aMessageOverTheLimitIsRefusedAndTheSocketStaysOpen() {
        val ws = socket(geode("max_message_length = 2000"))
        ws.send("""["REQ","big",{"search":"${"x".repeat(3_000)}"}]""")
        val refused = ws.nextMessage<ClosedMessage>("CLOSED")
        assertEquals("big", refused.subId)
        assertTrue(refused.message.contains("too large"), refused.message)
        ws.send("""["REQ","small",{"kinds":[1]}]""")
        ws.next("EOSE")
    }

    /** At three UTF-8 bytes a character, the largest message allowed is over the default frame cap. */
    @Test
    fun theLargestMessageAllowedFitsAFrame() {
        val ws = socket(geode())
        val frame = """["REQ","s",{"kinds":[1],"search":"%s"}]"""
        ws.send(frame.format("\u20AC".repeat(512 * 1024 - frame.length)))
        ws.next("EOSE")
    }

    @Test
    fun filtersSubIdsTagsAndContentAreBounded() {
        val relay = geode("max_filters = 2", "max_subid_length = 5", "max_content_length = 5")
        val ws = socket(relay)

        ws.send("""["REQ","many",{"kinds":[1]},{"kinds":[2]},{"kinds":[3]}]""")
        assertTrue(ws.nextMessage<ClosedMessage>("CLOSED").message.startsWith("invalid: "))
        ws.send("""["REQ","toolong",{"kinds":[1]}]""")
        assertTrue(ws.nextMessage<ClosedMessage>("CLOSED").message.startsWith("invalid: "))
        ws.send(notes.eventFrame())
        val ok = ws.nextMessage<OkMessage>("OK")
        assertFalse(ok.success)
        assertTrue(ok.message.startsWith("invalid: "), ok.message)
    }

    @Test
    fun httpCommandsAreLimitedToo() {
        val relay = geode("max_limit = 3")
        runBlocking { relay.engine.preload(List(10) { notes.next() }) }
        val request =
            Request
                .Builder()
                .url(relay.httpUrl)
                .post("""["REQ","s",{"kinds":[1]}]""".toRequestBody())
                .build()
        val lines =
            http.newCall(request).execute().use {
                it.body
                    .string()
                    .trim()
                    .lines()
            }
        assertEquals(3, lines.count { it.startsWith("[\"EVENT\"") }, lines.toString())
    }

    @Test
    fun theInfoDocumentStatesTheLimitsEnforced() {
        val limitation =
            assertNotNull(
                geode("max_limit = 300", "max_event_tags = 40", "max_filters = 0")
                    .engine.info.document.limitation,
            )
        assertEquals(300, limitation.max_limit)
        assertEquals(300, limitation.default_limit)
        assertEquals(40, limitation.max_event_tags)
        assertEquals(1_000, limitation.max_subscriptions)
        assertNull(limitation.max_filters, "off, so not stated")
        assertNull(limitation.auth_required, "not one of [limits], so nothing is claimed about it")
    }

    @Test
    fun aPersistedDocumentTakesTheConfiguredLimitsAndKeepsTheRest() {
        val persisted = Nip11RelayInformation(limitation = RelayInformationLimitation(max_limit = 9, max_filters = 9, payment_required = true))
        val engine =
            RelayEngine(
                url = "ws://127.0.0.1:7777/".normalizeRelayUrl(),
                runtimeConfig = RuntimeConfig(file = null, seed = RuntimeConfigData(info = persisted)),
                limits = StaticConfig.fromToml("[limits]\nmax_filters = 0").limits.toRelayLimits(),
            ).closing()
        val limitation = assertNotNull(engine.info.document.limitation)
        assertEquals(5_000, limitation.max_limit)
        assertEquals(500, limitation.default_limit)
        assertNull(limitation.max_filters)
        assertEquals(true, limitation.payment_required)
    }

    @Test
    fun theRelaysOwnMirrorPushesItsWholeBackfill() =
        runBlocking {
            val hub = InProcessRelays().closing()
            val upstream = "ws://upstream.relay/".normalizeRelayUrl()
            val relay = geode("max_limit = 3")
            relay.engine.preload(List(10) { notes.next() })

            val mirror = MirrorUpstream(upstream, trusted = false, backfillSeconds = 3600, direction = MirrorDirection.UP)
            MirrorWorker(upstreams = listOf(mirror), server = relay.engine.server, websocketBuilder = hub).closing().start()

            withTimeout(15_000) { while (hub.getOrCreate(upstream).store.count(Filter()) < 10) delay(25) }
        }
}
