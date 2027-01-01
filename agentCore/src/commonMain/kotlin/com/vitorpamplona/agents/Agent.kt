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

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import okio.IOException

/** What happens in an agent's session, as the chat shows it. Each agent's client reads its own protocol into these. */
sealed interface AgentEvent {
    /** The session is running: its id (new for a new session or a copy), model and permission mode. */
    data class SessionStarted(
        val sessionId: String,
        val model: String?,
        val permissionMode: PermissionMode?,
    ) : AgentEvent

    /** A finished message from the agent; [contextTokens] is how full the context is after it, when known. */
    data class Reply(
        val content: List<ContentBlock>,
        val contextTokens: Long? = null,
    ) : AgentEvent

    /** Tool results, and notes the agent writes on the user's side ("[Request interrupted by user]"). */
    data class ToolResults(
        val content: List<ContentBlock>,
    ) : AgentEvent

    /** A message from a subagent the call [toolUseId] started; its tool results come the same way. */
    data class Subagent(
        val toolUseId: String,
        val content: List<ContentBlock>,
        val fromAgent: Boolean,
    ) : AgentEvent

    /** A reply being written: a new one starts ([ReplyStarted]) and grows by [ReplyDelta]s until its [Reply]. */
    data object ReplyStarted : AgentEvent

    data class ReplyDelta(
        val text: String,
    ) : AgentEvent

    /** The agent asks whether a tool call may run. */
    data class ApprovalRequested(
        val request: PermissionRequest,
    ) : AgentEvent

    /** The agent no longer needs the answer to [requestId]. */
    data class ApprovalWithdrawn(
        val requestId: String,
    ) : AgentEvent

    /** What the agent says it is doing now ("Writing hello.txt"). */
    data class Activity(
        val text: String,
    ) : AgentEvent

    /** How full the context is: [tokens] of [window], when the agent says. */
    data class ContextUsage(
        val tokens: Long?,
        val window: Long?,
    ) : AgentEvent

    /**
     * How much of the account's plan is used, as the agent reported it with this turn. Often only
     * the windows the request counted against: merge it into what was known ([PlanUsage.mergedWith]).
     */
    data class PlanUsageUpdated(
        val usage: PlanUsage,
    ) : AgentEvent

    /**
     * Everything the agent runs in the background now, whole each time: subagents, shells, and what
     * those started in turn. It outlives the turn: the agent can end its turn and wait on these, and
     * an empty list says the last one is done.
     */
    data class BackgroundTasks(
        val tasks: List<BackgroundTask>,
    ) : AgentEvent

    /** A subagent started by [toolUseId] runs in the background, or stopped. */
    data class SubagentRunning(
        val toolUseId: String,
        val running: Boolean,
    ) : AgentEvent

    /**
     * The plan the agent keeps for itself, whole each time: [steps] replace the last ones. For an
     * agent that reports its plan apart from its tool calls (Codex's `turn/plan/updated`).
     */
    data class PlanUpdated(
        val steps: List<PlanStep>,
    ) : AgentEvent

    /** The turn is over. [failure] says why one that failed did; [interrupted] when the user stopped it. */
    data class TurnEnded(
        val interrupted: Boolean,
        val failure: String?,
        val costUsd: Double? = null,
        val contextWindow: Long? = null,
    ) : AgentEvent
}

/** The agent's program isn't on this computer. */
open class AgentNotInstalledException(
    message: String,
) : IOException(message)

/** One running agent process, for one session. */
interface AgentConnection {
    /** Everything the session does, in order; completes when the process ends. */
    val events: Flow<AgentEvent>

    /** False once the process ended. */
    val isRunning: Boolean

    /** The commands and models the agent offered when it started. */
    val info: AgentInfo?

    /** Starts a turn with [text] and [images], or queues it if a turn is running. */
    suspend fun send(
        text: String,
        images: List<ImageInput> = emptyList(),
    )

    suspend fun respond(
        request: PermissionRequest,
        decision: PermissionDecision,
    )

    /** Stops the running turn; the process stays up for the next message. */
    suspend fun interrupt()

    suspend fun setPermissionMode(mode: PermissionMode)

