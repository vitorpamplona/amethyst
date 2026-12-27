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

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class McpStdioServerTest {
    private val pinged = CompletableDeferred<Unit>()

    private val server =
        object : HostToolServer {
            override val name = "test"
            override val instructions = "how to"
            override val tools =
                listOf(
                    HostTool("slow", "Waits", JsonObject(emptyMap()), ToolEffect.READS),
                    HostTool("post", "Posts", JsonObject(emptyMap()), ToolEffect.WRITES),
                    HostTool("breaks", "Fails", JsonObject(emptyMap())),
                )

            override suspend fun call(
                tool: String,
                arguments: JsonObject,
            ): HostToolResult {
                if (tool == "breaks") throw IllegalStateException("holds something private")
                if (tool == "slow") pinged.await()
                return HostToolResult("did $tool")
            }
        }

    /** What the server writes for [lines], one message per line. */
    private fun serve(vararg lines: String): List<JsonObject> {
        val output = ByteArrayOutputStream()
        runBlocking { withTimeout(10_000) { McpStdioServer(server, lines.joinToString("\n").byteInputStream(), output).run() } }
        return output
            .toString(Charsets.UTF_8)
            .lines()
            .filter { it.isNotEmpty() }
            .map { Json.parseToJsonElement(it).jsonObject }
    }

    private fun List<JsonObject>.answerTo(id: Int) = single { it["id"] == JsonPrimitive(id) }

    @Test
    fun answersTheHandshakeAndListsToolsWithTheirEffects() {
        val out =
            serve(
                """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18"}}""",
                """{"jsonrpc":"2.0","method":"notifications/initialized"}""",
                """{"jsonrpc":"2.0","id":2,"method":"tools/list"}""",
            )

        assertEquals(2, out.size, "a notification has no answer: $out")
        assertEquals(
            "how to",
            out
                .answerTo(1)["result"]!!
                .jsonObject["instructions"]!!
                .jsonPrimitive.content,
        )
        val tools =
            out
                .answerTo(2)["result"]!!
                .jsonObject["tools"]!!
                .jsonArray
                .map { it.jsonObject }
        assertEquals("""{"readOnlyHint":true,"destructiveHint":false}""", tools[0]["annotations"].toString())
        assertEquals("""{"readOnlyHint":false,"destructiveHint":true}""", tools[1]["annotations"].toString())
        assertFalse("annotations" in tools[2])
    }

    @Test
    fun answersToUsAndNullIdsGetNothing() {
        assertEquals(emptyList(), serve("""{"jsonrpc":"2.0","id":7,"result":{}}""", """{"jsonrpc":"2.0","id":null,"method":"ping"}""", ""))
    }

    @Test
    fun brokenMessagesGetAnErrorWithoutAnId() {
        val out = serve("not json", "[1]", """{"jsonrpc":"2.0","id":3,"method":"ping"}""")

        assertEquals(listOf("-32700", "-32600"), out.filter { it["id"] == JsonNull }.map { it["error"]!!.jsonObject["code"]!!.jsonPrimitive.content })
        assertTrue("result" in out.answerTo(3), "and the next message is served")
    }

    @Test
    fun aSlowCallHoldsNothingBack() {
        // `slow` ends only once the call after it was answered.
        val gate: suspend (String, JsonObject) -> String? = { tool, _ -> null.also { if (tool.endsWith("post")) pinged.complete(Unit) } }
        val output = ByteArrayOutputStream()
        val input = listOf("slow", "post").mapIndexed { i, tool -> """{"jsonrpc":"2.0","id":$i,"method":"tools/call","params":{"name":"$tool"}}""" }.joinToString("\n")
        runBlocking { withTimeout(10_000) { McpStdioServer(server, input.byteInputStream(), output, gate).run() } }

        assertEquals(
            2,
            output
                .toString(Charsets.UTF_8)
                .trim()
                .lines()
                .size,
        )
    }

    @Test
    fun aCallThatBreaksSaysNothingOfWhatItHeld() {
        val out = serve("""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"breaks"}}""")

        assertEquals(
            "-32603",
            out
                .single()["error"]!!
                .jsonObject["code"]!!
                .jsonPrimitive.content,
        )
        assertFalse("private" in out.single().toString())
    }

    @Test
    fun aCancelledCallIsNotAnswered() {
        val out =
            serve(
                """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"slow"}}""",
                """{"jsonrpc":"2.0","id":2,"method":"ping"}""",
                """{"jsonrpc":"2.0","method":"notifications/cancelled","params":{"requestId":1}}""",
            )

        assertEquals(listOf(JsonPrimitive(2)), out.map { it["id"] })
    }

    @Test
    fun callsStillRunningWhenTheClientIsGoneAreStopped() {
        // Nothing ever completes `slow` here, and the two calls share an id.
        val slow = """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"slow"}}"""
        val output = ByteArrayOutputStream()
        runBlocking { withTimeout(10_000) { McpStdioServer(server, "$slow\n$slow".byteInputStream(), output, graceMs = 100).run() } }

        assertEquals("", output.toString(Charsets.UTF_8))
    }
}
