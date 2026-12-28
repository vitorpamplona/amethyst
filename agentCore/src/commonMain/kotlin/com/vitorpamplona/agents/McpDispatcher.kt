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

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The MCP JSON-RPC a [HostToolServer] answers, whatever carries it: Claude Code's in-process SDK
 * channel, or a Streamable HTTP endpoint for an agent without one (Codex, `McpHttpServer`).
 */
object McpDispatcher {
    /**
     * The JSON-RPC response to [message], or the acknowledgement Claude Code expects for a
     * notification (a message without an id), which has no response of its own.
     */
    suspend fun handle(
        server: HostToolServer,
        message: JsonObject,
        /**
         * Asked before a tool runs, by its qualified name: why it may not (the user said no), or
         * null to run it. For an agent that doesn't ask the host about MCP calls itself (Codex).
         */
        gate: (suspend (tool: String, arguments: JsonObject) -> String?)? = null,
    ): JsonObject {
        val id = message["id"]
        if (id == null) return ack()
        val method = (message["method"] as? JsonPrimitive)?.content
        val params = message["params"] as? JsonObject ?: JsonObject(emptyMap())
        return when (method) {
            "initialize" -> {
                result(id) {
                    // Speak whichever version the client asked for: this server's needs are the basics.
                    put("protocolVersion", params["protocolVersion"] ?: JsonPrimitive(DEFAULT_PROTOCOL))
                    put("capabilities", buildJsonObject { put("tools", buildJsonObject {}) })
                    put(
                        "serverInfo",
                        buildJsonObject {
                            put("name", server.name)
                            put("version", server.version)
                        },
                    )
                    server.instructions?.let { put("instructions", it) }
                }
            }

            "tools/list" -> {
                result(id) {
                    put(
                        "tools",
                        buildJsonArray {
                            server.tools.forEach { tool ->
                                add(
                                    buildJsonObject {
                                        put("name", tool.name)
                                        put("description", tool.description)
                                        put("inputSchema", tool.inputSchema)
                                        tool.effect?.let { effect ->
                                            put(
                                                "annotations",
                                                buildJsonObject {
                                                    put("readOnlyHint", effect == ToolEffect.READS)
                                                    put("destructiveHint", effect == ToolEffect.WRITES)
                                                },
                                            )
                                        }
                                    },
                                )
                            }
                        },
                    )
                }
            }

            "tools/call" -> {
                val name = (params["name"] as? JsonPrimitive)?.content
                val arguments = params["arguments"] as? JsonObject ?: JsonObject(emptyMap())
                val outcome =
                    if (name == null || server.tools.none { it.name == name }) {
                        HostToolResult("No tool named $name", isError = true)
                    } else {
                        val refusal = gate?.invoke(server.qualifiedName(name), arguments)
                        if (refusal != null) {
                            HostToolResult(refusal, isError = true)
                        } else {
                            try {
                                server.call(name, arguments)
                            } catch (e: IllegalArgumentException) {
                                HostToolResult(e.message ?: "Invalid arguments", isError = true)
                            }
                        }
                    }
                result(id) {
                    put(
                        "content",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("type", "text")
                                    put("text", outcome.text)
                                },
                            )
                            // MCP's image content: the agent sees the picture, not its bytes as text.
                            outcome.images.forEach { image ->
                                add(
                                    buildJsonObject {
                                        put("type", "image")
                                        put("data", image.base64)
                                        put("mimeType", image.mediaType)
                                    },
                                )
                            }
                        },
                    )
                    if (outcome.isError) put("isError", true)
                }
            }

            "ping" -> {
                result(id) {}
            }

            else -> {
                error(id, -32601, "Method not found: $method")
            }
        }
    }

    private fun ack() =
        buildJsonObject {
            put("jsonrpc", "2.0")
            put("result", buildJsonObject {})
            put("id", 0)
        }

    private fun result(
        id: JsonElement,
        body: JsonObjectBuilder.() -> Unit,
    ) = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id)
        put("result", buildJsonObject(body))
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

    private const val DEFAULT_PROTOCOL = "2025-06-18"
}