    /** [model]: a [ModelChoice.value], or null for the agent's default. */
    suspend fun setModel(model: String?)

    /** Names the session; false when the agent couldn't. */
    suspend fun rename(title: String): Boolean

    /** Ends the process after the running turn, and gives its exit code. */
    suspend fun close(): Int?

    /** Ends the process now. */
    fun kill()

    /** The end of what the process wrote on stderr, for an error message. */
    fun stderrTail(): String
}

/** Puts [dirs] first on this environment's PATH, keeping the rest in order without repeats. */
fun MutableMap<String, String>.putPathFirst(dirs: List<AgentFile>) {
    if (dirs.isEmpty()) return
    val key = keys.firstOrNull { it.equals("PATH", ignoreCase = true) } ?: "PATH"
    val first = dirs.map { it.filePath }
    val rest = this[key].orEmpty().split(pathListSeparator).filter { it.isNotBlank() && it !in first }
    this[key] = (first.distinct() + rest).joinToString(pathListSeparator)
}

/**
 * Checks a shell command an agent is about to run. A pure function of the command line, called
 * on the agent's I/O thread: it must not block.
 */
fun interface CommandGuard {
    /** Why [command] may not run, told to the agent; null to let it go on to the usual permission checks. */
    fun refusal(command: String): String?
}

/** How to start an agent for a chat. Each backend maps these to its own flags or requests. */
data class AgentStartOptions(
    val cwd: AgentFile,
    val resumeSessionId: String? = null,
    /** With [resumeSessionId]: go on in a new session that starts as a copy of that one. */
    val forkSession: Boolean = false,
    /** With [forkSession]: the copy keeps the history only up to and including this message. */
    val forkAt: String? = null,
    val model: String? = null,
    val permissionMode: PermissionMode = PermissionMode.DEFAULT,
    /** Extra environment for the process and the commands it runs. */
    val environment: Map<String, String> = emptyMap(),
    /** Folders put first on the PATH of the process and the commands it runs, ahead of [environment]'s. */
    val pathFirst: List<AgentFile> = emptyList(),
    /**
     * Run inside this container instead of on this machine: [cwd] and the other folders are the
     * container's paths, the agent is the one installed in its image, and [pathFirst] is ignored.
     */
    val container: ContainerExec? = null,
    /**
     * More folders the agent works in besides [cwd], whose own instructions and skills it should
     * load (a workstream's clones). Agents with no such notion ignore it.
     */
    val additionalDirectories: List<AgentFile> = emptyList(),
    /** Tools the host app runs itself. */
    val hostTools: List<HostToolServer> = emptyList(),
    /** Only [hostTools]: no files, shell or web, and none of the user's own tool servers. */
    val onlyHostTools: Boolean = false,
    /**
     * With [onlyHostTools]: folders the agent may still read and search, never write (a source
     * checkout to look things up in). Their own instructions and skills aren't loaded. Agents
     * with no such notion ignore it.
     */
    val readableFolders: List<AgentFile> = emptyList(),
    /** Host tools (by [HostToolServer.qualifiedName]) that run without asking. */
    val preApprovedTools: List<String> = emptyList(),
    /** Added to the agent's own instructions, e.g. the settings assistant's role. */
    val instructions: String? = null,
    /** Shell commands (by prefix, e.g. `git push`) the agent may never run. */
    val blockedCommands: List<String> = emptyList(),
    /**
     * Looks at each shell command before it runs, in any permission mode, and refuses the ones it
     * names a reason for; finer than [blockedCommands] (a flag anywhere, a reordered call).
     */
    val commandGuard: CommandGuard? = null,
    /** Only to learn the agent's commands and models: start no session. */
    val probeOnly: Boolean = false,
    /**
     * False: the session is never saved, so it can't be resumed or listed. Agents that can't
     * run a session unsaved ignore it and save it as usual.
     */
    val persist: Boolean = true,
)

