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
package com.vitorpamplona.amethyst.commons.frontpage

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okio.IOException

/** [body] asking for its answer as a stream, with the token count at its end. */
internal fun streamingRequestBody(body: String): String =
    JsonObject(
        Json.parseToJsonElement(body).jsonObject +
            mapOf(
                "stream" to JsonPrimitive(true),
                "stream_options" to buildJsonObject { put("include_usage", true) },
            ),
    ).toString()

/** The statuses a provider refuses a streamed request with: it is asked once more without. */
internal val STREAM_REFUSALS = setOf(400, 415, 422)

/**
 * A streamed Chat Completions answer put back together: [read] takes its lines, telling [onText] the
 * text as it grows, and [finish] gives the body the same request would have had without a stream,
 * tool calls and token count included.
 */
internal class ChatCompletionStream(
    private val onText: (String) -> Unit,
) {
    /** One call as its pieces add up. [extra] is what else the provider sent with it, which some want back (Gemini's thought signature). */
    private class Call(
        val index: Int?,
    ) {
        var id = ""
        var name = ""
        val arguments = StringBuilder()
        val extra = LinkedHashMap<String, JsonElement>()
    }

    private val text = StringBuilder()
    private val calls = ArrayList<Call>()
    private var usage: JsonObject? = null
    private var finishReason: String? = null
    private var done = false

    /** Reads one line; true when the stream has ended. */
    fun read(line: String): Boolean {
        val trimmed = line.trim()
        if (!trimmed.startsWith("data:")) return done
        val data = trimmed.removePrefix("data:").trim()
        if (data == "[DONE]") {
            done = true
            return true
        }
        val chunk =
            try {
                Json.parseToJsonElement(data) as? JsonObject
            } catch (e: SerializationException) {
                null
            } ?: return false
        chunk["error"]?.takeIf { it !is JsonNull }?.let { error ->
            throw IOException("The AI provider stopped: ${(error as? JsonObject)?.string("message") ?: error.toString().take(400)}")
        }
        (chunk["usage"] as? JsonObject)?.let { usage = it }
        val choice = (chunk["choices"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return false
        choice.string("finish_reason")?.let { finishReason = it }
        val delta = choice["delta"] as? JsonObject ?: return false
        delta.string("content")?.takeIf { it.isNotEmpty() }?.let {
            text.append(it)
            onText(it)
        }
        (delta["tool_calls"] as? JsonArray)?.forEach { piece -> (piece as? JsonObject)?.let(::addToCall) }
        return false
    }

    private fun addToCall(piece: JsonObject) {
        val index = (piece["index"] as? JsonPrimitive)?.intOrNull
        val id = piece.string("id").orEmpty()
        // Pieces of one call share its index. A provider that numbers none, or gives every call the
        // same number, sends each with its own id.
        val known = if (index != null) calls.lastOrNull { it.index == index } else calls.lastOrNull()
        val call = known?.takeIf { id.isEmpty() || it.id.isEmpty() || it.id == id } ?: Call(index).also { calls += it }
        if (id.isNotEmpty()) call.id = id
        val function = piece["function"] as? JsonObject
        function?.string("name")?.takeIf { call.name.isEmpty() }?.let { call.name = it }
        function?.string("arguments")?.let { call.arguments.append(it) }
        piece.forEach { (key, value) -> if (key !in CALL_KEYS && value !is JsonNull) call.extra[key] = value }
    }

    /** The whole answer, or an [IOException] when the stream broke off before its end. */
    fun finish(): String {
        if (!done && finishReason == null) throw IOException("The AI provider's answer was cut off.")
        return buildJsonObject {
            put(
                "choices",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("message", message())
                            finishReason?.let { put("finish_reason", it) }
                        },
                    )
                },
            )
            usage?.let { put("usage", it) }
        }.toString()
    }

    private fun message(): JsonObject =
        buildJsonObject {
            put("role", "assistant")
            put("content", text.toString())
            if (calls.isEmpty()) return@buildJsonObject
            put(
                "tool_calls",
                buildJsonArray {
                    calls.forEach { call ->
                        add(
                            buildJsonObject {
                                put("id", call.id)
                                put("type", "function")
                                put(
                                    "function",
                                    buildJsonObject {
                                        put("name", call.name)
                                        // A tool without arguments may stream none, and a later request refuses "".
                                        put("arguments", call.arguments.toString().ifBlank { "{}" })
                                    },
                                )
                                call.extra.forEach { (key, value) -> put(key, value) }
                            },
                        )
                    }
                },
            )
        }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private companion object {
        val CALL_KEYS = setOf("index", "id", "type", "function")
    }
}
