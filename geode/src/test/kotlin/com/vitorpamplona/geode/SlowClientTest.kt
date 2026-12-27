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
package com.vitorpamplona.geode

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import com.vitorpamplona.quartz.utils.EventFactory
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.File
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.nio.file.Files
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Clients that stop reading, or leave in the middle of an answer, must cost the others nothing. */
class SlowClientTest {
    private lateinit var dir: File
    private lateinit var relay: RelayEngine
    private lateinit var server: KtorRelay
    private val http = OkHttpClient()
    private var made = 0

    @BeforeTest
    fun setup() {
        dir = Files.createTempDirectory("geode-slow").toFile()
        val url = "ws://127.0.0.1:7771/".normalizeRelayUrl()
        // One reader, so that one client holding it is enough.
        relay = RelayEngine(url, EventStore(File(dir, "e.db").path, relay = url, indexStrategy = RelayIndexingStrategy, numReaders = 1))
    }

    @AfterTest
    fun teardown() {
        server.stop(gracePeriodMillis = 0, timeoutMillis = 1_000)
        relay.close()
        http.dispatcher.executorService.shutdown()
        http.connectionPool.evictAll()
        dir.deleteRecursively()
    }

    private fun start(deadline: Duration) {
        server = KtorRelay(relay, slowClientDeadline = deadline).start()
    }

    private fun event(content: String): Event = EventFactory.create((++made).toString(16).padStart(64, '0'), "a".repeat(64), 1_700_000_000L + made, 1, emptyArray(), content, "0".repeat(128))

    /** By default 40 MB: more than the sockets and the relay's own queue hold together. */
    private fun fill(
        events: Int = 4_000,
        size: Int = 10_000,
    ) = runBlocking { repeat(events / 100) { relay.store.batchInsert(List(100) { event("y".repeat(size)) }) } }

    /** Sends one frame and reads only what the test asks for. */
    private inner class RawClient(
        command: String,
    ) : AutoCloseable {
        private val socket = Socket().apply { receiveBufferSize = 4_096 }
        val input: InputStream

        init {
            val uri = URI(server.url)
            socket.connect(InetSocketAddress(uri.host, uri.port), 10_000)
            socket.soTimeout = 20_000
            input = socket.getInputStream()
            val out = socket.getOutputStream()
            out.write(
                (
                    "GET / HTTP/1.1\r\nHost: ${uri.host}:${uri.port}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                        "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nSec-WebSocket-Version: 13\r\n\r\n"
                ).toByteArray(),
            )
            val head = StringBuilder()
            while (!head.endsWith("\r\n\r\n")) head.append(input.read().toChar())
            check(command.length < 126)
            out.write(byteArrayOf(0x81.toByte(), (0x80 or command.length).toByte(), 0, 0, 0, 0) + command.toByteArray())
            out.flush()
        }

        override fun close() = socket.close()
    }

    /** A client that reads; [ask] returns once its frame got the answer that starts with [answer]. */
    private inner class Client : WebSocketListener() {
        val frames = LinkedBlockingQueue<String>()
        val socket: WebSocket = http.newWebSocket(Request.Builder().url(server.url.replace("ws://", "http://")).build(), this)

        override fun onMessage(
            webSocket: WebSocket,
            text: String,
        ) {
            frames.add(text)
        }

        override fun onFailure(
            webSocket: WebSocket,
            t: Throwable,
            response: Response?,
        ) {
            frames.add("FAILED $t")
        }

        fun ask(
            command: String,
            answer: String,
            within: Duration,
        ) {
            assertTrue(socket.send(command))
            val until = System.nanoTime() + within.inWholeNanoseconds
            while (true) {
                val frame = assertNotNull(frames.poll(until - System.nanoTime(), TimeUnit.NANOSECONDS), "no $answer within $within")
                if (frame.startsWith(answer)) return
            }
        }
    }

    private fun awaitSessions(
        count: Int,
        within: Duration,
    ) {
        val until = System.nanoTime() + within.inWholeNanoseconds
        while (server.activeSessionCount != count && System.nanoTime() < until) Thread.sleep(20)
        assertEquals(count, server.activeSessionCount)
    }

    @Test
    fun aClientThatLeavesMidAnswerFreesItsReader() {
        // Many small ones, and closed at once: the answer is still being queued when the socket goes.
        fill(events = 60_000, size = 200)
        start(deadline = 60.seconds)
        repeat(4) {
            RawClient("[\"REQ\",\"all\",{\"kinds\":[1]}]").use { assertEquals(5_000, it.input.readNBytes(5_000).size) }
        }
        Client().ask("[\"REQ\",\"one\",{\"kinds\":[1],\"limit\":1}]", "[\"EOSE\"", within = 15.seconds)
        awaitSessions(1, within = 15.seconds)
    }

    @Test
    fun aClientThatStopsReadingItsAnswerIsDropped() {
        fill()
        start(deadline = 2.seconds)
        RawClient("[\"REQ\",\"all\",{\"kinds\":[1]}]").use {
            assertEquals(5_000, it.input.readNBytes(5_000).size)
            Client().ask("[\"REQ\",\"one\",{\"kinds\":[1],\"limit\":1}]", "[\"EOSE\"", within = 20.seconds)
            awaitSessions(1, within = 10.seconds)
        }
    }

    @Test
    fun aStalledSubscriberDoesNotHoldUpPublishers() {
        start(deadline = 60.seconds)
        RawClient("[\"REQ\",\"live\",{\"kinds\":[1],\"limit\":1}]").use { stalled ->
            assertEquals('['.code, stalled.input.readNBytes(3)[2].toInt())
            val reader = Client()
            reader.ask("[\"REQ\",\"live\",{\"kinds\":[1],\"limit\":1}]", "[\"EOSE\"", within = 10.seconds)
            val publisher = Client()
            // 30 MB of live events for a client that reads none: past what the relay keeps for it.
            repeat(300) {
                val event = event("z".repeat(100_000))
                publisher.ask("[\"EVENT\",${event.toJson()}]", "[\"OK\",\"${event.id}\",true", within = 10.seconds)
            }
            awaitSessions(2, within = 10.seconds)
            val got = generateSequence { reader.frames.poll(5, TimeUnit.SECONDS) }.filter { it.startsWith("[\"EVENT\"") }.take(300).toList()
            assertEquals((1..300).map { it.toString(16).padStart(64, '0') }, got.map { it.substringAfter("\"id\":\"").take(64) })
        }
        assertEquals(300, runBlocking { relay.store.count(Filter(kinds = listOf(1))) })
    }

    @Test
    fun aHealthyClientGetsAnAnswerLargerThanTheQueue() {
        fill()
        start(deadline = 2.seconds)
        val client = Client()
        assertTrue(client.socket.send("[\"REQ\",\"all\",{\"kinds\":[1]}]"))
        val events = generateSequence { client.frames.poll(20, TimeUnit.SECONDS) }.takeWhile { !it.startsWith("[\"EOSE\"") }.count { it.startsWith("[\"EVENT\"") }
        assertEquals(4_000, events)
    }
}
