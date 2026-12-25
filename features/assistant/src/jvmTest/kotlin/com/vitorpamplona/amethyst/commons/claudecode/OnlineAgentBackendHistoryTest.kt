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

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

/** [answered]: every tool call in a history sent back to the model has its result. */
class OnlineAgentBackendHistoryTest {
    private val postCall =
        """{"choices":[{"message":{"role":"assistant","content":"I'll post it.","tool_calls":[{"id":"c1","type":"function","function":{"name":"mcp__amethyst-account__post_note","arguments":"{\"text\":\"gm\"}"}}]}}]}"""
    private val done = """{"choices":[{"message":{"role":"assistant","content":"Done."}}]}"""

    @Test
    fun answeredLeavesACompleteHistoryAlone() {
        val history =
            listOf(postCall, done).map { (Json.parseToJsonElement(it).jsonObject["choices"] as JsonArray)[0].jsonObject["message"]!!.jsonObject }
        val withResult =
            listOf(
                history[0],
                JsonObject(mapOf("role" to JsonPrimitive("tool"), "tool_call_id" to JsonPrimitive("c1"), "content" to JsonPrimitive("ok"))),
                history[1],
            )
        assertEquals(withResult, answered(withResult))
        // Without its result, the call gets one right after it.
        val fixed = answered(listOf(history[0], history[1]))
        assertEquals(3, fixed.size)
        assertEquals("c1", (fixed[1]["tool_call_id"] as JsonPrimitive).content)
    }
}
