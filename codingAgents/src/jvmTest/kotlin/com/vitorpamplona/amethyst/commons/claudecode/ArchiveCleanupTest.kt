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
import kotlinx.coroutines.CompletableDeferred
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
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Archiving a session stops what it started: its agent process once idle, and its devices. */
class ArchiveCleanupTest {
    private lateinit var tmp: File
    private lateinit var scope: CoroutineScope
    private val released = Collections.synchronizedList(mutableListOf<String>())

    @BeforeTest
    fun setUp() {
        tmp = Files.createTempDirectory("archive").toFile()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @AfterTest
    fun tearDown() {
        scope.cancel()
        tmp.deleteRecursively()
    }

    /** An agent whose turn ends when [finish] completes, counting the processes it started and those killed. */
    private inner class FakeAgent : AgentBackend {
        @Volatile
        var finish = CompletableDeferred<Unit>()
        val starts = AtomicInteger()
        val kills = AtomicInteger()

        override val id = "fake"
        override val displayName = "Fake"
        override val capabilities =
            AgentCapabilities(
                slashCommands = false,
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
            starts.incrementAndGet()
            val events = Channel<AgentEvent>(Channel.UNLIMITED)
            return object : AgentConnection {
                @Volatile
                private var running = true

                override val events: Flow<AgentEvent> = events.receiveAsFlow()
                override val isRunning get() = running
                override val info: AgentInfo? = null

                override suspend fun send(
                    text: String,
                    images: List<ImageInput>,
                ) {
                    events.send(AgentEvent.SessionStarted("s1", null, options.permissionMode))
                    finish.await()
                    events.send(AgentEvent.Reply(listOf(ContentBlock.Text("done"))))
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

                override fun kill() {
                    kills.incrementAndGet()
                    running = false
                    events.close()
                }

                override fun stderrTail() = ""
            }
        }

        override fun listSessions(cwd: String?) = listOf(saved())

        override fun session(sessionId: String) = if (sessionId == "s1") saved() else null

        private fun saved() =
            AgentSessionInfo(
                sessionId = "s1",
                title = "Work",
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

    private suspend fun waitFor(condition: () -> Boolean) =
        withTimeout(10_000) {
            while (!condition()) delay(20)
        }

    private fun service(agent: FakeAgent) = ClaudeCodeService(agent, scope, AgentWorkspaces(File(tmp, "agents")), releaseDevices = { released += it })

    private fun ClaudeCodeService.row() = rows.value.single { it.sessionId == "s1" }

    @Test
    fun archivingAnIdleSessionEndsItsProcessAndItsNextMessageStartsItAgain() =
        runBlocking {
            val agent = FakeAgent().apply { finish.complete(Unit) }
            val service = service(agent)
            service.refresh()
            val chat = assertNotNull(service.chat(service.row().key))
            chat.send("hello")
            waitFor { chat.state.value.status == ChatStatus.READY }

            assertNotNull(service.archive(service.row(), true)).join()
            assertEquals(1, agent.kills.get())
            assertEquals(listOf("s1"), released.toList())
            waitFor { chat.state.value.status == ChatStatus.ENDED }
            // No error for an idle process stopped on purpose.
            assertEquals(null, chat.state.value.error)

            service.archive(service.row(), false)?.join()
            chat.send("again")
            waitFor { agent.starts.get() == 2 && chat.state.value.status == ChatStatus.READY }
        }

    @Test
    fun archivingAWorkingSessionLetsTheTurnFinishFirst() =
        runBlocking {
            val agent = FakeAgent()
            val service = service(agent)
            service.refresh()
            val chat = assertNotNull(service.chat(service.row().key))
            chat.send("hold")
            waitFor { chat.state.value.isWorking }

            val cleanup = assertNotNull(service.archive(service.row(), true))
            assertTrue(service.row().archived)
            delay(300)
            assertEquals(0, agent.kills.get())
            assertTrue(released.isEmpty())
            assertTrue(cleanup.isActive)

            agent.finish.complete(Unit)
            cleanup.join()
            assertEquals(1, agent.kills.get())
            assertEquals(listOf("s1"), released.toList())
            assertTrue(
                chat.state.value.items
                    .any { it is ChatItem.AssistantText },
            )
        }

    @Test
    fun bringingASessionBackBeforeItsTurnEndsKeepsItRunning() =
        runBlocking {
            val agent = FakeAgent()
            val service = service(agent)
            service.refresh()
            val chat = assertNotNull(service.chat(service.row().key))
            chat.send("hold")
            waitFor { chat.state.value.isWorking }

            val cleanup = assertNotNull(service.archive(service.row(), true))
            waitFor { service.agentWorkspaces.preferences().archivedSessions == setOf("s1") }
            service.archive(service.row(), false)?.join()
            assertTrue(cleanup.isCancelled)
            assertFalse(service.row().archived)

            agent.finish.complete(Unit)
            waitFor { chat.state.value.status == ChatStatus.READY }
            assertEquals(0, agent.kills.get())
            assertTrue(released.isEmpty())
        }
}
