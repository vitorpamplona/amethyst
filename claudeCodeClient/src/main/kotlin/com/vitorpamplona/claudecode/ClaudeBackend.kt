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
package com.vitorpamplona.claudecode

import com.vitorpamplona.agents.AgentBackend
import com.vitorpamplona.agents.AgentCapabilities
import com.vitorpamplona.agents.AgentConnection
import com.vitorpamplona.agents.AgentEvent
import com.vitorpamplona.agents.AgentLiveSession
import com.vitorpamplona.agents.AgentSessionInfo
import com.vitorpamplona.agents.AgentStartOptions
import com.vitorpamplona.agents.ContentBlock
import com.vitorpamplona.agents.PermissionMode
import com.vitorpamplona.agents.PlanUsage
import com.vitorpamplona.agents.TranscriptEntry
import com.vitorpamplona.claudecode.process.ClaudeCodeLauncher
import com.vitorpamplona.claudecode.process.ClaudeCodeOptions
import com.vitorpamplona.claudecode.process.ClaudeCodeStarter
import com.vitorpamplona.claudecode.process.ClaudeExecutable
import com.vitorpamplona.claudecode.protocol.ClaudePlanUsage
import com.vitorpamplona.claudecode.protocol.ClaudeQuestions
import com.vitorpamplona.claudecode.session.ClaudeSessionInfo
import com.vitorpamplona.claudecode.session.ClaudeSessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException

/** Claude Code as an [AgentBackend]: the user's `claude`, its saved sessions, and how to start it. */
class ClaudeBackend(
    val store: ClaudeSessionStore = ClaudeSessionStore(),
    private val launcher: ClaudeCodeStarter = ClaudeCodeLauncher(),
    private val findExecutable: () -> File? = { ClaudeExecutable.find() },
) : AgentBackend {
    override val id = ID
    override val displayName = "Claude Code"
    override val shortName = "Claude"

    override val capabilities =
        AgentCapabilities(
            slashCommands = true,
            editFromMessage = true,
            subagents = true,
            hostTools = true,
            modes = listOf(PermissionMode.DEFAULT, PermissionMode.ACCEPT_EDITS, PermissionMode.PLAN, PermissionMode.AUTO),
            liveSessions = true,
            quickModel = "haiku",
        )

    override fun executable(): File? = findExecutable()

    override suspend fun start(
        options: AgentStartOptions,
        scope: CoroutineScope,
    ): AgentConnection = launcher.start(claudeOptions(options), scope)

    override fun listSessions(cwd: String?) = store.listSessions(cwd).map { it.toAgent() }

    override fun session(sessionId: String) = store.session(sessionId)?.toAgent()

    override fun transcript(sessionId: String): List<TranscriptEntry> = store.transcript(sessionId)

    override fun subagentTranscripts(sessionId: String) = store.subagentTranscripts(sessionId)

    override fun rename(
        sessionId: String,
        title: String,
    ) = store.rename(sessionId, title)

    override fun delete(sessionId: String) = store.delete(sessionId)

    override fun liveSessions(): Map<String, AgentLiveSession> =
        store.liveSessions().mapValues { (_, live) ->
            AgentLiveSession(live.sessionId, live.pid, live.cwd, live.status, live.kind, live.name)
        }

    /**
     * Runs `/usage` in a session that is never saved: a local command, answered without asking the
     * model, so it spends nothing. Its text is for people; [ClaudePlanUsage.fromUsageText] reads it.
     */
    override suspend fun planUsage(): PlanUsage? {
        if (executable() == null) return null
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val text =
                withTimeoutOrNull(USAGE_TIMEOUT_MS) {
                    val connection = start(AgentStartOptions(cwd = File(System.getProperty("user.home")), persist = false), scope)
                    try {
                        connection.send(USAGE_COMMAND)
                        when (val answer = connection.events.first { it is AgentEvent.Reply || it is AgentEvent.TurnEnded }) {
                            is AgentEvent.Reply -> answer.content.filterIsInstance<ContentBlock.Text>().joinToString("\n") { it.text }
                            is AgentEvent.TurnEnded -> answer.failure?.let { throw IOException("/usage failed: $it") }.orEmpty()
                            else -> ""
                        }
                    } finally {
                        connection.kill()
                    }
                } ?: throw IOException("Claude Code didn't answer /usage in ${USAGE_TIMEOUT_MS / 1000} s")
            // Answered, with no plan in it: an API key.
            return ClaudePlanUsage.fromUsageText(text)
        } catch (e: NoSuchElementException) {
            throw IOException("Claude Code ended before it answered /usage", e)
        } finally {
            scope.cancel()
        }
    }

    companion object {
        const val ID = "claude"

        private const val USAGE_COMMAND = "/usage"
        private const val USAGE_TIMEOUT_MS = 30_000L

        /** Makes Claude Code load the CLAUDE.md files of `--add-dir` folders, which it otherwise skips. */
        const val ADDED_DIRS_INSTRUCTIONS = "CLAUDE_CODE_ADDITIONAL_DIRECTORIES_CLAUDE_MD"

        /** The built-in tools a session with [AgentStartOptions.readableFolders] keeps: reading and searching, nothing that writes or runs. */
        val READ_TOOLS = listOf("Read", "Grep", "Glob")

        /**
         * The permission rule that lets Read (and so Grep and Glob) into [folder] and below without
         * asking: an absolute path is written `//path` in Claude Code's rules, a Windows drive `//c/…`.
         */
        internal fun readRule(folder: String): String {
            val path = folder.replace('\\', '/').trimEnd('/')
            val drive = Regex("^([A-Za-z]):/").find(path)
            val absolute = if (drive != null) "/" + drive.groupValues[1].lowercase() + path.substring(2) else path
            return "Read(/$absolute/**)"
        }

        /** The flags for [options]: Claude Code takes them all on its command line. */
        fun claudeOptions(options: AgentStartOptions) =
            ClaudeCodeOptions(
                cwd = options.cwd,
                resumeSessionId = options.resumeSessionId,
                forkSession = options.forkSession,
                resumeSessionAt = options.forkAt,
                model = options.model,
                permissionMode = options.permissionMode,
                addDirs = options.additionalDirectories,
                disallowedTools = options.blockedCommands.map { "Bash($it:*)" },
                commandGuard = options.commandGuard,
                // The full question form: previews, text and number questions, "ask me more".
                // An added folder's CLAUDE.md (and what it imports) loads like the working folder's; its skills load anyway.
                environment =
                    ClaudeQuestions.HOST_ENVIRONMENT +
                        (if (options.additionalDirectories.isNotEmpty()) mapOf(ADDED_DIRS_INSTRUCTIONS to "1") else emptyMap()) +
                        options.environment,
                pathFirst = options.pathFirst,
                container = options.container,
                sdkMcpServers = options.hostTools,
                strictMcpConfig = options.onlyHostTools,
                tools =
                    if (!options.onlyHostTools) {
                        null
                    } else if (options.readableFolders.isEmpty()) {
                        emptyList()
                    } else {
                        READ_TOOLS
                    },
                allowedTools = options.preApprovedTools + options.readableFolders.map { readRule(if (options.container != null) it.path else it.absolutePath) },
                appendSystemPrompt = options.instructions,
                persistSession = options.persist,
            )

        private fun ClaudeSessionInfo.toAgent() = AgentSessionInfo(sessionId, title, customTitle, firstPrompt, lastPrompt, cwd, gitBranch, createdAt, lastModified)
    }
}
