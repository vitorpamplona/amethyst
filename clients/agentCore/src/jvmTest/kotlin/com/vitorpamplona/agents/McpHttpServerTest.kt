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

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The app's tools over Streamable HTTP, as Codex reaches them. */
class McpHttpServerTest {
    private val calls = CopyOnWriteArrayList<String>()

    private val server =
        object : HostToolServer {
            override val name = "amethyst-test"
            override val tools =
                listOf(
                    HostTool("read_thing", "Reads", JsonObject(mapOf("type" to JsonPrimitive("object")))),
                    HostTool("post_thing", "Posts", JsonObject(mapOf("type" to JsonPrimitive("object")))),
                )

            override suspend fun call(
                tool: String,
                arguments: JsonObject,
            ): HostToolResult {
                calls.add(tool)
                return HostToolResult("did $tool")
            }
        }

    private val client = HttpClient.newHttpClient()

    private fun post(
        url: String,
        token: String?,
        body: String,
    ): HttpResponse<String> {
        val request =
            HttpRequest
                .newBuilder(URI(url))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .apply { if (token != null) header("Authorization", "Bearer $token") }
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build()
        return client.send(request, HttpResponse.BodyHandlers.ofString())
    }

    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject

    @Test
    fun answersTheHandshakeListsAndCallsTools() {
        McpHttpServer(listOf(server)).use { mcp ->
            val url = mcp.urlOf(server)
            assertTrue(url.startsWith("http://127.0.0.1:"))

            val init = post(url, mcp.token, """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18"}}""")
            assertEquals(200, init.statusCode())
            assertEquals("2025-06-18", json(init.body())["result"]!!.jsonObject["protocolVersion"]!!.jsonPrimitive.content)

            assertEquals(202, post(url, mcp.token, """{"jsonrpc":"2.0","method":"notifications/initialized"}""").statusCode())

            val list = json(post(url, mcp.token, """{"jsonrpc":"2.0","id":2,"method":"tools/list"}""").body())
            assertEquals(listOf("read_thing", "post_thing"), list["result"]!!.jsonObject["tools"]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content })

            val call = json(post(url, mcp.token, """{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"read_thing","arguments":{}}}""").body())
            assertEquals(
                "did read_thing",
                call["result"]!!
                    .jsonObject["content"]!!
                    .jsonArray[0]
                    .jsonObject["text"]!!
                    .jsonPrimitive.content,
            )
        }
    }

    @Test
    fun refusesWithoutTheToken() {
        McpHttpServer(listOf(server)).use { mcp ->
            assertEquals(401, post(mcp.urlOf(server), null, """{"jsonrpc":"2.0","id":1,"method":"tools/list"}""").statusCode())
            assertEquals(401, post(mcp.urlOf(server), "wrong", """{"jsonrpc":"2.0","id":1,"method":"tools/list"}""").statusCode())
        }
    }

    @Test
    fun theGateDecidesBeforeAToolRuns() {
        val asked = CopyOnWriteArrayList<String>()
        val gate: suspend (String, JsonObject) -> String? = { tool, _ ->
            asked.add(tool)
            if (tool.endsWith("post_thing")) "The user declined this tool call." else null
        }
        McpHttpServer(listOf(server), gate).use { mcp ->
            val url = mcp.urlOf(server)
            val refused = json(post(url, mcp.token, """{"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"post_thing","arguments":{"text":"gm"}}}""").body())
            val result = refused["result"]!!.jsonObject
            assertEquals(true, result["isError"]!!.jsonPrimitive.content.toBoolean())
            assertEquals(
                "The user declined this tool call.",
                result["content"]!!
                    .jsonArray[0]
                    .jsonObject["text"]!!
                    .jsonPrimitive.content,
            )
            assertTrue("post_thing" !in calls, "a refused call never runs")

            post(url, mcp.token, """{"jsonrpc":"2.0","id":5,"method":"tools/call","params":{"name":"read_thing","arguments":{}}}""")
            assertEquals(listOf("mcp__amethyst-test__post_thing", "mcp__amethyst-test__read_thing"), asked.toList())
            assertEquals(listOf("read_thing"), calls.toList())
        }
    }
}
