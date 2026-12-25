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
package com.vitorpamplona.agents

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * [servers] as Streamable HTTP MCP servers, for an agent that can't reach the app's tools in-process
 * (Codex): one endpoint per server at [urlOf], on this computer's loopback only, at a port the
 * system picks, behind a random bearer [token]. It answers with plain JSON, never a stream: each
 * tool gives back its whole result. [gate] is asked before every call ([McpDispatcher.handle]).
 *
 * One per agent connection; [close] it with the connection.
 */
class McpHttpServer(
    private val servers: List<HostToolServer>,
    private val gate: (suspend (tool: String, arguments: JsonObject) -> String?)? = null,
) : AutoCloseable {
    /** What a client sends as `Authorization: Bearer <token>`. */
    val token: String = ByteArray(32).also { SecureRandom().nextBytes(it) }.let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }

    private val byName = servers.associateBy { it.name }

    // A call can wait minutes on the user's approval: a thread each, not a fixed pool.
    private val executor: ExecutorService =
        Executors.newCachedThreadPool { runnable -> Thread(runnable, "mcp-http").apply { isDaemon = true } }

    private val http: HttpServer =
        HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
            createContext(PATH) { exchange -> handle(exchange) }
            executor = this@McpHttpServer.executor
            start()
        }

    val port: Int get() = http.address.port

    /** Where [server] answers. */
    fun urlOf(server: HostToolServer): String = "http://127.0.0.1:$port$PATH${server.name}"

    private fun handle(exchange: HttpExchange) {
        exchange.use {
            try {
                if (!authorized(exchange)) return reply(exchange, 401, null)
                val server = byName[exchange.requestURI.path.removePrefix(PATH)] ?: return reply(exchange, 404, null)
                when (exchange.requestMethod) {
                    "POST" -> {
                        val message =
                            try {
                                JSON.parseToJsonElement(exchange.requestBody.readBytes().decodeToString()).jsonObject
                            } catch (e: SerializationException) {
                                return reply(exchange, 400, null)
                            } catch (e: IllegalArgumentException) {
                                return reply(exchange, 400, null)
                            }
                        // A notification or a response from the client: nothing to answer.
                        if (message["id"] == null || message["method"] == null) return reply(exchange, 202, null)
                        val answer = runBlocking { McpDispatcher.handle(server, message, gate) }
                        reply(exchange, 200, answer.toString())
                    }

                    // No server-to-client stream, and no session to end.
                    "GET" -> {
                        reply(exchange, 405, null)
                    }

                    "DELETE" -> {
                        reply(exchange, 200, null)
                    }

                    else -> {
                        reply(exchange, 405, null)
                    }
                }
            } catch (e: IOException) {
                // The client went away mid-call.
            }
        }
    }

    private fun authorized(exchange: HttpExchange): Boolean {
        val sent =
            exchange.requestHeaders
                .getFirst("Authorization")
                ?.removePrefix("Bearer ")
                ?.trim() ?: return false
        return MessageDigest.isEqual(sent.toByteArray(), token.toByteArray())
    }

    private fun reply(
        exchange: HttpExchange,
        status: Int,
        json: String?,
    ) {
        if (json == null) {
            exchange.sendResponseHeaders(status, -1)
            return
        }
        val bytes = json.toByteArray()
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.write(bytes)
    }

    override fun close() {
        http.stop(0)
        executor.shutdownNow()
    }

    companion object {
        const val PATH = "/mcp/"
        private val JSON = Json { ignoreUnknownKeys = true }
    }
}
