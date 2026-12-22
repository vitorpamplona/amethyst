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

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip19Bech32.decodeEventIdAsHexOrNull

/**
 * The tool calls whose result the assistant's chat draws as the app's own message bubbles, and the
 * messages each one names, so the user sees what was read the way the Messages screen shows it.
 * Shared by every chat that shows the assistant: they draw, this decides.
 */
object MessageCards {
    private val TOOLS = setOf(MessagesToolServer.READ, MessagesToolServer.READ_RECENT)
    private val PREFIX = "mcp__${MessagesToolServer.NAME}__"

    /** Whether [tool] reads messages: its bare name, or as Claude Code calls it (`mcp__amethyst-messages__…`). */
    fun shows(tool: String): Boolean = (if (tool.startsWith(PREFIX)) tool.removePrefix(PREFIX) else tool) in TOOLS

    /**
     * The ids of the messages in a messages read's [result], in its order: each message's entry
     * starts a line with its `note1…` id. Empty for anything else (an error, "No messages…").
     */
    fun idsOf(result: String): List<HexKey> =
        result
            .lineSequence()
            .filter { it.startsWith("note1") }
            .mapNotNull { line -> decodeEventIdAsHexOrNull(line.substringBefore(' ')) }
            .distinct()
            .toList()
}