/** A saved session, as the session list shows it. */
data class AgentSessionInfo(
    val sessionId: String,
    /** The name to show: the user's title, else the generated one, else the first prompt. */
    val title: String,
    val customTitle: String?,
    val firstPrompt: String?,
    val lastPrompt: String?,
    val cwd: String?,
    val gitBranch: String?,
    val createdAt: Long?,
    val lastModified: Long,
    /** Put away by the user: kept, but out of the way. Only agents that archive say so. */
    val archived: Boolean = false,
)

/** A session some other process of the agent has open right now (a terminal, an IDE, another app). */
data class AgentLiveSession(
    val sessionId: String,
    val pid: Long,
    val cwd: String?,
    val status: String?,
    val kind: String?,
    val name: String?,
)

/** What a backend can do beyond chatting; the screens hide what it can't. */
data class AgentCapabilities(
    val slashCommands: Boolean,
    val editFromMessage: Boolean,
    val subagents: Boolean,
    val hostTools: Boolean,
    val modes: List<PermissionMode>,
    /** Which other processes hold a session, so a chat can stay read-only meanwhile. */
    val liveSessions: Boolean,
    /** The agent keeps an archived flag of its own ([AgentBackend.archive]). */
    val archive: Boolean = false,
    /** A small, fast model for one-line side questions (naming a workstream); null for the agent's default. */
    val quickModel: String? = null,
    /**
     * Whether [hostTools] reach the agent in a container too. False for one that serves them
     * over loopback, which a container can't reach: there the app offers it none, and its brief
     * names none.
     */
    val hostToolsInContainer: Boolean = true,
)

/** One coding agent the user installed: its sessions, and how to start it. */
interface AgentBackend {
    /** Stable id, saved with chats: `claude`, `codex`. */
    val id: String

    /** The agent's name for people: "Claude Code", "Codex". */
    val displayName: String

    /** How a sentence names it: "Claude wants to run a command". */
    val shortName: String get() = displayName

    val capabilities: AgentCapabilities

    /** The agent's program, or null when it isn't installed. */
    fun executable(): AgentFile?

    /** Starts the agent; throws [IOException] when it can't. */
    suspend fun start(
        options: AgentStartOptions,
        scope: CoroutineScope,
    ): AgentConnection

    /** Saved sessions, newest first; only those in [cwd] when given. Blocking. */
    fun listSessions(cwd: String? = null): List<AgentSessionInfo>

    fun session(sessionId: String): AgentSessionInfo?

    /** The session's history, oldest first. Blocking. */
    fun transcript(sessionId: String): List<TranscriptEntry>

    /** What each subagent did, by the call that started it. Blocking. */
    fun subagentTranscripts(sessionId: String): Map<String, List<TranscriptEntry>> = emptyMap()

    /** Names a saved session that no process of this app holds. Blocking. */
    fun rename(
        sessionId: String,
        title: String,
    )

    fun delete(sessionId: String): Boolean

    /**
     * Archives [sessionId] (or brings it back) where the agent keeps that itself; false when it
     * doesn't ([AgentCapabilities.archive]), and the app keeps the flag instead.
     */
    fun archive(
        sessionId: String,
        archived: Boolean,
    ): Boolean = false

    /** Sessions other processes have open now, by id. */
    fun liveSessions(): Map<String, AgentLiveSession> = emptyMap()

    /**
     * The account's plan usage, read now without spending any of it; null when there is none to
     * read (not installed, an API key instead of a plan, or the agent doesn't report one). Throws
     * [IOException] when it couldn't be read (the program failed or timed out), which is not the
     * same as having no plan. Starts the agent's program, so it takes a few seconds.
     */
    suspend fun planUsage(): PlanUsage? = null
}

/** One step of an agent's plan for its work. */
data class PlanStep(
    val text: String,
    val status: Status,
) {
    enum class Status { PENDING, IN_PROGRESS, COMPLETED }
}

/**
 * Work an agent runs in the background. [kind] is the agent's own word for it (Claude Code's
 * `local_agent` for a subagent, `local_bash` for a shell); [parentId] is the task that started it.
 */
data class BackgroundTask(
    val id: String,
    val kind: String?,
    val description: String?,
    val parentId: String? = null,
) {
    /** A subagent, not a command left running. */
    val isSubagent: Boolean get() = kind == "local_agent"
}
