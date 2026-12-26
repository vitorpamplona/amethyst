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
package com.vitorpamplona.amethyst.commons.assistant

import com.vitorpamplona.agents.AgentBackend
import com.vitorpamplona.agents.AgentFile
import com.vitorpamplona.agents.HostToolServer
import com.vitorpamplona.amethyst.commons.claudecode.AccountToolServer
import com.vitorpamplona.amethyst.commons.claudecode.AssistantTools
import com.vitorpamplona.amethyst.commons.claudecode.BoundToolServer
import com.vitorpamplona.amethyst.commons.claudecode.OnlineAgentBackend
import com.vitorpamplona.amethyst.commons.claudecode.OnlineSessionStore
import com.vitorpamplona.amethyst.commons.claudecode.RelaySessions
import com.vitorpamplona.amethyst.commons.claudecode.ScreenToolServer
import com.vitorpamplona.amethyst.commons.claudecode.SettingsToolServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okio.Path

/**
 * The assistant of one app process: its tools, bound to whichever screen shows it now ([bind]); the
 * agents that can run it, best first ([pick]); and its one conversation ([chat]).
 *
 * [agents] are the platform's agent programs (the desktop's Claude Code and Codex), tried in order;
 * the user's own AI key ([online]) comes after them, and is all a phone has.
 */
class AssistantRuntime(
    /** Where the conversation runs and is saved: a folder of its own, so a session saved there is the assistant's. */
    val folder: AgentFile,
    /** Where the key backend saves its conversations. */
    sessionsDir: Path,
    private val agents: List<AgentBackend> = emptyList(),
    /** Whether this platform binds the screen tools ([ScreenToolServer]). */
    private val hasScreenTools: Boolean = false,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    val online = OnlineAgentBackend(OnlineSessionStore(sessionsDir))

    /** Whether this platform has agent programs to try before the key (the desktop). */
    val hasAgentPrograms: Boolean get() = agents.isNotEmpty()

    private val settingsTools = BoundToolServer(SettingsToolServer.NAME, SettingsToolServer.TOOLS)
    private val accountTools = BoundToolServer(AccountToolServer.NAME, AccountToolServer.TOOLS, AccountToolServer.ALWAYS_ASK)
    private val screenTools = BoundToolServer(ScreenToolServer.NAME, ScreenToolServer.TOOLS, ScreenToolServer.ALWAYS_ASK)
    private val extraTools = AssistantTools.SPECS.map { BoundToolServer(it.name, it.tools, it.alwaysAsk) }

    private val tools: List<HostToolServer> =
        listOf(settingsTools, accountTools) + (if (hasScreenTools) listOf(screenTools) else emptyList()) + extraTools

    /** The agent that runs the next turn: the first program installed that takes the app's tools, else the key, else none. */
    fun pick(): AgentBackend? =
        agents.firstOrNull { it.capabilities.hostTools && it.executable() != null }
            ?: online.takeIf { it.isAvailable() }

    /**
     * The assistant's raw relay sockets and its watches of the app's own traffic. They belong to the
     * app, not to the screen: a phone shows one screen at a time, and the user has to leave the
     * assistant to reproduce what it watches. They end with the conversation ([AssistantChat.startOver]),
     * on a change of account ([bind]), when the user stops them, or idle ([com.vitorpamplona.amethyst.commons.claudecode.RelayWatches.sweep]).
     */
    val relaySessions = RelaySessions().also { sessions -> scope.launch { sessions.watches.sweepWhileWatching() } }

    private var boundAccount: String? = null

    private val _showing = MutableStateFlow(0)

    /** How many assistant surfaces (the screen, the dock panel) are on screen now. */
    val showing: StateFlow<Int> = _showing.asStateFlow()

    /** Counts an assistant surface on screen until [hidden]: what's watched shows elsewhere only while none is. */
    fun shown() = _showing.update { it + 1 }

    fun hidden() = _showing.update { (it - 1).coerceAtLeast(0) }

    /** The message being written, kept while the composer is off screen. */
    val draft = AssistantDraft()

    val chat =
        AssistantChat(
            folder = folder,
            agent = ::pick,
            tools = tools,
            preApproved = preApproved(),
            instructions = instructions(hasScreenTools),
            scope = scope,
            notesOf = { tool, result -> (accountTools.target as? AccountToolServer)?.notesIn(tool, result).orEmpty() },
            onStartOver = relaySessions::closeAll,
        )

    /** Points the tools at the account and navigation of the screen showing the assistant now. */
    fun bind(
        settings: SettingsToolServer,
        account: AccountToolServer,
        access: OnlineAgentBackend.Access,
        extra: List<HostToolServer>,
        screen: ScreenToolServer? = null,
        /** The account the tools act for (its public key): the relay sessions and watches of another one end. */
        accountKey: String? = null,
    ) {
        if (accountKey != null) useAccount(accountKey)
        settingsTools.target = settings
        accountTools.target = account
        screenTools.target = screen
        extra.forEach { server -> extraTools.firstOrNull { it.name == server.name }?.target = server }
        online.access = access
    }

    /** The tools now act for [accountKey]: what the assistant opened for another account ends. */
    fun useAccount(accountKey: String) {
        if (boundAccount != null && boundAccount != accountKey) relaySessions.closeAll()
        boundAccount = accountKey
    }

    private fun preApproved(): List<String> =
        listOf(SettingsToolServer.SEARCH, SettingsToolServer.GET, SettingsToolServer.OPEN).map(settingsTools::qualifiedName) +
            AccountToolServer.READ_ONLY_TOOLS.map(accountTools::qualifiedName) +
            (if (hasScreenTools) ScreenToolServer.READ_ONLY_TOOLS.map(screenTools::qualifiedName) else emptyList()) +
            AssistantTools.SPECS.flatMap { spec -> spec.readOnly.map(spec::qualifiedName) }

    companion object {
        /** The assistant's instructions; without the screen tools, it asks the user what they see instead. */
        fun instructions(hasScreenTools: Boolean): String =
            if (hasScreenTools) {
                AssistantTools.SYSTEM_PROMPT
            } else {
                AssistantTools.SYSTEM_PROMPT + " This device has no what_is_on_screen or screenshot tools: when the user means what " +
                    "they are looking at, ask them which note, person or screen they mean."
            }
    }
}
