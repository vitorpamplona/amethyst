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

/**
 * One of the assistant's tool servers as a chat knows it before any screen binds it: its name, its
 * tools, which of them only read (they run without asking) and which ask every time (they act as
 * the user in public, send messages or spend money). [brief] is what the assistant's instructions
 * say about them. A session resumed later finds what it was started with, so these are fixed.
 */
class AssistantToolSpec(
    val name: String,
    val tools: List<HostTool>,
    val readOnly: List<String>,
    val alwaysAsk: Set<String> = emptySet(),
    val brief: String,
    /**
     * The tools of [alwaysAsk] that change nothing but show what only the user may see: messages,
     * drafts, private list entries, decrypted text. `amy mcp` serves them apart from the tools that act.
     */
    val privateReads: Set<String> = emptySet(),
) {
    fun qualifiedName(tool: String) = "mcp__${name}__$tool"
}

/**
 * The assistant's tool servers beyond settings, the account basics and the screen: navigation,
 * social actions, messages, publishing, reading, the account's configuration, and raw relays and
 * Blossom servers. Each is bound to
 * the screen that shows the assistant, like the others ([ClaudeCodeService.bindAssistant]).
 */
object AssistantTools {
    val SPECS: List<AssistantToolSpec> =
        listOf(
            NavigationToolServer.SPEC,
            SocialToolServer.SPEC,
            ActivitiesToolServer.SPEC,
            ConfigToolServer.SPEC,
            PostingToolServer.SPEC,
            WalletToolServer.SPEC,
            ObserverToolServer.SPEC,
            MessagesToolServer.SPEC,
            ReadingToolServer.SPEC,
            RelayToolServer.SPEC,
            BlossomToolServer.SPEC,
            ServerToolServer.SPEC,
            SourceToolServer.SPEC,
            TranslationToolServer.SPEC,
        )

    /**
     * The tool servers every assistant session has besides [SPECS]: settings, the account basics
     * and the screen. Their briefs are in [SettingsToolServer.SYSTEM_PROMPT].
     */
    val CORE: List<AssistantToolSpec> =
        listOf(
            AssistantToolSpec(SettingsToolServer.NAME, SettingsToolServer.TOOLS, readOnly = listOf(SettingsToolServer.SEARCH, SettingsToolServer.GET, SettingsToolServer.OPEN), brief = ""),
            AssistantToolSpec(AccountToolServer.NAME, AccountToolServer.TOOLS, AccountToolServer.READ_ONLY_TOOLS, AccountToolServer.ALWAYS_ASK, brief = ""),
            AssistantToolSpec(ScreenToolServer.NAME, ScreenToolServer.TOOLS, ScreenToolServer.READ_ONLY_TOOLS, brief = ""),
        )

    /** Every tool the assistant has, server by server: what Android's App Functions mirror. */
    val ALL: List<AssistantToolSpec> get() = CORE + SPECS

    /** Whether [toolName] (`mcp__server__tool`) belongs to one of [SPECS]. */
    fun isAssistantTool(toolName: String): Boolean = SPECS.any { toolName.startsWith("mcp__${it.name}__") }

    /** The assistant's instructions: what it is for, then what each extra server does. */
    val SYSTEM_PROMPT: String
        get() = SettingsToolServer.SYSTEM_PROMPT + SPECS.joinToString("") { " " + it.brief }
}
