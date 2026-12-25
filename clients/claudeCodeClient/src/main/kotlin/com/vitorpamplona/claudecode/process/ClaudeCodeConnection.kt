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
package com.vitorpamplona.claudecode.process

import com.vitorpamplona.agents.AgentConnection
import com.vitorpamplona.agents.AgentEvent
import com.vitorpamplona.agents.AgentInfo
import com.vitorpamplona.agents.CommandGuard
import com.vitorpamplona.agents.HostToolServer
import com.vitorpamplona.agents.ImageInput
import com.vitorpamplona.agents.LineTransport
import com.vitorpamplona.agents.PermissionDecision
import com.vitorpamplona.agents.PermissionMode
import com.vitorpamplona.agents.PermissionRequest
import com.vitorpamplona.claudecode.mcp.SdkMcpDispatcher
import com.vitorpamplona.claudecode.protocol.ClaudeEvents
import com.vitorpamplona.claudecode.protocol.ClaudeInfo
import com.vitorpamplona.claudecode.protocol.ClaudeInput
import com.vitorpamplona.claudecode.protocol.ClaudeMessage
import com.vitorpamplona.claudecode.protocol.ClaudeQuestions
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.cancellation.CancellationException

/**
 * One running Claude Code session over its stream-json pipe.
 *
 * Everything the CLI writes comes out of [messages], in order, including the permission prompts
 * ([ClaudeMessage.ControlRequest] with a [ClaudeMessage.ControlRequest.permission]) the host
 * answers with [respond]. Control requests this client doesn't handle (other hooks, dialogs) are
 * refused at once, so the CLI never waits on an answer that won't come.
 *
 * The process takes any number of turns: [send] a prompt, read until a
 * [ClaudeMessage.Result], send the next. [close] ends it.
 */
