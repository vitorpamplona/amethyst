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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.agents.AgentBackend
import com.vitorpamplona.agents.AgentConnection
import com.vitorpamplona.agents.AgentEvent
import com.vitorpamplona.agents.AgentFile
import com.vitorpamplona.agents.AgentStartOptions
import com.vitorpamplona.agents.ContentBlock
import com.vitorpamplona.agents.HostToolResult
import com.vitorpamplona.agents.HostToolServer
import com.vitorpamplona.agents.ImageInput
import com.vitorpamplona.agents.PermissionDecision
import com.vitorpamplona.agents.PermissionRequest
import com.vitorpamplona.agents.TranscriptEntry
import com.vitorpamplona.agents.filePath
import com.vitorpamplona.amethyst.commons.claudecode.ApprovalCard
import com.vitorpamplona.amethyst.commons.claudecode.ApprovalCards
import com.vitorpamplona.amethyst.commons.claudecode.UndoableTools
import com.vitorpamplona.amethyst.commons.claudecode.tidied
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okio.IOException
import okio.Path.Companion.toPath

/** One row of the assistant's conversation. */
@Immutable
sealed interface AssistantItem {
    val id: String

    /** What the user asked. */
    data class Prompt(
        override val id: String,
        val text: String,
        /** The local addresses of the pictures sent with it, to show them; not kept across restarts. */
        val pictures: List<String> = emptyList(),
    ) : AssistantItem

    /** What the assistant answered, in Markdown. */
    data class Reply(
        override val id: String,
        val text: String,
    ) : AssistantItem

    /** A tool the assistant called: [tool] without its server prefix, and what it gave back once done. */
    data class ToolCall(
        override val id: String,
        val tool: String,
        val summary: String?,
        val result: String? = null,
        val isError: Boolean = false,
        /**
         * The notes [result] names, drawn as cards under it. Held here, as long as the conversation
         * is, because the cache forgets a note nothing holds.
         */
        val notes: List<Note> = emptyList(),
        /** The tool as the agent called it (`mcp__amethyst-social__follow_person`), and its input: what undoing it runs again. */
        val name: String = tool,
        val input: JsonObject = JsonObject(emptyMap()),
        /** The user took it back from the chat ([AssistantChat.undo]). */
        val undone: Boolean = false,
        /** When the agent called it, in seconds; 0 for a call read back from a saved chat. */
        val startedAt: Long = 0,
        /** The pictures it gave back (a label's place on the screen, a page's preview), to show the user too. */
        val pictures: List<ContentBlock.Image> = emptyList(),
    ) : AssistantItem {
        val done: Boolean get() = result != null
    }

    /** Something the app says about the conversation: a turn that failed, a call the user declined. */
    data class Notice(
        override val id: String,
        val text: String,
        val isError: Boolean,
    ) : AssistantItem
}

enum class AssistantStatus {
    /** Waiting for the user. */
    IDLE,

    /** Starting the agent or loading the conversation. */
    STARTING,

    /** A turn is running. */
    WORKING,

    /** A tool call waits for the user's yes or no. */
    NEEDS_APPROVAL,

    /** No agent can run the assistant here: no AI key, and no Claude Code or Codex. */
    NO_AGENT,
}

@Immutable
data class AssistantChatState(
    val items: List<AssistantItem> = emptyList(),
    /** The reply being written, before it is whole. */
    val streaming: String = "",
    val pending: List<PermissionRequest> = emptyList(),
    /** What each pending call would do, from the tool itself, by request id. */
    val cards: Map<String, ApprovalCard> = emptyMap(),
    /** [cards] for a tool that only describes itself in English. */
    val notes: Map<String, String> = emptyMap(),
    val status: AssistantStatus = AssistantStatus.STARTING,
    /** Who runs it: "Claude Code", "Codex", "OpenRouter key". */
    val agentName: String? = null,
) {
    val isBusy: Boolean get() = status == AssistantStatus.WORKING || status == AssistantStatus.NEEDS_APPROVAL || status == AssistantStatus.STARTING
}

