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

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ChatCompletionStreamTest {
    private val heard = mutableListOf<String>()

    private fun answerOf(vararg data: String): JsonObject {
        val stream = ChatCompletionStream { heard += it }
        for (line in data) if (stream.read("data: $line")) break
        return Json.parseToJsonElement(stream.finish()).jsonObject
    }

    private fun JsonObject.message() =
        getValue("choices")
            .jsonArray
            .first()
            .jsonObject
            .getValue("message")
            .jsonObject

    private fun JsonObject.calls() =
        message().getValue("tool_calls").jsonArray.map { call ->
            val function = call.jsonObject.getValue("function").jsonObject
            Triple(
                call.jsonObject
                    .getValue("id")
                    .jsonPrimitive.content,
                function.getValue("name").jsonPrimitive.content,
                function.getValue("arguments").jsonPrimitive.content,
            )
        }

    @Test
    fun textIsHeardAsItComesAndGivenWhole() {
        val answer =
            answerOf(
                """{"choices":[{"delta":{"role":"assistant","content":""}}]}""",
                """{"choices":[{"delta":{"content":"Good "}}],"usage":null}""",
                """{"choices":[{"delta":{"content":"morning"}}]}""",
                """{"choices":[{"delta":{},"finish_reason":"stop"}]}""",
                """{"choices":[],"usage":{"prompt_tokens":12,"completion_tokens":2}}""",
                "[DONE]",
            )
        assertEquals(listOf("Good ", "morning"), heard)
        assertEquals(
            "Good morning",
            answer
                .message()
                .getValue("content")
                .jsonPrimitive.content,
        )
        assertEquals(
            "12",
            answer
                .getValue("usage")
                .jsonObject
                .getValue("prompt_tokens")
                .jsonPrimitive.content,
        )
    }

    @Test
    fun callsArePutTogetherByIndex() {
        val answer =
            answerOf(
                """{"choices":[{"delta":{"content":null,"tool_calls":[{"index":0,"id":"a","type":"function","function":{"name":"zap","arguments":""}}]}}]}""",
                """{"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"{\"sats\":"}}]}}]}""",
                """{"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"21}"}}]}}]}""",
                """{"choices":[{"delta":{"tool_calls":[{"index":1,"id":"b","function":{"name":"home"}}]}}]}""",
                """{"choices":[{"delta":{},"finish_reason":"tool_calls"}]}""",
            )
        assertEquals(listOf(Triple("a", "zap", """{"sats":21}"""), Triple("b", "home", "{}")), answer.calls())
    }

    @Test
    fun wholeCallsThatShareAnIndexOrHaveNoneStayApartAndKeepWhatElseTheyCarry() {
        val answer =
            answerOf(
                """{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"a","function":{"name":"x","arguments":"{}"},"extra_content":{"google":{"thought_signature":"s"}}}]}}]}""",
                """{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"b","function":{"name":"y","arguments":"{}"}}]}}]}""",
                """{"choices":[{"delta":{"tool_calls":[{"id":"c","function":{"name":"z","arguments":"{}"}}]},"finish_reason":"stop"}]}""",
            )
        assertEquals(listOf("a", "b", "c"), answer.calls().map { it.first })
        val first =
            answer
                .message()
                .getValue("tool_calls")
                .jsonArray
                .first()
                .jsonObject
        assertEquals("""{"google":{"thought_signature":"s"}}""", first.getValue("extra_content").toString())
    }

    @Test
    fun aBrokenStreamIsNoAnswer() {
        assertFailsWith<IOException> { answerOf("""{"choices":[{"delta":{"content":"Half"}}]}""") }
        assertFailsWith<IOException> { answerOf("""{"error":{"message":"Overloaded"}}""") }
    }

    @Test
    fun aStreamedRequestKeepsTheRest() {
        assertEquals("""{"model":"m","stream":true,"stream_options":{"include_usage":true}}""", streamingRequestBody("""{"model":"m"}"""))
    }
}
