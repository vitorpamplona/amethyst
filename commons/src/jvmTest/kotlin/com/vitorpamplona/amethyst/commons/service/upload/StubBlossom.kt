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
package com.vitorpamplona.amethyst.commons.service.upload

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import java.net.InetSocketAddress
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * A small Blossom server on loopback: it keeps blobs in memory, records every request, and can be
 * told to refuse. [refuse] is asked first, and answers for the server when it isn't null.
 */
class StubBlossom(
    var refuse: (Request) -> Refusal? = { null },
) : AutoCloseable {
    class Request(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: ByteArray,
    ) {
        /** The signed token, when there is one. */
        val auth: Event? get() = headers["authorization"]?.removePrefix("Nostr ")?.let { Event.fromJson(Base64.getDecoder().decode(it).decodeToString()) }

        /** The values of one of the token's tags. */
        fun authTag(name: String): List<String> =
            auth
                ?.tags
                ?.filter { it[0] == name }
                ?.map { it[1] }
                .orEmpty()
    }

    class Refusal(
        val status: Int,
        val reason: String? = null,
        val location: String? = null,
    )

    val blobs = linkedMapOf<String, ByteArray>()
    val requests = CopyOnWriteArrayList<Request>()
    private val threads = Executors.newFixedThreadPool(8)
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val url: String

    init {
        server.executor = threads
        server.createContext("/") { exchange -> exchange.use(::answer) }
        server.start()
        url = "http://127.0.0.1:${server.address.port}"
    }

    fun put(bytes: ByteArray): String = sha256(bytes).toHexKey().also { synchronized(blobs) { blobs[it] = bytes } }

    fun uploads() = requests.filter { it.method == "PUT" }

    private fun answer(exchange: HttpExchange) {
        val request = Request(exchange.requestMethod, exchange.requestURI.path, exchange.requestHeaders.entries.associate { it.key.lowercase() to it.value.first() }, exchange.requestBody.readBytes())
        requests += request
        refuse(request)?.let { refusal ->
            refusal.reason?.let { exchange.responseHeaders.set("X-Reason", it) }
            refusal.location?.let { exchange.responseHeaders.set("Location", it) }
            return exchange.sendResponseHeaders(refusal.status, -1)
        }
        val hash = request.path.removePrefix("/").substringBefore('.')
        val blob = synchronized(blobs) { blobs[hash] }
        when {
            request.method == "PUT" && (request.path == "/upload" || request.path == "/media") -> {
                reply(exchange, descriptor(put(request.body), request.body.size))
            }

            request.method == "GET" && request.path.startsWith("/list/") -> {
                reply(exchange, synchronized(blobs) { blobs.entries.joinToString(",", "[", "]") { descriptor(it.key, it.value.size) } })
            }

            request.method == "DELETE" && blob != null -> {
                synchronized(blobs) { blobs.remove(hash) }
                exchange.sendResponseHeaders(200, -1)
            }

            request.method == "HEAD" && blob != null -> {
                exchange.responseHeaders.set("Content-Length", blob.size.toString())
                exchange.sendResponseHeaders(200, -1)
            }

            request.method == "GET" && blob != null -> {
                exchange.sendResponseHeaders(200, blob.size.toLong())
                exchange.responseBody.write(blob)
            }

            else -> {
                exchange.sendResponseHeaders(404, -1)
            }
        }
    }

    private fun descriptor(
        hash: String,
        size: Int,
    ) = """{"url":"$url/$hash","sha256":"$hash","size":$size,"type":"text/plain","uploaded":1700000000}"""

    private fun reply(
        exchange: HttpExchange,
        json: String,
    ) {
        val bytes = json.encodeToByteArray()
        exchange.responseHeaders.set("Content-Type", "application/json")
        exchange.sendResponseHeaders(200, bytes.size.toLong())
        exchange.responseBody.write(bytes)
    }

    override fun close() {
        server.stop(0)
        threads.shutdownNow()
    }
}
