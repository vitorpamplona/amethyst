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

import com.vitorpamplona.agents.AgentBackend
import com.vitorpamplona.agents.AgentCapabilities
import com.vitorpamplona.agents.AgentConnection
import com.vitorpamplona.agents.AgentEvent
import com.vitorpamplona.agents.AgentInfo
import com.vitorpamplona.agents.AgentSessionInfo
import com.vitorpamplona.agents.AgentStartOptions
import com.vitorpamplona.agents.ContentBlock
import com.vitorpamplona.agents.ImageInput
import com.vitorpamplona.agents.PermissionDecision
import com.vitorpamplona.agents.PermissionMode
import com.vitorpamplona.agents.PermissionRequest
import com.vitorpamplona.agents.TranscriptEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertTrue

/** `/clear` empties the chat on screen, and the session it left stays a conversation of its own. */
class ClearCommandTest {
    private lateinit var tmp: File
    private lateinit var scope: CoroutineScope

    @BeforeTest
    fun setUp() {
        tmp = Files.createTempDirectory("clear").toFile()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @AfterTest
    fun tearDown() {
        scope.cancel()
        tmp.deleteRecursively()
    }

    /** Claude Code's answer to `/clear`: a new session, written to a file of its own. */
    private inner class FakeAgent : AgentBackend {
        @Volatile
        var sessions = listOf("s1")

        /** A resume that comes back as another session, as an agent may do without `/clear`. */
        @Volatile
        var resumeAs: String? = null

        /** Lists every session twice, as a listing of two sources that overlap does. */
        @Volatile
        var listTwice = false

        override val id = "fake"
        override val displayName = "Fake"
        override val capabilities =
            AgentCapabilities(
                slashCommands = true,
                editFromMessage = false,
                subagents = false,
                hostTools = false,
                modes = listOf(PermissionMode.DEFAULT),
                liveSessions = false,
            )

        override fun executable() = File(tmp, "fake")

        override suspend fun start(
            options: AgentStartOptions,
            scope: CoroutineScope,
        ): AgentConnection {
            val events = Channel<AgentEvent>(Channel.UNLIMITED)
            var current = options.resumeSessionId ?: "s1"
            resumeAs?.takeIf { options.resumeSessionId != null }?.let { moved ->
                current = moved
                sessions = sessions + moved
            }
            return object : AgentConnection {
                override val events: Flow<AgentEvent> = events.receiveAsFlow()
                override val isRunning get() = true
                override val info: AgentInfo? = null

                override suspend fun send(
                    text: String,
                    images: List<ImageInput>,
                ) {
                    if (text == "/clear") {
                        current = "s2"
                        sessions = sessions + "s2"
                    }
                    events.send(AgentEvent.SessionStarted(current, null, options.permissionMode))
                    if (text != "/clear") events.send(AgentEvent.Reply(listOf(ContentBlock.Text("done"))))
                    events.send(AgentEvent.TurnEnded(interrupted = false, failure = null))
                }

                override suspend fun respond(
                    request: PermissionRequest,
                    decision: PermissionDecision,
                ) {}

                override suspend fun interrupt() {}

                override suspend fun setPermissionMode(mode: PermissionMode) {}

                override suspend fun setModel(model: String?) {}

                override suspend fun rename(title: String) = false

                override suspend fun close(): Int? = 0

                override fun kill() = events.close().let { }

                override fun stderrTail() = ""
            }
        }

        override fun listSessions(cwd: String?) = sessions.map(::saved).let { if (listTwice) it + it else it }

        override fun session(sessionId: String) = if (sessionId in sessions) saved(sessionId) else null

        private fun saved(id: String) =
            AgentSessionInfo(
                sessionId = id,
                title = "Work $id",
                customTitle = null,
                firstPrompt = "hello",
                lastPrompt = "hello",
                cwd = tmp.absolutePath,
                gitBranch = null,
                createdAt = null,
                lastModified = 0,
            )

        override fun transcript(sessionId: String) = emptyList<TranscriptEntry>()

        override fun rename(
            sessionId: String,
            title: String,
        ) {}

        override fun delete(sessionId: String) = true
    }

    private suspend fun ClaudeChat.awaitUntil(done: (ClaudeChatState) -> Boolean) =
        withTimeout(10_000) {
            while (!done(state.value)) delay(20)
        }

    @Test
    fun clearEmptiesTheChatAndKeepsTheOldSessionApart() =
        runBlocking {
            val agent = FakeAgent()
            val service = ClaudeCodeService(agent, scope, AgentWorkspaces(File(tmp, "agents")))
            service.refresh()
            val chat = service.chat("s1")!!

            chat.send("hello")
            chat.awaitUntil { state -> state.items.any { it is ChatItem.AssistantText } && state.status != ChatStatus.WORKING }

            chat.send("/clear")
            chat.awaitUntil { it.sessionId == "s2" && it.status != ChatStatus.WORKING }
            // What the user sees: the conversation is gone, and says so.
            assertEquals(
                listOf(NoticeKind.CLEARED),
                chat.state.value.items
                    .map { (it as ChatItem.Notice).kind },
            )

            // The list: the chat is the new session's row; the old session is a row of its own.
            service.refresh()
            val rows = service.rows.value.associateBy { it.sessionId }
            assertEquals(chat.key, rows.getValue("s2").key)
            val old = rows.getValue("s1").key
            assertEquals(ClaudeCodeService.CLEARED_KEY + "s1", old)
            val reopened = service.chat(old)!!
            assertNotSame(chat, reopened)
            assertEquals("s1", reopened.state.value.sessionId)
            assertEquals("s2", chat.state.value.sessionId)
        }

    @Test
    fun aNewSessionWithoutClearKeepsTheConversation() =
        runBlocking {
            val agent = FakeAgent()
            val service = ClaudeCodeService(agent, scope, AgentWorkspaces(File(tmp, "agents")))
            service.refresh()
            val chat = service.chat("s1")!!
            chat.send("hello")
            chat.awaitUntil { state -> state.items.count { it is ChatItem.AssistantText } == 1 && state.status != ChatStatus.WORKING }
            chat.send("/clearly not a command")
            chat.awaitUntil { state -> state.items.count { it is ChatItem.AssistantText } == 2 && state.status != ChatStatus.WORKING }
            assertTrue(
                chat.state.value.items
                    .none { it is ChatItem.Notice && it.kind == NoticeKind.CLEARED },
            )
            assertEquals(
                2,
                chat.state.value.items
                    .count { it is ChatItem.UserText },
            )
        }

    @Test
    fun aSessionTheChatMovedOffWithoutClearKeepsARowOfItsOwn() =
        runBlocking {
            val agent = FakeAgent().apply { resumeAs = "s2" }
            val service = ClaudeCodeService(agent, scope, AgentWorkspaces(File(tmp, "agents")))
            service.refresh()
            val chat = service.chat("s1")!!
            chat.send("hello")
            chat.awaitUntil { it.sessionId == "s2" && it.status != ChatStatus.WORKING }

            service.refresh()
            val rows = service.rows.value
            // Every row its own key: the list's LazyColumn throws on a repeated one.
            assertEquals(rows.size, rows.map { it.key }.toSet().size, rows.joinToString { "${it.sessionId}=${it.key}" })
            val bySession = rows.associateBy { it.sessionId }
            assertEquals(chat.key, bySession.getValue("s2").key)
            val old = service.chat(bySession.getValue("s1").key)!!
            assertNotSame(chat, old)
            assertEquals("s1", old.state.value.sessionId)
        }

    @Test
    fun aSessionListedTwiceIsOneRow() =
        runBlocking {
            val agent = FakeAgent().apply { listTwice = true }
            val service = ClaudeCodeService(agent, scope, AgentWorkspaces(File(tmp, "agents")))
            service.refresh()
            assertEquals(listOf("s1"), service.rows.value.map { it.key })
        }
}
