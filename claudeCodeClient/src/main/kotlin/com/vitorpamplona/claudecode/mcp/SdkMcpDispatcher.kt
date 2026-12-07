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
package com.vitorpamplona.claudecode.mcp

import com.vitorpamplona.agents.HostToolServer
import com.vitorpamplona.agents.McpDispatcher
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Answers the JSON-RPC messages Claude Code sends an [HostToolServer]. */
object SdkMcpDispatcher {
    /**
     * The JSON-RPC response to [message], or the acknowledgement Claude Code expects for a
     * notification (a message without an id), which has no response of its own.
     */
    suspend fun handle(
        server: HostToolServer,
        message: JsonObject,
    ): JsonObject = McpDispatcher.handle(server, message)

    /** The `--mcp-config` entry that declares [servers] as living in the host. */
    fun mcpConfig(servers: List<HostToolServer>): String =
        buildJsonObject {
            put(
                "mcpServers",
                buildJsonObject {
                    servers.forEach { server ->
                        put(
                            server.name,
                            buildJsonObject {
                                put("type", "sdk")
                                put("name", server.name)
                            },
                        )
                    }
                },
            )
        }.toString()

    /** [servers]' names, for the `initialize` request's `sdkMcpServers`. */
    fun names(servers: List<HostToolServer>): JsonArray = JsonArray(servers.map { JsonPrimitive(it.name) })
}
