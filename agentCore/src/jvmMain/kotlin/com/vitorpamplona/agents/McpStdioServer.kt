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

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException

/**
 * [server] over the MCP stdio transport, for a client that starts it as a process: one JSON-RPC
 * message per line in [input], one per line in [output], and nothing else may write to [output].
 * [McpHttpServer] is the same over HTTP. [gate] is asked before every call ([McpDispatcher.handle]).
 *
 * Calls run at the same time, so a slow one holds back neither the others nor a `ping`; answers go
 * out as they are ready, whole lines at a time.
 */
class McpStdioServer(
    private val server: HostToolServer,
    private val input: InputStream,
    private val output: OutputStream,
    private val gate: (suspend (tool: String, arguments: JsonObject) -> String?)? = null,
    /** How long the calls under way may go on once [input] has ended. */
    private val graceMs: Long = 10_000,
) {
    private val running = ConcurrentHashMap<JsonElement, Job>()

    /** Serves until [input] ends, then gives the calls under way [graceMs] to finish and stops the rest: the client is gone. Ends at once when [output] is closed. */
    suspend fun run() =
        coroutineScope {
            val lines = input.bufferedReader()
            while (isActive) {
                val line = withContext(Dispatchers.IO) { lines.readLine() } ?: break
                if (line.isBlank()) continue
                val message = parse(line) ?: continue
                val id = message["id"]?.takeIf { it !is JsonNull }
                val method = (message["method"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
                when {
                    // A notification has no answer, and a message without a method is an answer to us.
                    id == null -> {
                        if (method == CANCELLED) cancel(message)
                    }

                    method == null -> {}

                    else -> {
                        // Known before it runs, so a cancellation right behind it finds it.
                        val call = launch(Dispatchers.Default, CoroutineStart.LAZY) { write(answer(id, message)) }
                        running[id] = call
                        val _ = call.invokeOnCompletion { val _ = running.remove(id, call) }
                        val _ = call.start()
                    }
                }
            }
            // Not [running]: a client that used an id twice has two calls there and one entry.
            val calls = coroutineContext.job.children.toList()
            withTimeoutOrNull(graceMs) { calls.joinAll() } ?: calls.forEach { it.cancel() }
        }

    private suspend fun answer(
        id: JsonElement,
        message: JsonObject,
    ): JsonObject =
        try {
            McpDispatcher.handle(server, message, gate)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The class only: a message can quote what the call was given.
            error(id, INTERNAL_ERROR, "the call failed: ${e::class.simpleName}")
        }

    /** The client gave up on a call: it gets no answer. */
    private fun cancel(message: JsonObject) {
        val request = (message["params"] as? JsonObject)?.get("requestId") ?: return
        running[request]?.cancel()
    }

    /** The message in [line], or null after answering that there is none. */
    private suspend fun parse(line: String): JsonObject? {
        val element =
            try {
                JSON.parseToJsonElement(line)
            } catch (_: SerializationException) {
                write(error(JsonNull, PARSE_ERROR, "Parse error: a message is one line of JSON"))
                return null
            }
        if (element is JsonObject) return element
        write(error(JsonNull, INVALID_REQUEST, "Invalid request: a message is a JSON object"))
        return null
    }

    private suspend fun write(message: JsonObject) =
        withContext(Dispatchers.IO) {
            ensureActive()
            val bytes = (message.toString() + "\n").encodeToByteArray()
            synchronized(output) {
                output.write(bytes)
                output.flush()
            }
        }

    private fun error(
        id: JsonElement,
        code: Int,
        text: String,
    ) = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id)
        put(
            "error",
            buildJsonObject {
                put("code", code)
                put("message", text)
            },
        )
    }

    private companion object {
        const val CANCELLED = "notifications/cancelled"
        const val PARSE_ERROR = -32700
        const val INVALID_REQUEST = -32600
        const val INTERNAL_ERROR = -32603
        val JSON = Json { ignoreUnknownKeys = true }
    }
}
