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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.cordn.fixture.CordnFixtureCoordinator
import com.vitorpamplona.cordn.spec00Coordinator.CoordinatorMethod
import com.vitorpamplona.quartz.contextvm.core.CvmKinds
import com.vitorpamplona.quartz.contextvm.fixture.CvmFixtureServer
import com.vitorpamplona.quartz.contextvm.fixture.InMemoryRelayPool
import com.vitorpamplona.quartz.contextvm.jsonrpc.JsonRpcSuccess
import com.vitorpamplona.quartz.contextvm.transport.cvmRelayPool
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient

/**
 * A cordn coordinator on a real relay: cordn-kmp's fixture coordinator behind quartz's ContextVM
 * fixture server, whose in-memory relay is bridged to [relayUrl]. Everything between amy and that
 * relay is what ships.
 */
class CordnTestCoordinator(
    relayUrl: String,
) : AutoCloseable {
    private val signer = NostrSignerInternal(KeyPair())
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val http = OkHttpClient()
    private val client = NostrClient(BasicOkHttpWebSocket.Builder { http }, scope)
    private val relay = client.cvmRelayPool(setOf(RelayUrlNormalizer.normalize(relayUrl)))
    private val memory = InMemoryRelayPool()
    private val coordinator = CordnFixtureCoordinator().apply { messageClock = System::currentTimeMillis }
    private val inbox = Channel<Event>(Channel.UNLIMITED)

    val pubKey: HexKey get() = signer.pubKey

    /** Leaves a subscription open until its caller gives up, as a real coordinator does; the fixture ends it at once. */
    @Volatile
    var holdsStreams = false

    /** How many subscriptions were opened. */
    @Volatile
    var streams = 0
        private set

    private val server =
        CvmFixtureServer(memory, signer, injectClientPubkey = true) { request ->
            if (request.method == "initialize") JsonRpcSuccess(request.id, INITIALIZE) else coordinator.handle(request)
        }

    init {
        server.start()
        coordinator.emitStream = { frames, to, request ->
            streams++
            frames.forEach { server.reply(it, to, request) }
        }
        relay.subscribe(signer.pubKey, intArrayOf(CvmKinds.MESSAGE) + CvmKinds.GIFT_WRAPS) { inbox.trySend(it) }
        scope.launch { announce() }
        scope.launch {
            val seen = HashSet<HexKey>()
            for (event in inbox) if (seen.add(event.id)) answer(event)
        }
    }

    private suspend fun answer(event: Event) {
        memory.published.clear()
        memory.publish(event)
        val before = streams
        server.pump()
        val replies = memory.published.filter { it.id != event.id }
        // The result ends a stream, and goes out after its frames.
        (if (holdsStreams && streams > before) replies.dropLast(1) else replies).forEach { relay.publish(it) }
    }

    /** The CEP-6 announcements `coordinator discover` looks for. */
    private suspend fun announce() {
        val tools = CoordinatorMethod.entries.joinToString(",") { """{"name":"${it.wire}","inputSchema":{"type":"object"}}""" }
        relay.publish(signer.sign<Event>(TimeUtils.now(), CvmKinds.SERVER_ANNOUNCEMENT, arrayOf(arrayOf("name", "fixture")), INITIALIZE.toString()))
        relay.publish(signer.sign<Event>(TimeUtils.now(), CvmKinds.TOOLS_LIST, emptyArray(), """{"tools":[$tools]}"""))
    }

    override fun close() {
        server.stop()
        client.close()
        scope.cancel()
        http.dispatcher.executorService.shutdown()
        http.connectionPool.evictAll()
    }

    private companion object {
        val INITIALIZE =
            Json
                .parseToJsonElement("""{"protocolVersion":"2025-06-18","serverInfo":{"name":"fixture","version":"1"},"capabilities":{"tools":{}}}""")
                .jsonObject
    }
}