/**
 * The Amethyst assistant's conversation, on whichever agent [agent] picks when a turn starts: Claude
 * Code or Codex where one is installed, else the user's own AI key ([com.vitorpamplona.amethyst.commons.claudecode.OnlineAgentBackend]).
 *
 * A small [com.vitorpamplona.amethyst.commons.claudecode.ClaudeChat] without files: one conversation,
 * kept in [folder] (the agent saves it there; the newest one there is resumed), the app's [tools] and
 * nothing else, and every call outside [preApproved] waiting for the user's answer.
 */
class AssistantChat(
    private val folder: AgentFile,
    private val agent: () -> AgentBackend?,
    private val tools: List<HostToolServer>,
    private val preApproved: List<String>,
    private val instructions: String,
    private val scope: CoroutineScope,
    /** The notes a tool's result names, to keep with its row ([AssistantItem.ToolCall.notes]). */
    private val notesOf: (tool: String, result: String) -> List<Note> = { _, _ -> emptyList() },
    /** What else ends with the conversation, such as the relay watches it started. */
    private val onStartOver: () -> Unit = {},
) {
    private val _state = MutableStateFlow(AssistantChatState())
    val state: StateFlow<AssistantChatState> = _state.asStateFlow()

    private val lock = Mutex()
    private var connection: AgentConnection? = null
    private var running: AgentBackend? = null
    private var events: Job? = null

    /** The reply so far. The state follows it every [STREAM_PUBLISH_MS]: each change lays the whole reply out again. */
    private val streamed = MutableStateFlow("")
    private var sessionId: String? = null
    private var loaded = false
    private var counter = 0L

    private fun nextId() = "a" + counter++

    /** Loads the last conversation, once, and says who would run the next turn. */
    fun open() {
        scope.launch {
            lock.withLock {
                if (loaded) {
                    refreshAgent()
                    return@withLock
                }
                val chosen = agent()
                if (chosen == null) {
                    _state.update { it.copy(status = AssistantStatus.NO_AGENT, agentName = null) }
                    return@withLock
                }
                val history =
                    withContext(Dispatchers.IO) {
                        try {
                            chosen.listSessions(folder.filePath).firstOrNull()?.let { info -> info.sessionId to chosen.transcript(info.sessionId) }
                        } catch (e: IOException) {
                            Log.w(TAG, "Could not read the assistant's last conversation", e)
                            null
                        }
                    }
                loaded = true
                sessionId = history?.first
                running = chosen.takeIf { history != null }
                _state.update {
                    it.copy(
                        items = history?.second?.let(::itemsOf).orEmpty(),
                        status = AssistantStatus.IDLE,
                        agentName = chosen.displayName,
                    )
                }
            }
        }
    }

    /** Whether an agent can run it now; a key added meanwhile turns [AssistantStatus.NO_AGENT] back on. */
    private fun refreshAgent() {
        val chosen = agent()
        _state.update {
            when {
                chosen == null && !it.isBusy -> it.copy(status = AssistantStatus.NO_AGENT, agentName = null)
                chosen != null && it.status == AssistantStatus.NO_AGENT -> it.copy(status = AssistantStatus.IDLE, agentName = chosen.displayName)
                else -> it
            }
        }
    }

    /** Sends [text] with [images]; [pictures] are their local addresses, for the prompt to show. */
    fun send(
        text: String,
        images: List<ImageInput> = emptyList(),
        pictures: List<String> = emptyList(),
    ) {
        val prompt = text.trim()
        if (prompt.isEmpty() && images.isEmpty()) return
        _state.update { it.copy(items = it.items + AssistantItem.Prompt(nextId(), prompt, pictures), status = AssistantStatus.WORKING) }
        scope.launch {
            try {
                val open = lock.withLock { connected() }
                if (open == null) {
                    _state.update { it.copy(status = AssistantStatus.NO_AGENT, agentName = null) }
                    return@launch
                }
                val notes = takeUndoneNotes()
                try {
                    open.send(notes.joinToString("\n", postfix = if (notes.isEmpty()) "" else "\n\n") + prompt, images)
                } catch (e: IOException) {
                    // Not delivered: the agent hears of what the user took back with the next message.
                    undoneLock.withLock { undoneNotes.addAll(0, notes) }
                    throw e
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                Log.w(TAG, "The assistant could not start", e)
                fail(e.message ?: e.toString())
            }
        }
    }

    /** The open connection, or a new one on the agent [agent] picks now; null when there is none. */
    private suspend fun connected(): AgentConnection? {
        connection?.takeIf { it.isRunning }?.let { return it }
        val chosen = agent() ?: return null
        // A conversation saved by one agent goes on in the same agent; another starts a new one.
        val resume = sessionId?.takeIf { running == null || running?.id == chosen.id }
        val options =
            AgentStartOptions(
                cwd = folder,
                resumeSessionId = resume,
                hostTools = tools,
                onlyHostTools = true,
                preApprovedTools = preApproved,
                instructions = instructions,
            )
        try {
            platformFileSystem.createDirectories(folder.filePath.toPath())
        } catch (e: IOException) {
            Log.w(TAG, "Could not create $folder", e)
        }
        val started = withContext(Dispatchers.IO) { chosen.start(options, scope) }
        connection = started
        running = chosen
        _state.update { it.copy(agentName = chosen.displayName) }
        events?.cancel()
        events =
            scope.launch {
                launch {
                    streamed.collect {
                        // Read inside the update, so a reply that ended meanwhile isn't shown again.
                        _state.update { it.copy(streaming = streamed.value) }
                        delay(STREAM_PUBLISH_MS)
                    }
                }
                started.events.collect(::onEvent)
            }
        return started
    }

    private fun onEvent(event: AgentEvent) {
        when (event) {
            is AgentEvent.SessionStarted -> {
                sessionId = event.sessionId
            }

            is AgentEvent.ReplyStarted -> {
                streamed.value = ""
                _state.update { it.copy(streaming = "") }
            }

            is AgentEvent.ReplyDelta -> {
                streamed.value += event.text
            }

            is AgentEvent.Reply -> {
                streamed.value = ""
                _state.update { it.copy(items = it.items + replyItems(event.content), streaming = "") }
            }

            is AgentEvent.ToolResults -> {
                _state.update { it.copy(items = withResults(it.items, event.content)) }
            }

            is AgentEvent.ApprovalRequested -> {
                ask(event.request)
            }

            is AgentEvent.ApprovalWithdrawn -> {
                _state.update { state -> withoutPending(state, event.requestId) }
            }

            is AgentEvent.TurnEnded -> {
                streamed.value = ""
                _state.update {
                    val failure = event.failure?.takeIf { !event.interrupted }
                    // A call the turn ended without answering won't be: it stops showing as running.
                    val items = endOpenCalls(it.items)
                    it.copy(
                        items = if (failure != null) items + AssistantItem.Notice(nextId(), failure, isError = true) else items,
                        streaming = "",
                        pending = emptyList(),
                        status = AssistantStatus.IDLE,
                    )
                }
            }

            else -> {}
        }
    }

    private fun ask(asked: PermissionRequest) {
        // A call to one of the app's tools: say what it would do, from the tool itself.
        val own =
            tools.firstNotNullOfOrNull { server ->
                val prefix = server.qualifiedName("")
                if (asked.toolName.startsWith(prefix)) server to asked.toolName.removePrefix(prefix) else null
            }
        val card = own?.let { (server, tool) -> (server as? ApprovalCards)?.card(tool, asked.input) }
        val note = if (card == null) own?.let { (server, tool) -> server.describe(tool, asked.input) } else null
        // A post or a payment is asked about each time: No by default.
        val request =
            if (own != null && own.first.alwaysAsks(own.second)) {
                asked.copy(suggestions = JsonArray(emptyList()), parsedSuggestions = emptyList(), suppressAlwaysAllow = true, defaultToNo = true)
            } else {
                asked
            }
        _state.update {
            it.copy(
                pending = it.pending + request,
                status = AssistantStatus.NEEDS_APPROVAL,
                cards = if (card != null) it.cards + (request.requestId to card.tidied()) else it.cards,
                notes = if (note != null) it.notes + (request.requestId to note) else it.notes,
            )
        }
        // What the card needs from the relays (a recipient's DM relays) loads now; the card says it
        // again while the call still waits.
        if (card != null) {
            val (server, tool) = own
            scope.launch {
                withTimeoutOrNull(ApprovalCards.PREPARE_TIMEOUT_MS) { (server as? ApprovalCards)?.prepare(tool, asked.input) }
                val again = (server as? ApprovalCards)?.card(tool, asked.input)?.tidied() ?: return@launch
                _state.update { state -> if (state.pending.any { it.requestId == request.requestId }) state.copy(cards = state.cards + (request.requestId to again)) else state }
            }
        }
    }

    fun approve(request: PermissionRequest) = answer(request, PermissionDecision.Allow())

    fun deny(request: PermissionRequest) = answer(request, PermissionDecision.Deny("The user declined this tool call."))

    private fun answer(
        request: PermissionRequest,
        decision: PermissionDecision,
    ) {
        _state.update { withoutPending(it, request.requestId) }
        scope.launch {
            try {
                connection?.respond(request, decision)
            } catch (e: IOException) {
                fail(e.message ?: e.toString())
            }
        }
    }

    /** Stops the running turn. */
    fun interrupt() {
        scope.launch {
            try {
                connection?.interrupt()
            } catch (e: IOException) {
                Log.w(TAG, "Could not stop the turn", e)
            }
        }
    }

    /** What the user took back since the last message, for the agent to hear with the next one. */
    private val undoneNotes = ArrayList<String>()
    private val undoneLock = KmpLock()

    private fun takeUndoneNotes(): List<String> = undoneLock.withLock { undoneNotes.toList().also { undoneNotes.clear() } }

    /** The server that ran [call] and the tool's own name there, when that server can take calls back. */
    private fun undoServerOf(call: AssistantItem.ToolCall): Pair<HostToolServer, String>? {
        if (!call.done || call.isError || call.undone) return null
        val server = tools.firstOrNull { it is UndoableTools && call.name.startsWith(it.qualifiedName("")) } ?: return null
        return server to call.name.removePrefix(server.qualifiedName(""))
    }

    /** Whether [call] went through, changed something, and the app can take that back. */
    fun canUndo(call: AssistantItem.ToolCall): Boolean {
        val (server, tool) = undoServerOf(call) ?: return false
        return (server as UndoableTools).undoOf(tool, call.input) != null
    }

    /**
     * Takes back what [call] changed (unfollows whom it followed, not whom the user already
     * followed), at the user's tap on its row: the tap is the user's say-so, so no approval asks
     * again. The agent hears of it with the next message.
     */
    fun undo(call: AssistantItem.ToolCall) {
        val (server, tool) = undoServerOf(call) ?: return
        // Taken out of the log before it runs, and the row marked: a second tap finds nothing to undo.
        val step = (server as UndoableTools).takeUndo(tool, call.input) ?: return
        markUndone(call, true)
        scope.launch {
            val result =
                try {
                    server.call(step.tool, step.input)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Could not undo ${call.name}", e)
                    HostToolResult(e.message ?: e.toString(), isError = true)
                }
            if (result.isError) {
                markUndone(call, false)
                _state.update { it.copy(items = it.items + AssistantItem.Notice(nextId(), result.text, isError = true)) }
            } else {
                undoneLock.withLock { undoneNotes.add("(From the app, the user undid ${call.tool}${call.summary?.let { " ($it)" } ?: ""}: ${result.text})") }
            }
        }
    }

    private fun markUndone(
        call: AssistantItem.ToolCall,
        undone: Boolean,
    ) {
        _state.update { state -> state.copy(items = state.items.map { if (it.id == call.id && it is AssistantItem.ToolCall) it.copy(undone = undone) else it }) }
    }

    /** Ends this conversation; the next message starts a new one. */
    fun startOver() {
        onStartOver()
        scope.launch {
            lock.withLock {
                events?.cancel()
                connection?.kill()
                connection = null
                sessionId = null
                running = null
                streamed.value = ""
                _state.update { AssistantChatState(status = if (agent() == null) AssistantStatus.NO_AGENT else AssistantStatus.IDLE, agentName = agent()?.displayName) }
            }
        }
    }

    /** Ends the agent; the conversation stays saved. */
    fun close() {
        events?.cancel()
        connection?.kill()
        connection = null
    }

    private fun fail(message: String) {
        streamed.value = ""
        _state.update {
            it.copy(
                items = it.items + AssistantItem.Notice(nextId(), message, isError = true),
                streaming = "",
                pending = emptyList(),
                status = AssistantStatus.IDLE,
            )
        }
    }

    private fun withoutPending(
        state: AssistantChatState,
        requestId: String,
    ): AssistantChatState {
        val left = state.pending.filter { it.requestId != requestId }
        val status = if (left.isEmpty() && state.status == AssistantStatus.NEEDS_APPROVAL) AssistantStatus.WORKING else state.status
        return state.copy(pending = left, status = status, cards = state.cards - requestId, notes = state.notes - requestId)
    }

    private fun replyItems(
        content: List<ContentBlock>,
        startedAt: Long = TimeUtils.now(),
    ): List<AssistantItem> =
        content.mapNotNull { block ->
            when (block) {
                is ContentBlock.Text -> block.text.takeIf { it.isNotBlank() }?.let { AssistantItem.Reply(nextId(), it) }
                is ContentBlock.ToolUse -> AssistantItem.ToolCall(block.id, toolLabel(block.name), block.summary, name = block.name, input = block.input, startedAt = startedAt)
                else -> null
            }
        }

    /** [items] with every call still waiting for its result closed as failed: no result is coming. */
    private fun endOpenCalls(items: List<AssistantItem>): List<AssistantItem> = items.map { if (it is AssistantItem.ToolCall && !it.done) it.copy(result = "", isError = true) else it }

    private fun withResults(
        items: List<AssistantItem>,
        content: List<ContentBlock>,
    ): List<AssistantItem> {
        val results = content.filterIsInstance<ContentBlock.ToolResult>().associateBy { it.toolUseId }
        if (results.isEmpty()) return items
        return items.map { item ->
            val result = (item as? AssistantItem.ToolCall)?.let { results[it.id] }
            if (result != null) item.copy(result = result.text, isError = result.isError, notes = if (result.isError) emptyList() else notesOf(item.tool, result.text), pictures = result.images) else item
        }
    }

    private fun itemsOf(history: List<TranscriptEntry>): List<AssistantItem> {
        var items = emptyList<AssistantItem>()
        history.forEach { entry ->
            when (entry.role) {
                TranscriptEntry.Role.USER -> {
                    items = withResults(items, entry.content)
                    val text =
                        entry.content
                            .filterIsInstance<ContentBlock.Text>()
                            .joinToString("\n") { it.text }
                            .trim()
                    if (text.isNotEmpty()) items = items + AssistantItem.Prompt(nextId(), text)
                }

                TranscriptEntry.Role.ASSISTANT -> {
                    items = items + replyItems(entry.content, startedAt = 0)
                }
            }
        }
        // Read back, nothing is running: a call the saved chat has no result for won't get one.
        return endOpenCalls(items)
    }

    companion object {
        private const val TAG = "AssistantChat"
        private const val STREAM_PUBLISH_MS = 80L

        /** `mcp__amethyst_social__react_to_note` → `react_to_note`. */
        fun toolLabel(name: String): String = if (name.startsWith("mcp__")) name.substringAfter("__").substringAfter("__") else name
    }
}
