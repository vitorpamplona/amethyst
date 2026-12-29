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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.nio.file.Files
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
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

    /**
     * An agent whose turns end when their session's [finishOf] completes, or ask for an approval
     * that never comes ([asking]). It counts the processes it started and those killed, and keeps
     * an archive of its own when [ownArchive] is set.
     */
    private inner class FakeAgent(
        private val ownArchive: Boolean = false,
    ) : AgentBackend {
        /** Each listed session's folder, by its id. A session started here is not listed. */
        val sessions = ConcurrentHashMap<String, String>()
        private val finishes = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
        val asking: MutableSet<String> = ConcurrentHashMap.newKeySet()
        val starts = AtomicInteger()
        val kills = AtomicInteger()

        /** The agent's own archive, and how long archiving a session takes there. */
        val archived = ConcurrentHashMap<String, Boolean>()

        @Volatile
        var archiveMillis = 0L

        fun finishOf(sessionId: String): CompletableDeferred<Unit> = finishes.getOrPut(sessionId) { CompletableDeferred() }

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
                archive = ownArchive,
            )

        override fun executable() = File(tmp, "fake")

        override suspend fun start(
            options: AgentStartOptions,
            scope: CoroutineScope,
        ): AgentConnection {
            val n = starts.incrementAndGet()
            val sessionId = options.resumeSessionId ?: "fresh-$n"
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
                    events.send(AgentEvent.SessionStarted(sessionId, null, options.permissionMode))
                    if (sessionId in asking) {
                        events.send(AgentEvent.ApprovalRequested(approval()))
                        return
                    }
                    finishOf(sessionId).await()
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

                // Killed, a process exits as a signal ends it.
                override suspend fun close(): Int? = if (running) 0 else 143

                override fun kill() {
                    kills.incrementAndGet()
                    running = false
                    events.close()
                }

                override fun stderrTail() = ""
            }
        }

        override fun listSessions(cwd: String?) = sessions.keys.map(::saved)

        override fun session(sessionId: String) = if (sessions.containsKey(sessionId)) saved(sessionId) else null

        override fun archive(
            sessionId: String,
            archived: Boolean,
        ): Boolean {
            if (!ownArchive) return false
            if (archived) Thread.sleep(archiveMillis)
            this.archived[sessionId] = archived
            return true
        }

        private fun saved(id: String) =
            AgentSessionInfo(
                sessionId = id,
                title = "Work $id",
                customTitle = null,
                firstPrompt = "hello",
                lastPrompt = "hello",
                cwd = sessions.getValue(id),
                gitBranch = null,
                createdAt = null,
                lastModified = 0,
                archived = archived[id] == true,
            )

        override fun transcript(sessionId: String) = emptyList<TranscriptEntry>()

        override fun rename(
            sessionId: String,
            title: String,
        ) {}

        override fun delete(sessionId: String) = true
    }

    private fun approval() =
        PermissionRequest(
            requestId = "r1",
            toolName = "Bash",
            displayName = null,
            description = "rm -rf build",
            title = null,
            input = JsonObject(emptyMap()),
            toolUseId = null,
            decisionReason = null,
            blockedPath = null,
            suggestions = JsonArray(emptyList()),
            suppressAlwaysAllow = false,
            defaultToNo = false,
            agentId = null,
        )

    private suspend fun waitFor(condition: () -> Boolean) =
        withTimeout(10_000) {
            while (!condition()) delay(20)
        }

    private fun service(agent: FakeAgent) = ClaudeCodeService(agent, scope, AgentWorkspaces(File(tmp, "agents")), releaseDevices = { released += it })

    private fun ClaudeCodeService.row(sessionId: String = "s1") = rows.value.single { it.sessionId == sessionId }

    private fun ClaudeCodeService.archivedInApp() = agentWorkspaces.preferences().archivedSessions

    /** A workstream of one clone, of a repository made here. */
    private suspend fun ClaudeCodeService.workstream(name: String): AgentWorkspace {
        val remote = File(tmp, "$name.git")
        val seed = File(tmp, "$name-seed").apply { mkdirs() }
        git(tmp, "init", "--quiet", "--bare", "--initial-branch=main", remote.absolutePath)
        git(seed, "init", "--quiet", "--initial-branch=main")
        File(seed, "README.md").writeText("app\n")
        git(seed, "add", ".")
        git(seed, "commit", "--quiet", "-m", "init")
        git(remote, "fetch", "--quiet", seed.absolutePath, "main:main")
        return agentWorkspaces.create(listOf(fileUrl(remote)), name, agentId = "fake").also { refresh() }
    }

    private fun git(
        dir: File,
        vararg args: String,
    ) = check(
        ProcessBuilder(listOf("git", "-c", "user.name=T", "-c", "user.email=t@example.invalid") + args)
            .directory(dir)
            .apply { environment().forgetInheritedRepository() }
            .redirectErrorStream(true)
            .start()
            .waitFor() == 0,
    ) { args.joinToString(" ") }

    @Test
    fun archivingAnIdleSessionEndsItsProcessAndItsNextMessageStartsItAgain() =
        runBlocking {
            val agent = FakeAgent().apply { sessions["s1"] = tmp.absolutePath }
            agent.finishOf("s1").complete(Unit)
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
            assertNull(chat.state.value.error)

            service.archive(service.row(), false)?.join()
            chat.send("again")
            waitFor { agent.starts.get() == 2 && chat.state.value.status == ChatStatus.READY }
        }

    @Test
    fun archivingAWorkingSessionLetsTheTurnFinishFirst() =
        runBlocking {
            val agent = FakeAgent().apply { sessions["s1"] = tmp.absolutePath }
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

            agent.finishOf("s1").complete(Unit)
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
            val agent = FakeAgent().apply { sessions["s1"] = tmp.absolutePath }
            val service = service(agent)
            service.refresh()
            val chat = assertNotNull(service.chat(service.row().key))
            chat.send("hold")
            waitFor { chat.state.value.isWorking }

            val cleanup = assertNotNull(service.archive(service.row(), true))
            waitFor { service.archivedInApp() == setOf("s1") }
            service.archive(service.row(), false)?.join()
            assertTrue(cleanup.isCancelled)
            assertFalse(service.row().archived)

            agent.finishOf("s1").complete(Unit)
            waitFor { chat.state.value.status == ChatStatus.READY }
            assertEquals(0, agent.kills.get())
            assertTrue(released.isEmpty())
        }

    @Test
    fun aMessageToAnArchivedChatKeepsItsProcessAndDevices() =
        runBlocking {
            val agent = FakeAgent().apply { sessions["s1"] = tmp.absolutePath }
            val service = service(agent)
            service.refresh()
            val chat = assertNotNull(service.chat(service.row().key))
            chat.send("hold")
            waitFor { chat.state.value.isWorking }

            val cleanup = assertNotNull(service.archive(service.row(), true))
            waitFor { service.archivedInApp() == setOf("s1") }
            // Still on screen, the chat takes another message: the user is back in it.
            chat.send("one more thing")
            agent.finishOf("s1").complete(Unit)
            withTimeout(10_000) { cleanup.join() }
            assertEquals(0, agent.kills.get())
            assertTrue(released.isEmpty())
        }

    @Test
    fun archivingAChatThatWaitsForAnApprovalEndsItQuietly() =
        runBlocking {
            val agent = FakeAgent().apply { sessions["s1"] = tmp.absolutePath }
            agent.asking += "s1"
            val service = service(agent)
            service.refresh()
            val chat = assertNotNull(service.chat(service.row().key))
            chat.send("clean up")
            waitFor { chat.state.value.status == ChatStatus.NEEDS_APPROVAL }

            assertNotNull(service.archive(service.row(), true)).join()
            assertEquals(1, agent.kills.get())
            waitFor { chat.state.value.status == ChatStatus.ENDED }
            val state = chat.state.value
            // Nobody was going to answer: no crash, no failed turn, nothing asking for the user.
            assertNull(state.error)
            assertFalse(state.lastTurnFailed)
            assertFalse(state.unseenFinish)
            assertTrue(state.pendingPermissions.isEmpty())
            assertTrue(state.items.none { it is ChatItem.Notice && it.kind == NoticeKind.PROCESS_ENDED })
            // The count follows the chat's status a moment later.
            delay(300)
            assertEquals(0, service.needsYou.value)
        }

    @Test
    fun bringingASessionBackKeepsItFromAnotherSessionsCleanup() =
        runBlocking {
            val agent = FakeAgent()
            val service = service(agent)
            val ws = service.workstream("pair")
            agent.sessions["a"] = ws.dir
            agent.sessions["b"] = ws.dir
            service.refresh()
            val chatA = assertNotNull(service.chat(service.row("a").key))
            chatA.send("hold")
            waitFor { chatA.state.value.isWorking }

            service.archive(service.row("a"), true)
            waitFor { "a" in service.archivedInApp() }
            // B's cleanup finds every session archived, and waits for A's turn to end.
            val archiveB = assertNotNull(service.archive(service.row("b"), true))
            waitFor { "b" in service.archivedInApp() }
            delay(200)
            service.archive(service.row("a"), false)?.join()

            agent.finishOf("a").complete(Unit)
            withTimeout(10_000) { archiveB.join() }
            waitFor { chatA.state.value.status == ChatStatus.READY }
            assertEquals(0, agent.kills.get())
            assertFalse(ws.id in released)
        }

    @Test
    fun aWorkstreamWaitsForItsBuildBeforeItsDevicesStop() =
        runBlocking {
            val agent = FakeAgent()
            val service = service(agent)
            val ws = service.workstream("gated")
            val clone = File(ws.dir, ws.repos.single().name)
            val go = File(tmp, "go")
            File(clone, ".git-hooks").mkdirs()
            File(clone, ".git-hooks/pre-push").writeText("#!/bin/bash\nwhile [ ! -f '${go.absolutePath}' ]; do sleep 0.1; done\n")
            agent.sessions["g"] = ws.dir
            service.refresh()
            val gate = service.buildGateAt(clone)
            gate.start()
            waitFor { gate.stateNow() is GateState.Running }

            val cleanup = assertNotNull(service.archive(service.row("g"), true))
            delay(500)
            assertFalse(ws.id in released, "stopped under a running build")
            assertTrue(go.createNewFile())
            withTimeout(10_000) { cleanup.join() }
            assertTrue(ws.id in released)
        }

    @Test
    fun theLastClickWinsWhenArchiveAndUnarchiveCrossEachOther() =
        runBlocking {
            // The agent's own archive, slow to archive: the unarchive must still be what stays.
            val agent = FakeAgent(ownArchive = true).apply { sessions["s1"] = tmp.absolutePath }
            agent.archiveMillis = 400
            val service = service(agent)
            service.refresh()
            val first = assertNotNull(service.archive(service.row(), true))
            delay(50)
            assertNotNull(service.archive(service.row(), false)).join()
            first.join()
            assertEquals(false, agent.archived["s1"])
            assertFalse(service.row().archived)

            // Three clicks: the third holds, and the list never shows the second's state at the end.
            agent.archiveMillis = 0
            val a = assertNotNull(service.archive(service.row(), true))
            val b = assertNotNull(service.archive(service.row(), false))
            val c = assertNotNull(service.archive(service.row(), true))
            listOf(a, b, c).forEach { it.join() }
            assertEquals(true, agent.archived["s1"])
            assertTrue(service.row().archived)
        }

    @Test
    fun aSessionTheAgentDoesNotListYetCountsOnceArchived() =
        runBlocking {
            val agent = FakeAgent()
            val service = service(agent)
            val ws = service.workstream("unlisted")
            // A chat whose session the agent hasn't listed yet.
            val fresh = assertNotNull(service.chat(ClaudeCodeService.WORKSPACE_KEY + ws.id))
            agent.finishOf("fresh-1").complete(Unit)
            fresh.send("hello")
            waitFor { fresh.state.value.sessionId == "fresh-1" && fresh.state.value.status == ChatStatus.READY }
            agent.sessions["listed"] = ws.dir
            service.refresh()

            assertNotNull(service.archive(service.row("fresh-1"), true)).join()
            assertFalse(ws.id in released, "the listed session still works there")
            assertNotNull(service.archive(service.row("listed"), true)).join()
            assertTrue(ws.id in released)
        }

    @Test
    fun aChatThatNeverStartedDoesNotKeepAWorkstreamsDevices() =
        runBlocking {
            val agent = FakeAgent()
            val service = service(agent)
            val ws = service.workstream("opened")
            // Opening the workstream's row makes a chat there, which nothing was sent to.
            assertNotNull(service.chat(ClaudeCodeService.WORKSPACE_KEY + ws.id))
            agent.sessions["only"] = ws.dir
            service.refresh()

            assertNotNull(service.archive(service.row("only"), true)).join()
            assertTrue(ws.id in released)
        }

    @Test
    fun aMessageWhileTheBuildRunsKeepsTheWorkstreamsDevices() =
        runBlocking {
            val agent = FakeAgent()
            val service = service(agent)
            val ws = service.workstream("busy-gate")
            val clone = File(ws.dir, ws.repos.single().name)
            val go = File(tmp, "go-busy")
            File(clone, ".git-hooks").mkdirs()
            File(clone, ".git-hooks/pre-push").writeText("#!/bin/bash\nwhile [ ! -f '${go.absolutePath}' ]; do sleep 0.1; done\n")
            agent.sessions["g"] = ws.dir
            service.refresh()
            val chat = assertNotNull(service.chat(service.row("g").key))
            agent.finishOf("g").complete(Unit)
            chat.send("hello")
            waitFor { chat.state.value.status == ChatStatus.READY }
            val gate = service.buildGateAt(clone)
            gate.start()
            waitFor { gate.stateNow() is GateState.Running }

            val cleanup = assertNotNull(service.archive(service.row("g"), true))
            // Stopped, the chat's cleanup waits on the build.
            waitFor { agent.kills.get() == 1 }
            delay(200)
            // Still archived, the chat takes a message: the user is back in the workstream.
            chat.send("one more thing")
            waitFor { agent.starts.get() == 2 }
            assertTrue(go.createNewFile())
            withTimeout(10_000) { cleanup.join() }
            assertFalse(ws.id in released, "stopped the devices of a chat the user went back to")
        }

    @Test
    fun aSessionArchivedByFreeingItsWorkstreamDoesNotBlockALaterCleanup() =
        runBlocking {
            val agent = FakeAgent()
            val service = service(agent)
            val ws = service.workstream("freed")
            agent.sessions["b"] = ws.dir
            service.refresh()
            val chat = assertNotNull(service.chat(service.row("b").key))
            agent.finishOf("b").complete(Unit)
            chat.send("hello")
            waitFor { chat.state.value.status == ChatStatus.READY }
            assertEquals(listOf(ws.id), service.cleanUp(listOf(ws)).map { it.id })
            assertTrue("b" in service.archivedInApp())
            released.clear()

            // A session that came later, archived: B's earlier message is no sign the user is back.
            agent.sessions["c"] = ws.dir
            service.refresh()
            assertNotNull(service.archive(service.row("c"), true)).join()
            assertTrue(ws.id in released)
        }

    @Test
    fun anOpenChatTheAgentDoesNotListYetShowsArchived() =
        runBlocking {
            val agent = FakeAgent()
            val service = service(agent)
            val ws = service.workstream("unlisted-row")
            val fresh = assertNotNull(service.chat(ClaudeCodeService.WORKSPACE_KEY + ws.id))
            agent.finishOf("fresh-1").complete(Unit)
            fresh.send("hello")
            waitFor { fresh.state.value.sessionId == "fresh-1" && fresh.state.value.status == ChatStatus.READY }
            // The list learns of the session in the background, after the chat does.
            waitFor { service.rows.value.any { it.sessionId == "fresh-1" } }

            val cleanup = assertNotNull(service.archive(service.row("fresh-1"), true))
            assertTrue(service.row("fresh-1").archived)
            cleanup.join()
            val row = service.row("fresh-1")
            assertTrue(row.archived)
            assertTrue(row.userArchived, "can be brought back")

            assertNotNull(service.archive(row, false)).join()
            assertFalse(service.row("fresh-1").archived)
        }

    /** The row of [workspace] once no session is left in it. */
    private fun ClaudeCodeService.workspaceRow(workspace: AgentWorkspace) = rows.value.single { it.key == ClaudeCodeService.WORKSPACE_KEY + workspace.id }

    @Test
    fun anArchivedWorkstreamStaysArchivedAfterItsAgentDeletesItsSessions() =
        runBlocking {
            val agent = FakeAgent()
            val service = service(agent)
            val workspace = service.workstream("old")
            agent.sessions["s1"] = workspace.dir
            service.refresh()

            assertNotNull(service.archive(service.row(), true)).join()
            assertNotNull(service.agentWorkspaces.get(workspace.id)?.archivedAt)

            // Claude Code deletes a session's file after 30 days: only the workstream is left.
            agent.sessions.remove("s1")
            service.refresh()
            val row = service.workspaceRow(workspace)
            assertTrue(row.archived)
            assertTrue(row.userArchived)
        }

    @Test
    fun bringingASessionBackBringsItsWorkstreamBack() =
        runBlocking {
            val agent = FakeAgent()
            val service = service(agent)
            val workspace = service.workstream("back")
            agent.sessions["s1"] = workspace.dir
            service.refresh()

            assertNotNull(service.archive(service.row(), true)).join()
            assertNotNull(service.agentWorkspaces.get(workspace.id)?.archivedAt)
            assertNotNull(service.archive(service.row(), false)).join()
            assertNull(service.agentWorkspaces.get(workspace.id)?.archivedAt)
        }

    @Test
    fun aWorkstreamWithOneSessionStillListedIsNotArchived() =
        runBlocking {
            val agent = FakeAgent()
            val service = service(agent)
            val workspace = service.workstream("half")
            agent.sessions["s1"] = workspace.dir
            agent.sessions["s2"] = workspace.dir
            service.refresh()

            assertNotNull(service.archive(service.row("s1"), true)).join()
            assertNull(service.agentWorkspaces.get(workspace.id)?.archivedAt)
        }

    @Test
    fun aWorkstreamArchivedBeforeThisVersionIsRecordedOnTheNextRefresh() =
        runBlocking<Unit> {
            val agent = FakeAgent()
            val service = service(agent)
            val workspace = service.workstream("before")
            agent.sessions["s1"] = workspace.dir
            service.agentWorkspaces.updatePreferences { it.copy(archivedSessions = setOf("s1")) }

            service.refresh()
            assertNotNull(service.agentWorkspaces.get(workspace.id)?.archivedAt)
        }

    @Test
    fun aWorkstreamNeverOpenedIsNotArchived() =
        runBlocking {
            val service = service(FakeAgent())
            val workspace = service.workstream("new")
            service.refresh()

            assertNull(service.agentWorkspaces.get(workspace.id)?.archivedAt)
            assertFalse(service.workspaceRow(workspace).archived)
        }

    @Test
    fun aWorkstreamNoSessionIsLeftInCanBeArchivedAndBroughtBack() =
        runBlocking {
            val service = service(FakeAgent())
            val workspace = service.workstream("leftover")

            assertNotNull(service.archive(service.workspaceRow(workspace), true)).join()
            assertTrue(service.workspaceRow(workspace).archived)
            // Read again from disk, as after a restart.
            val restarted = service(FakeAgent())
            restarted.refresh()
            assertTrue(restarted.workspaceRow(workspace).userArchived)

            assertNotNull(restarted.archive(restarted.workspaceRow(workspace), false)).join()
            assertFalse(restarted.workspaceRow(workspace).archived)
            assertNull(restarted.agentWorkspaces.get(workspace.id)?.archivedAt)
        }
}
