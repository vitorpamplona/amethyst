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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.agents.HostTool
import com.vitorpamplona.agents.HostToolResult
import com.vitorpamplona.agents.HostToolServer
import com.vitorpamplona.agents.ToolEffect
import com.vitorpamplona.amethyst.commons.claudecode.AssistantToolSpec
import com.vitorpamplona.amethyst.commons.claudecode.AssistantTools
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.UserInput
import kotlinx.serialization.json.JsonObject

/** How much of the app's tools `amy mcp --app` hands the agent: each tier holds the ones before it. */
internal enum class AppToolTier {
    /** What the assistant runs without asking: public reads and the user's own lists and settings. */
    READ,

    /** Also what only the user may see: messages, drafts, private list entries, decrypted text. */
    PRIVATE,

    /** Also every tool that signs, publishes, pays or changes the account. */
    ALL,
}

/**
 * The tools of `amy mcp --app`: the Amethyst assistant's own tool servers ([parts]), bound to amy's
 * account, beside the nak-style [base] ones, as one MCP server. A tool keeps its own name, so the
 * names must not repeat. Which tools are listed and answer comes from [tier], by what the
 * assistant's [AssistantToolSpec]s say of each one; a tool the specs don't know is held to [AppToolTier.ALL].
 */
internal class AppMcpTools(
    private val base: HostToolServer,
    parts: List<HostToolServer>,
    private val tier: AppToolTier,
    specs: List<AssistantToolSpec> = AssistantTools.ALL,
) : HostToolServer {
    override val name = base.name

    private val specsByServer = specs.associateBy { it.name }

    /** Each tool the agent may call, to the server that runs it. */
    private val routes: Map<String, HostToolServer>

    override val tools: List<HostTool>

    init {
        val routed = LinkedHashMap<String, HostToolServer>()
        val listed = ArrayList<HostTool>()
        base.tools.forEach { tool ->
            routed[tool.name] = base
            listed += tool
        }
        parts.forEach { server ->
            server.tools.forEach { tool ->
                val level = tierOf(server.name, tool.name)
                if (level <= tier) {
                    val clash = routed.put(tool.name, server)
                    check(clash == null) { "${server.name} and ${clash?.name} both have a tool named ${tool.name}" }
                    listed += tool.copy(effect = if (level == AppToolTier.ALL) ToolEffect.WRITES else ToolEffect.READS)
                }
            }
        }
        routes = routed
        tools = listed
    }

    /** The tier that first lists [tool] of the server [server]. */
    private fun tierOf(
        server: String,
        tool: String,
    ): AppToolTier {
        val spec = specsByServer[server] ?: return AppToolTier.ALL
        return when (tool) {
            in spec.readOnly -> AppToolTier.READ
            in spec.privateReads -> AppToolTier.PRIVATE
            else -> AppToolTier.ALL
        }
    }

    private val servedNames = parts.map { it.name }.toSet()

    override val instructions: String =
        listOfNotNull(
            base.instructions,
            "The other tools are the Amethyst app's, acting as the user's own account (" + (if (tier == AppToolTier.ALL) "they can post, pay and change it" else "this server only reads") +
                "). Where their notes say a call is approved on a card, your client asks the user instead; " +
                "nothing here opens a screen. " + tierNote(),
            specs.filter { it.name in servedNames }.joinToString(" ") { it.brief }.takeIf { it.isNotBlank() },
        ).joinToString("\n\n")

    private fun tierNote() =
        when (tier) {
            AppToolTier.READ -> "Private reads (messages, drafts, decrypting) need --allow-private, and acting needs --allow-publish."
            AppToolTier.PRIVATE -> "Acting (posting, paying, changing the account) needs --allow-publish."
            AppToolTier.ALL -> "Show the user exactly what a call will post, send or pay before making it."
        }

    override fun alwaysAsks(tool: String) = routes[tool]?.alwaysAsks(tool) ?: false

    override fun describe(
        tool: String,
        arguments: JsonObject,
    ) = routes[tool]?.describe(tool, arguments)

    override suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult {
        val server = routes[tool] ?: return HostToolResult("No tool named $tool", isError = true)
        if (server === base) return base.call(tool, arguments)
        // As the nak-style tools: whatever a call takes may reach a relay or a server, which logs it.
        if (UserInput.holdsPrivateKey(arguments.toString())) return HostToolResult("an argument holds a private key: nothing was done. Keep the key out of what you pass on", isError = true)
        return server.call(tool, arguments)
    }
}