class ClaudeCodeConnection(
    private val transport: LineTransport,
    private val scope: CoroutineScope,
    /** Tools the host runs itself, which the CLI reaches over this pipe (see [HostToolServer]). */
    private val mcpServers: List<HostToolServer> = emptyList(),
    /** Asked about every Bash command before it runs, as a PreToolUse hook: it holds in every permission mode. */
    private val commandGuard: CommandGuard? = null,
) : AgentConnection {
    private val output = Channel<ClaudeMessage>(Channel.UNLIMITED)
    private val pending = ConcurrentHashMap<String, CompletableDeferred<ClaudeMessage.ControlResponse>>()
    private val openPrompts = ConcurrentHashMap<String, PermissionRequest>()
    private val ids = AtomicLong()

    /** What the CLI said it supports in its last `init` (`capabilities`). */
    @Volatile
    var capabilities: Set<String> = emptySet()
        private set

    /** Every message, once. Collect it, or [events], from one place. */
    val messages: Flow<ClaudeMessage> = output.receiveAsFlow()

    /** [messages], as the chat uses them. */
    override val events: Flow<AgentEvent> = messages.mapNotNull { ClaudeEvents.of(it) }

    override val isRunning: Boolean get() = reader.isActive

    /** Ends when stdout closes: the process exited or was killed. */
    val reader: Job =
        scope.launch {
            try {
                transport.lines.collect { line ->
                    val message = ClaudeMessage.parse(line) ?: return@collect
                    handle(message)
                    output.send(message)
                }
            } finally {
                // Fail, not cancel: a cancelled answer would cancel whoever waits on it (the
                // handshake while starting, an interrupt) instead of letting them see the end.
                val ended = IOException("Claude Code ended")
                pending.values.forEach { it.completeExceptionally(ended) }
                pending.clear()
                output.close()
            }
        }

    private suspend fun handle(message: ClaudeMessage) {
        when (message) {
            is ClaudeMessage.Init -> {
                capabilities = message.capabilities.toSet()
            }

            is ClaudeMessage.ControlResponse -> {
                pending.remove(message.requestId)?.complete(message)
            }

            is ClaudeMessage.ControlCancel -> {
                openPrompts.remove(message.requestId)
            }

            is ClaudeMessage.ControlRequest -> {
                val permission = message.permission
                if (permission != null) {
                    openPrompts[message.requestId] = permission
                } else if (message.subtype == "mcp_message") {
                    // A tool can take a while: the stream keeps flowing meanwhile.
                    scope.launch { answerMcp(message) }
                } else if (message.subtype == "hook_callback" && commandGuard != null && message.request.text("callback_id") == GUARD_HOOK_ID) {
                    writeQuietly(ClaudeInput.controlSuccess(message.requestId, guardAnswer(commandGuard, message.request)))
                } else {
                    writeQuietly(ClaudeInput.controlError(message.requestId, "Not supported by this client: ${message.subtype}"))
                }
            }

            else -> {}
        }
    }

    private suspend fun answerMcp(message: ClaudeMessage.ControlRequest) {
        val serverName = (message.request["server_name"] as? JsonPrimitive)?.content
        val server = mcpServers.firstOrNull { it.name == serverName }
        val jsonRpc = message.request["message"] as? JsonObject
        if (server == null || jsonRpc == null) {
            writeQuietly(ClaudeInput.controlError(message.requestId, "No MCP server named $serverName"))
            return
        }
        val reply =
            try {
                ClaudeInput.controlSuccess(message.requestId, buildJsonObject { put("mcp_response", SdkMcpDispatcher.handle(server, jsonRpc)) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A tool that throws must still be answered, or the CLI waits on it.
                ClaudeInput.controlError(message.requestId, "The tool failed: ${e.message}")
            }
        writeQuietly(reply)
    }

    /** The permission prompts still waiting on an answer. */
    fun openPermissionRequests(): List<PermissionRequest> = openPrompts.values.toList()

    /**
     * Sends the handshake, with the host's tool servers and its command guard's hook; the CLI
     * answers with its commands, models and pending prompts.
     */
    suspend fun initialize(): ClaudeMessage.ControlResponse? =
        request(
            "initialize",
            buildMap {
                if (mcpServers.isNotEmpty()) put("sdkMcpServers", SdkMcpDispatcher.names(mcpServers))
                if (commandGuard != null) put("hooks", GUARD_HOOKS)
            },
        ).also { answer -> if (answer?.isSuccess == true) info = ClaudeInfo.parse(answer.response) }

    /** The commands and models the CLI offered when it started, once [initialize] answered. */
    @Volatile
    override var info: AgentInfo? = null
        private set

    /** Starts a turn with [text], or queues it if a turn is running. */
    override suspend fun send(
        text: String,
        images: List<ImageInput>,
    ) = write(ClaudeInput.userText(text, images))

    /** Answers a permission prompt. */
    override suspend fun respond(
        request: PermissionRequest,
        decision: PermissionDecision,
    ) {
        openPrompts.remove(request.requestId)
        write(ClaudeInput.permissionResponse(request, decision, unansweredNotes = ClaudeQuestions.UNANSWERED_CAPABILITY in capabilities))
    }

    /** Stops the running turn. */
    override suspend fun interrupt() {
        request("interrupt")
    }

    override suspend fun setPermissionMode(mode: PermissionMode) {
        request("set_permission_mode", mapOf("mode" to JsonPrimitive(mode.wire)))
    }

    /** Switches the model for the next turns; null goes back to the session's default. */
    override suspend fun setModel(model: String?) {
        request("set_model", mapOf("model" to (model?.let { JsonPrimitive(it) } ?: JsonNull)))
    }

    /** Names the session; the CLI writes it to the session file as its title. */
    override suspend fun rename(title: String): Boolean =
        request(
            "rename_session",
            mapOf("title" to JsonPrimitive(title), "source" to JsonPrimitive("host")),
        )?.isSuccess == true

    /**
     * Sends a control request and waits for its answer; null if the process ended or did not
     * answer within [timeoutMs].
     */
    suspend fun request(
        subtype: String,
        fields: Map<String, JsonElement> = emptyMap(),
        timeoutMs: Long = 30_000,
    ): ClaudeMessage.ControlResponse? {
        val id = "host-${ids.incrementAndGet()}"
        val answer = CompletableDeferred<ClaudeMessage.ControlResponse>()
        pending[id] = answer
        return try {
            write(ClaudeInput.controlRequest(id, subtype, fields))
            withTimeoutOrNull(timeoutMs) { answer.await() }
        } catch (e: IOException) {
            null
        } finally {
            pending.remove(id)
        }
    }

    private suspend fun write(obj: JsonObject) = transport.write(obj.toString())

    private suspend fun writeQuietly(obj: JsonObject) {
        try {
            write(obj)
        } catch (_: IOException) {
            // The process is gone; there is nobody left to answer.
        }
    }

    /** Ends the session after the running turn: closes stdin and waits for the process. */
    override suspend fun close(): Int? {
        transport.closeInput()
        return transport.awaitExit()
    }

    /** Stops the process now. */
    override fun kill() = transport.kill()

    override fun stderrTail(): String = transport.stderrTail()

    companion object {
        const val GUARD_HOOK_ID = "amethyst-command-guard"

        /**
         * A PreToolUse hook on Bash that the CLI asks the host about. A failed or unanswered
         * callback blocks the command (`onFailure`), so a guard that can't answer never lets one through.
         */
        private val GUARD_HOOKS =
            buildJsonObject {
                put(
                    "PreToolUse",
                    JsonArray(
                        listOf(
                            buildJsonObject {
                                put("matcher", "Bash")
                                put("hookCallbackIds", JsonArray(listOf(JsonPrimitive(GUARD_HOOK_ID))))
                                put("onFailure", "block")
                            },
                        ),
                    ),
                )
            }

        /**
         * The hook's answer for the command in [request]: a deny with the guard's reason, or nothing
         * to add. A guard that fails denies: it runs on the reader, which must not die with it.
         */
        internal fun guardAnswer(
            guard: CommandGuard,
            request: JsonObject,
        ): JsonObject {
            val toolInput = (request["input"] as? JsonObject)?.get("tool_input") as? JsonObject
            val command = toolInput?.text("command") ?: return JsonObject(emptyMap())
            val reason =
                try {
                    guard.refusal(command)
                } catch (e: Exception) {
                    "The app could not check this command (${e.message ?: e::class.simpleName}), so it doesn't run."
                } ?: return JsonObject(emptyMap())
            return buildJsonObject {
                put(
                    "hookSpecificOutput",
                    buildJsonObject {
                        put("hookEventName", "PreToolUse")
                        put("permissionDecision", "deny")
                        put("permissionDecisionReason", reason)
                    },
                )
            }
        }

        private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    }
}
