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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.agents.HostTool
import com.vitorpamplona.amethyst.commons.assistant.AssistantRuntime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assume.assumeTrue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Does the assistant reach for the right tool? Each [cases] request goes to a model with the
 * assistant's own instructions and every tool it has, and the first tool the model calls must be
 * one the case expects. It catches a tool description reworded so that requests go elsewhere
 * (`read_recent_messages` against `read_conversation` against `search_messages`).
 *
 * The live run talks to a real model, so it runs only when asked, with an OpenAI-compatible endpoint:
 *
 *     AMETHYST_TOOL_EVAL_URL=https://openrouter.ai/api/v1 AMETHYST_TOOL_EVAL_KEY=sk-… \
 *     AMETHYST_TOOL_EVAL_MODEL=anthropic/claude-sonnet-5.5 \
 *     ./gradlew :assistant:jvmTest --tests "*ToolChoiceEvalTest*"
 *
 * Without them it only checks the table: every tool it names exists.
 */
class ToolChoiceEvalTest {
    private class Case(
        val request: String,
        vararg val tools: String,
    )

    private val npub = "npub1rzczts6texc03jdd3vxxxnwmmmyqdqhw4u7eq73fuyulpdfea82sk606t5"
    private val note = "note1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqsxqxsk0"

    private val cases =
        listOf(
            Case("Show me my latest DMs", MessagesToolServer.READ_RECENT, MessagesToolServer.LIST),
            Case("What did $npub say to me in private this week?", MessagesToolServer.READ_RECENT, MessagesToolServer.READ),
            Case("Find the DM where someone sent me their wallet address", MessagesToolServer.SEARCH),
            Case("Send $npub a private message: see you at noon", MessagesToolServer.SEND),
            Case("What did I miss today?", AccountToolServer.CATCH_UP),
            Case("Any new notifications?", AccountToolServer.READ_NOTIFICATIONS, AccountToolServer.CATCH_UP),
            Case("What's happening in my home feed?", AccountToolServer.READ_FEED, ReadingToolServer.READ_FEED),
            Case("Follow $npub", SocialToolServer.FOLLOW),
            Case("Mute $npub, they keep spamming me", SocialToolServer.MUTE),
            Case("Like $note", SocialToolServer.REACT),
            Case("Bookmark $note", SocialToolServer.BOOKMARK),
            Case("Zap $note 21 sats", AccountToolServer.ZAP),
            Case("Post: gm nostr", AccountToolServer.POST),
            Case("Who is $npub?", AccountToolServer.READ_PROFILE),
            Case("Find people named Jack", AccountToolServer.SEARCH_PEOPLE),
            Case("Search notes about bitcoin conferences", AccountToolServer.SEARCH_NOTES),
            Case("Create an event: Nostr meetup next Friday at 7pm in Lisbon", ActivitiesToolServer.CREATE_EVENT),
            Case("Which badges have I been awarded?", ActivitiesToolServer.READ_BADGES),
            Case("Encrypt this for $npub: the door code is 1234", RelayToolServer.ENCRYPT),
            Case("Make the text bigger", SettingsToolServer.SEARCH, SettingsToolServer.CHANGE),
        )

    /** Every tool the assistant has, as it is called (`mcp__amethyst-social__follow_person`), and its definition. */
    private fun allTools(): List<Pair<String, HostTool>> =
        (
            listOf(SettingsToolServer.NAME to SettingsToolServer.TOOLS, AccountToolServer.NAME to AccountToolServer.TOOLS, ScreenToolServer.NAME to ScreenToolServer.TOOLS) +
                AssistantTools.SPECS.map { it.name to it.tools }
        ).flatMap { (server, tools) -> tools.map { "mcp__${server}__${it.name}" to it } }

    @Test
    fun everyExpectedToolExists() {
        val names = allTools().map { it.first.substringAfterLast("__") }.toSet()
        val missing = cases.flatMap { it.tools.toList() }.filter { it !in names }
        assertTrue(missing.isEmpty(), "The eval expects tools the assistant doesn't have: $missing")
    }

    @Test
    fun theModelPicksTheRightTool() {
        val url = System.getenv("AMETHYST_TOOL_EVAL_URL")
        val key = System.getenv("AMETHYST_TOOL_EVAL_KEY")
        val model = System.getenv("AMETHYST_TOOL_EVAL_MODEL")
        assumeTrue("Set AMETHYST_TOOL_EVAL_URL, _KEY and _MODEL to run the live eval", !url.isNullOrBlank() && !key.isNullOrBlank() && !model.isNullOrBlank())
        val http = OkHttpClient.Builder().readTimeout(120, TimeUnit.SECONDS).build()
        val tools = allTools()
        val misses = ArrayList<String>()
        cases.forEach { case ->
            val body =
                buildJsonObject {
                    put("model", model)
                    put("max_tokens", 1024)
                    putJsonArray("messages") {
                        addJsonObject {
                            put("role", "system")
                            put("content", AssistantRuntime.instructions(hasScreenTools = true))
                        }
                        addJsonObject {
                            put("role", "user")
                            put("content", case.request)
                        }
                    }
                    putJsonArray("tools") {
                        tools.forEach { (name, tool) ->
                            addJsonObject {
                                put("type", "function")
                                putJsonObject("function") {
                                    put("name", name)
                                    put("description", tool.description)
                                    put("parameters", tool.inputSchema)
                                }
                            }
                        }
                    }
                }
            val request =
                Request
                    .Builder()
                    .url(url!!.trimEnd('/') + "/chat/completions")
                    .header("Authorization", "Bearer $key")
                    .post(body.toString().toRequestBody("application/json".toMediaType()))
                    .build()
            val answer = http.newCall(request).execute().use { it.body.string() }
            val message = ((Json.parseToJsonElement(answer).jsonObject["choices"] as? JsonArray)?.firstOrNull() as? JsonObject)?.get("message") as? JsonObject
            val called =
                ((message?.get("tool_calls") as? JsonArray)?.firstOrNull() as? JsonObject)
                    ?.let { (it["function"] as? JsonObject)?.get("name") as? JsonPrimitive }
                    ?.content
                    ?.substringAfterLast("__")
            if (called !in case.tools) misses.add("“${case.request}”: called ${called ?: "no tool"}, expected ${case.tools.joinToString(" or ")}")
        }
        val right = cases.size - misses.size
        println("Tool choice: $right of ${cases.size} right" + misses.joinToString("") { "\n  miss: $it" })
        if (right * 100 < cases.size * PASS_PERCENT) fail("Only $right of ${cases.size} requests reached the right tool:\n" + misses.joinToString("\n"))
    }

    companion object {
        /** The share of requests that must reach the right tool. */
        private const val PASS_PERCENT = 85
    }
}
