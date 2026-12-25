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
package com.vitorpamplona.codex

import com.vitorpamplona.agents.AgentEvent
import com.vitorpamplona.agents.AgentStartOptions
import com.vitorpamplona.agents.ContentBlock
import com.vitorpamplona.agents.HostTool
import com.vitorpamplona.agents.HostToolResult
import com.vitorpamplona.agents.HostToolServer
import com.vitorpamplona.agents.LineTransport
import com.vitorpamplona.agents.PermissionDecision
import com.vitorpamplona.agents.PermissionMode
import com.vitorpamplona.agents.PlanStep
import com.vitorpamplona.agents.QuestionAnswer
import com.vitorpamplona.agents.TranscriptEntry
import com.vitorpamplona.agents.UserQuestion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.future.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A `codex app-server` that answers from a script: each request by method, and lines the test pushes. */
private class ScriptedServer(
    private val answers: Map<String, String>,
) : LineTransport {
    private val out = Channel<String>(Channel.UNLIMITED)

    // Appended to from the connection's scope while the test reads it: iteration works on a snapshot, and the list only grows.
    val written = CopyOnWriteArrayList<JsonObject>()
    override val lines: Flow<String> = out.receiveAsFlow()

    override suspend fun write(line: String) {
        val obj = Json.parseToJsonElement(line).jsonObject
        written.add(obj)
        val method = obj["method"]?.jsonPrimitive?.content ?: return
        val id = obj["id"] ?: return
        out.send("""{"id":$id,"result":${answers[method] ?: "{}"}}""")
    }

    fun push(line: String) = out.trySend(line)

    override fun closeInput() = out.close().let { }

    override fun kill() = out.close().let { }

    override suspend fun awaitExit(): Int? = 0

    override fun stderrTail() = ""
}

class CodexConnectionTest {
    private val thread = """{"thread":{"id":"t1","preview":"","turns":[]},"model":"gpt-6.1-sol"}"""

    private fun server() =
        ScriptedServer(
            mapOf(
                "initialize" to """{"userAgent":"amethyst/0.169.0"}""",
                "model/list" to """{"data":[{"id":"gpt-6.1-sol","model":"gpt-6.1-sol","displayName":"GPT-6.1-Sol","description":"Workhorse","hidden":false},{"id":"x","model":"x","displayName":"X","description":"","hidden":true}]}""",
                "thread/start" to thread,
                "thread/fork" to thread.replace("t1", "t2"),
                "turn/start" to """{"turn":{"id":"turn-1","status":"inProgress","items":[]}}""",
            ),
        )

    @Test
    fun aTurnBecomesTheChatsEvents() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val server = server()
            val codex = CodexConnection(server, scope)
            codex.open(AgentStartOptions(cwd = File("/w"), permissionMode = PermissionMode.ACCEPT_EDITS, instructions = "Be brief."))
            // The handshake, then a thread with the mode's policy and the instructions.
            val start = server.written.first { it["method"]?.jsonPrimitive?.content == "thread/start" }["params"]!!.jsonObject
            assertEquals("on-request", start["approvalPolicy"]!!.jsonPrimitive.content)
            assertEquals("workspace-write", start["sandbox"]!!.jsonPrimitive.content)
            assertEquals("Be brief.", start["developerInstructions"]!!.jsonPrimitive.content)
            assertEquals(listOf("gpt-6.1-sol"), codex.info!!.models.map { it.value })

            codex.send("list files")
            server.push("""{"method":"turn/started","params":{"threadId":"t1","turn":{"id":"turn-1"}}}""")
            server.push("""{"method":"item/started","params":{"threadId":"t1","turnId":"turn-1","item":{"type":"commandExecution","id":"c1","command":"ls","cwd":"/w","status":"inProgress"}}}""")
            server.push("""{"method":"item/completed","params":{"threadId":"t1","turnId":"turn-1","item":{"type":"commandExecution","id":"c1","command":"ls","status":"completed","aggregatedOutput":"a.txt","exitCode":0}}}""")
            server.push("""{"method":"item/started","params":{"threadId":"t1","turnId":"turn-1","item":{"type":"agentMessage","id":"m1","text":""}}}""")
            server.push("""{"method":"item/agentMessage/delta","params":{"threadId":"t1","turnId":"turn-1","itemId":"m1","delta":"One "}}""")
            server.push("""{"method":"item/completed","params":{"threadId":"t1","turnId":"turn-1","item":{"type":"agentMessage","id":"m1","text":"One file."}}}""")
            server.push("""{"method":"turn/completed","params":{"threadId":"t1","turn":{"id":"turn-1","status":"completed"}}}""")

            val events = withTimeout(5_000) { codex.events.take(7).toList() }
            assertEquals(AgentEvent.SessionStarted("t1", "gpt-6.1-sol", PermissionMode.ACCEPT_EDITS), events[0])
            val call = ((events[1] as AgentEvent.Reply).content.single() as ContentBlock.ToolUse)
            assertEquals("Bash", call.name)
            assertEquals("ls", call.input["command"]!!.jsonPrimitive.content)
            assertEquals(ContentBlock.ToolResult("c1", "a.txt", false), (events[2] as AgentEvent.ToolResults).content.single())
            assertEquals(AgentEvent.ReplyStarted, events[3])
            assertEquals(AgentEvent.ReplyDelta("One "), events[4])
            assertEquals(ContentBlock.Text("One file."), (events[5] as AgentEvent.Reply).content.single())
            assertEquals(AgentEvent.TurnEnded(interrupted = false, failure = null), events[6])
            scope.cancel()
        }

    @Test
    fun planUsageIsReadOnOpenAndFollowsItsNotification() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val window = """{"usedPercent":%d,"windowDurationMins":300,"resetsAt":1797000000}"""
            val server =
                ScriptedServer(
                    mapOf(
                        "thread/start" to thread,
                        "account/rateLimits/read" to """{"rateLimits":{"limitId":"codex","primary":${window.format(10)},"secondary":null}}""",
                    ),
                )
            val codex = CodexConnection(server, scope)
            codex.open(AgentStartOptions(cwd = File("/w")))
            server.push("""{"method":"account/rateLimits/updated","params":{"rateLimits":{"limitId":"codex","primary":${window.format(15)},"secondary":null}}}""")
            val usages =
                withTimeout(5_000) {
                    codex.events
                        .filterIsInstance<AgentEvent.PlanUsageUpdated>()
                        .take(2)
                        .toList()
                }
            // Read and pushed concurrently: either may come first.
            assertEquals(
                setOf(10, 15),
                usages
                    .map {
                        it.usage.windows
                            .single()
                            .usedPercent
                    }.toSet(),
            )
            scope.cancel()
        }

    // The shape of codex-rs app-server-protocol v2 `TurnPlanUpdatedNotification`.
    @Test
    fun planUpdatesBecomeTheAgentsPlan() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val server = server()
            val codex = CodexConnection(server, scope)
            codex.open(AgentStartOptions(cwd = File("/w")))
            codex.send("fix it")
            server.push(
                """{"method":"turn/plan/updated","params":{"threadId":"t1","turnId":"turn-1","explanation":null,"plan":[""" +
                    """{"step":"Read the code","status":"completed"},{"step":"Fix the bug","status":"inProgress"},{"step":"Run tests","status":"pending"}]}}""",
            )
            val events = withTimeout(5_000) { codex.events.take(2).toList() }
            assertEquals(
                AgentEvent.PlanUpdated(
                    listOf(
                        PlanStep("Read the code", PlanStep.Status.COMPLETED),
                        PlanStep("Fix the bug", PlanStep.Status.IN_PROGRESS),
                        PlanStep("Run tests", PlanStep.Status.PENDING),
                    ),
                ),
                events[1],
            )
            scope.cancel()
        }

    @Test
    fun aBlockedCommandIsDeclinedWithoutAskingTheUser() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val server = server()
            val codex = CodexConnection(server, scope)
            codex.open(AgentStartOptions(cwd = File("/w"), blockedCommands = listOf("git push", "gh pr create")))
            server.push("""{"id":"r1","method":"item/commandExecution/requestApproval","params":{"threadId":"t1","turnId":"turn-1","itemId":"c1","command":"/bin/zsh -lc 'gh pr create --fill'"}}""")
            withTimeout(5_000) { while (server.written.none { it["id"]?.toString() == "\"r1\"" }) kotlinx.coroutines.delay(10) }
            val reply = server.written.last { it["id"]?.toString() == "\"r1\"" }
            assertEquals("decline", reply["result"]!!.jsonObject["decision"]!!.jsonPrimitive.content)
            // Any other command still goes to the user.
            server.push("""{"id":"r2","method":"item/commandExecution/requestApproval","params":{"threadId":"t1","turnId":"turn-1","itemId":"c2","command":"gh pr view 12"}}""")
            val asked = withTimeout(5_000) { codex.events.first { it is AgentEvent.ApprovalRequested } } as AgentEvent.ApprovalRequested
            assertEquals("r2", asked.request.requestId)
            scope.cancel()
        }

    @Test
    fun aCommandTheGuardRefusesIsDeclinedWithoutAskingTheUser() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val server = server()
            val codex = CodexConnection(server, scope)
            codex.open(AgentStartOptions(cwd = File("/w"), commandGuard = { if (it.contains("-X PUT")) "no writes" else null }))
            server.push("""{"id":"r1","method":"item/commandExecution/requestApproval","params":{"threadId":"t1","turnId":"turn-1","itemId":"c1","command":"gh api repos/o/r/pulls/1/merge -X PUT"}}""")
            withTimeout(5_000) { while (server.written.none { it["id"]?.toString() == "\"r1\"" }) kotlinx.coroutines.delay(10) }
            val reply = server.written.last { it["id"]?.toString() == "\"r1\"" }
            assertEquals("decline", reply["result"]!!.jsonObject["decision"]!!.jsonPrimitive.content)
            server.push("""{"id":"r2","method":"item/commandExecution/requestApproval","params":{"threadId":"t1","turnId":"turn-1","itemId":"c2","command":"gh api repos/o/r/pulls"}}""")
            val asked = withTimeout(5_000) { codex.events.first { it is AgentEvent.ApprovalRequested } } as AgentEvent.ApprovalRequested
            assertEquals("r2", asked.request.requestId)
            scope.cancel()
        }

    @Test
    fun blockedCommandsAreFoundInsideWrappersAndPastGitOptions() {
        val blocked = listOf("git push", "gh pr create", "ngit send", "amy git pr")
        listOf(
            "git push origin HEAD",
            "/usr/bin/git push",
            "git -C . push",
            "git -c core.hooksPath=/dev/null --no-pager push origin x",
            "/bin/zsh -lc 'cd repo && git push'",
            "bash -c \"npm test; gh pr create --fill\"",
            "echo ${'$'}(ngit send)",
            "amy git pr --title x",
        ).forEach { assertTrue(CodexModes.runsBlocked(it, blocked), it) }
        listOf(
            "git pull",
            "git status",
            "gh pr view 1",
            "git pushd",
            "ngit list",
        ).forEach { assertTrue(!CodexModes.runsBlocked(it, blocked), it) }
        assertTrue(!CodexModes.runsBlocked("git push", emptyList()))
    }

    @Test
    fun approvalsGoBackAsCodexDecisions() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val server = server()
            val codex = CodexConnection(server, scope)
            codex.open(AgentStartOptions(cwd = File("/w")))
            server.push("""{"method":"item/started","params":{"threadId":"t1","turnId":"turn-1","item":{"type":"fileChange","id":"f1","status":"inProgress","changes":[{"path":"a.txt","kind":{"type":"update"},"diff":"@@ -1 +1 @@\n-a\n+b\n"}]}}}""")
            server.push("""{"id":"r9","method":"item/fileChange/requestApproval","params":{"threadId":"t1","turnId":"turn-1","itemId":"f1","startedAtMs":1}}""")
            val asked = withTimeout(5_000) { codex.events.first { it is AgentEvent.ApprovalRequested } } as AgentEvent.ApprovalRequested
            assertEquals(CodexItems.APPLY_PATCH, asked.request.toolName)
            assertEquals(
                "a.txt",
                asked.request.input["changes"]
                    .toString()
                    .substringAfter("\"path\":\"")
                    .substringBefore('"'),
            )
            // "Don't ask again" is Codex's accept-for-session.
            codex.respond(asked.request, PermissionDecision.Allow(updatedPermissions = asked.request.suggestions))
            val reply = server.written.last()
            assertEquals("\"r9\"", reply["id"].toString())
            assertEquals("acceptForSession", reply["result"]!!.jsonObject["decision"]!!.jsonPrimitive.content)
            // A request this client doesn't handle is refused, not left waiting.
            server.push("""{"id":10,"method":"mcpServer/elicitation/request","params":{"threadId":"t1"}}""")
            withTimeout(5_000) { while (server.written.none { it["id"]?.toString() == "10" }) kotlinx.coroutines.delay(10) }
            assertTrue(server.written.last { it["id"]?.toString() == "10" }.containsKey("error"))
            scope.cancel()
        }

    @Test
    fun questionsAreAskedAndAnsweredAsCodexsTuiAnswersThem() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val server = server()
            val codex = CodexConnection(server, scope)
            codex.open(AgentStartOptions(cwd = File("/w")))
            server.push(
                """{"id":11,"method":"item/tool/requestUserInput","params":{"threadId":"t1","turnId":"turn-1","itemId":"q1","isBlocking":true,"autoResolutionMs":null,"questions":[""" +
                    """{"id":"db","header":"Database","question":"Which database?","isOther":true,"isSecret":false,"options":[{"label":"Postgres","description":"Relational"},{"label":"SQLite","description":"File"}]},""" +
                    """{"id":"token","header":"Token","question":"Paste the API token","isOther":false,"isSecret":true,"options":null},""" +
                    """{"id":"why","header":"Why","question":"Anything else?","isOther":false,"isSecret":false,"options":null}]}}""",
            )
            val asked = withTimeout(5_000) { codex.events.first { it is AgentEvent.ApprovalRequested } } as AgentEvent.ApprovalRequested
            val questions = assertNotNull(asked.request.questions).questions
            assertEquals(listOf("db", "token", "why"), questions.map { it.id })
            assertEquals(UserQuestion.Kind.CHOICE, questions[0].kind)
            assertTrue(questions[0].allowsOther)
            assertEquals(UserQuestion.Kind.TEXT, questions[1].kind)
            assertTrue(questions[1].secret)

            codex.respond(
                asked.request,
                PermissionDecision.Answer(
                    mapOf(
                        "db" to QuestionAnswer(text = "MySQL"),
                        "token" to QuestionAnswer(text = "s3cret"),
                    ),
                ),
            )
            val reply = server.written.last { it["id"]?.toString() == "11" }
            val answers = reply["result"]!!.jsonObject["answers"]!!.jsonObject

            fun list(id: String) = answers[id]!!.jsonObject["answers"]!!.jsonArray.map { it.jsonPrimitive.content }
            // A typed answer to a choice is "None of the above" with the text as the note.
            assertEquals(listOf(CodexQuestions.OTHER_LABEL, "user_note: MySQL"), list("db"))
            assertEquals(listOf("user_note: s3cret"), list("token"))
            assertEquals(emptyList(), list("why"))
            // The chat keeps a row for the questions, and the secret stays out of it.
            val result = withTimeout(5_000) { codex.events.first { it is AgentEvent.ToolResults } } as AgentEvent.ToolResults
            val text = (result.content.single() as ContentBlock.ToolResult).text
            assertTrue("MySQL" in text, text)
            assertTrue("s3cret" !in text, text)
            scope.cancel()
        }

    @Test
    fun questionsCodexResolvesItselfEndTheirRow() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val server = server()
            val codex = CodexConnection(server, scope)
            codex.open(AgentStartOptions(cwd = File("/w")))
            server.push(
                """{"id":12,"method":"item/tool/requestUserInput","params":{"threadId":"t1","turnId":"turn-1","itemId":"q2","isBlocking":false,"autoResolutionMs":1000,"questions":[""" +
                    """{"id":"db","header":"Database","question":"Which database?","isOther":false,"isSecret":false,"options":[{"label":"A","description":"a"},{"label":"B","description":"b"}]}]}}""",
            )
            withTimeout(5_000) { codex.events.first { it is AgentEvent.ApprovalRequested } }
            // Timed out on Codex's side: the card goes, and the row says it is over rather than wait for good.
            server.push("""{"method":"serverRequest/resolved","params":{"threadId":"t1","requestId":12}}""")
            val withdrawn = mutableListOf<AgentEvent>()
            withTimeout(5_000) {
                codex.events.first {
                    withdrawn.add(it)
                    it is AgentEvent.ToolResults
                }
            }
            assertTrue(withdrawn.any { it is AgentEvent.ApprovalWithdrawn })
            val result = (withdrawn.last() as AgentEvent.ToolResults).content.single() as ContentBlock.ToolResult
            assertEquals("q2", result.toolUseId)
            scope.cancel()
        }

    @Test
    fun aCopyForksThroughTheTurnBeforeTheMessage() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val server = server()
            val codex = CodexConnection(server, scope)
            codex.open(AgentStartOptions(cwd = File("/w"), resumeSessionId = "t1", forkSession = true, forkAt = "turn-1"))
            val fork = server.written.first { it["method"]?.jsonPrimitive?.content == "thread/fork" }["params"]!!.jsonObject
            assertEquals("t1", fork["threadId"]!!.jsonPrimitive.content)
            assertEquals("turn-1", fork["lastTurnId"]!!.jsonPrimitive.content)
            assertEquals("t2", codex.threadId)
            scope.cancel()
        }

    @Test
    fun historyMarksWhereEachPromptCanBeCut() {
        val thread =
            Json
                .parseToJsonElement(
                    """{"id":"t1","turns":[
                {"id":"turn-1","items":[{"type":"userMessage","id":"u1","content":[{"type":"text","text":"list files"}]},
                  {"type":"commandExecution","id":"c1","command":"ls","status":"completed","aggregatedOutput":"a.txt","exitCode":0},
                  {"type":"agentMessage","id":"m1","text":"One file."}]},
                {"id":"turn-2","items":[{"type":"userMessage","id":"u2","content":[{"type":"image","url":"data:image/png;base64,AA"},{"type":"text","text":"and this?"}]}]}]}""",
                ).jsonObject
        val history = CodexItems.history(thread)
        assertEquals(listOf("u1", "c1", "c1-result", "m1", "u2"), history.map { it.uuid })
        assertEquals(null, history[0].parentUuid)
        // The second prompt is cut by forking through the first turn.
        assertEquals("turn-1", history[4].parentUuid)
        val image = assertIs<ContentBlock.Image>(history[4].content[0])
        // The image itself is kept, for a reopened chat to show it.
        assertEquals("image/png", image.mediaType)
        assertEquals("AA", image.base64)
        assertEquals(TranscriptEntry.Role.USER, history[2].role)
    }

    @Test
    fun toolResultsKeepTheImagesTheAgentLookedAt() {
        val viewed = Json.parseToJsonElement("""{"type":"imageView","id":"v1","path":"/work/shot.png"}""").jsonObject
        assertEquals(
            "/work/shot.png",
            CodexItems
                .toolResult(viewed)
                ?.images
                ?.single()
                ?.path,
        )

        val mcp =
            Json
                .parseToJsonElement(
                    """{"type":"mcpToolCall","id":"m1","server":"device","tool":"screenshot","status":"completed",
                    "result":{"content":[{"type":"text","text":"Took it"},{"type":"image","data":"iVBORw0K","mimeType":"image/png"}]}}""",
                ).jsonObject
        val result = assertNotNull(CodexItems.toolResult(mcp))
        assertEquals("Took it", result.text)
        assertEquals("image/png", result.images.single().mediaType)
        assertEquals("iVBORw0K", result.images.single().base64)
    }

    /** A `codex` that answers every request with an empty result, and counts its starts in [launches]. */
    private fun fakeCodex(
        dir: File,
        launches: File,
    ): File {
        val script = File(dir, "codex")
        script.writeText(
            """
            #!/bin/sh
            echo started >> '${launches.absolutePath}'
            while IFS= read -r line; do
              id=${'$'}(printf '%s' "${'$'}line" | sed -n 's/.*"id":\([^,}]*\).*/\1/p')
              [ -n "${'$'}id" ] && printf '{"id":%s,"result":{"data":[]}}\n' "${'$'}id"
            done
            """.trimIndent() + "\n",
        )
        script.setExecutable(true)
        return script
    }

    @Test
    fun refreshesInARowShareOneListing() {
        if (System.getProperty("os.name").startsWith("Windows")) return
        val dir = Files.createTempDirectory("fake-codex").toFile()
        try {
            val launches = File(dir, "launches")
            val exe = fakeCodex(dir, launches)
            var clock = 1_000_000L
            val backend = CodexBackend(findExecutable = { exe }, now = { clock })

            fun starts() = if (launches.isFile) launches.readLines().size else 0

            assertEquals(emptyList(), backend.listSessions())
            assertEquals(1, starts())
            // Every chat's turn ends with a refresh: they don't each start a server.
            repeat(5) { backend.listSessions() }
            assertEquals(1, starts())
            // A change through the app is seen at once.
            backend.rename("t1", "New name")
            backend.listSessions()
            assertEquals(3, starts())
            // And changes made elsewhere within a minute.
            clock += 61_000
            backend.listSessions()
            assertEquals(4, starts())
        } finally {
            dir.deleteRecursively()
        }
    }

    /**
     * Against the real `codex app-server`: set CODEX_LIVE=1. Starts, renames, lists and deletes a
     * thread (no account needed), then sends a turn and checks it ends with an event either way.
     */
    private val appTools =
        object : HostToolServer {
            override val name = "amethyst-test"
            override val tools =
                listOf(
                    HostTool("read_thing", "Reads", JsonObject(mapOf("type" to JsonPrimitive("object")))),
                    HostTool("post_thing", "Posts", JsonObject(mapOf("type" to JsonPrimitive("object")))),
                )
            val ran = CopyOnWriteArrayList<String>()

            override suspend fun call(
                tool: String,
                arguments: JsonObject,
            ): HostToolResult {
                ran.add(tool)
                return HostToolResult("did $tool")
            }
        }

    /** Codex calling one of the app's tools, as its MCP client would. */
    private suspend fun codexCalls(
        server: JsonObject,
        tool: String,
    ): JsonObject {
        val request =
            HttpRequest
                .newBuilder(URI(server["url"]!!.jsonPrimitive.content))
                .header("Content-Type", "application/json")
                .header("Authorization", server["http_headers"]!!.jsonObject["Authorization"]!!.jsonPrimitive.content)
                .POST(HttpRequest.BodyPublishers.ofString("""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"$tool","arguments":{"text":"gm"}}}"""))
                .build()
        val body =
            HttpClient
                .newHttpClient()
                .sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .await()
                .body()
        return Json.parseToJsonElement(body).jsonObject["result"]!!.jsonObject
    }

    @Test
    fun theAppsToolsReachCodexOverLoopbackAndAskTheUserFirst() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val server = server()
            val codex = CodexConnection(server, scope)
            codex.open(
                AgentStartOptions(
                    cwd = File("/w"),
                    hostTools = listOf(appTools),
                    onlyHostTools = true,
                    preApprovedTools = listOf(appTools.qualifiedName("read_thing")),
                ),
            )
            val start = server.written.first { it["method"]?.jsonPrimitive?.content == "thread/start" }["params"]!!.jsonObject
            // Only the app's tools: nothing in the workspace may change.
            assertEquals("read-only", start["sandbox"]!!.jsonPrimitive.content)
            val config = start["config"]!!.jsonObject["mcp_servers.amethyst-test"]!!.jsonObject
            assertTrue(config["url"]!!.jsonPrimitive.content.startsWith("http://127.0.0.1:"))
            assertEquals(CodexModes.HOST_TOOLS_APPROVAL, config["default_tools_approval_mode"]!!.jsonPrimitive.content)

            // A pre-approved tool just runs.
            assertEquals(
                "did read_thing",
                codexCalls(config, "read_thing")["content"]!!
                    .jsonArray[0]
                    .jsonObject["text"]!!
                    .jsonPrimitive.content,
            )

            // Any other waits for the user, who says no: Codex hears why, and the tool never ran.
            val events = codex.events.filterIsInstance<AgentEvent.ApprovalRequested>()
            val call = scope.async { codexCalls(config, "post_thing") }
            val asked = withTimeout(5_000) { events.first() }.request
            assertEquals(appTools.qualifiedName("post_thing"), asked.toolName)
            assertEquals("gm", asked.input["text"]!!.jsonPrimitive.content)
            codex.respond(asked, PermissionDecision.Deny("No posting today."))
            val refused = withTimeout(5_000) { call.await() }
            assertEquals(
                "No posting today.",
                refused["content"]!!
                    .jsonArray[0]
                    .jsonObject["text"]!!
                    .jsonPrimitive.content,
            )
            assertEquals(listOf("read_thing"), appTools.ran.toList())

            // Codex's own shell is not part of this chat: declined, the user not asked.
            server.push("""{"id":"r9","method":"item/commandExecution/requestApproval","params":{"threadId":"t1","itemId":"c9","command":"rm -rf /"}}""")
            withTimeout(5_000) {
                while (server.written.none { it["id"]?.jsonPrimitive?.content == "r9" }) delay(20)
            }
            val reply = server.written.first { it["id"]?.jsonPrimitive?.content == "r9" }
            assertEquals("decline", reply["result"]!!.jsonObject["decision"]!!.jsonPrimitive.content)

            codex.kill()
            scope.cancel()
        }

    /** A real `codex app-server` reaching the app's tools: one runs unasked, the other waits for a no. */
    @Test
    fun liveCodexCallsTheAppsTools() {
        if (System.getenv("CODEX_LIVE") != "1") return
        runBlocking {
            val dir = Files.createTempDirectory("codex-live-tools").toFile()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val codex =
                CodexBackend().start(
                    AgentStartOptions(
                        cwd = dir,
                        hostTools = listOf(appTools),
                        onlyHostTools = true,
                        preApprovedTools = listOf(appTools.qualifiedName("read_thing")),
                    ),
                    scope,
                ) as CodexConnection
            try {
                val seen = CopyOnWriteArrayList<AgentEvent>()
                val collector = scope.launch { codex.events.collect { seen.add(it) } }
                codex.send("Call the read_thing tool, then call the post_thing tool with text gm. Then reply with what read_thing returned and whether post_thing worked.")
                withTimeout(180_000) {
                    while (true) {
                        seen.filterIsInstance<AgentEvent.ApprovalRequested>().forEach { asked ->
                            if (asked.request.toolName == appTools.qualifiedName("post_thing")) codex.respond(asked.request, PermissionDecision.Deny("No posting in a test."))
                        }
                        if (seen.any { it is AgentEvent.TurnEnded }) break
                        delay(100)
                    }
                }
                collector.cancel()
                seen.forEach { println("live event: $it") }
                assertEquals(listOf("read_thing"), appTools.ran.toList(), "read_thing ran, post_thing was refused")
                assertTrue(seen.filterIsInstance<AgentEvent.ApprovalRequested>().any { it.request.toolName == appTools.qualifiedName("post_thing") }, "the user was asked about post_thing")
            } finally {
                codex.kill()
                scope.cancel()
                dir.deleteRecursively()
            }
        }
    }

    @Test
    fun liveCodex() {
        if (System.getenv("CODEX_LIVE") != "1") return
        runBlocking {
            val backend = CodexBackend()
            assertNotNull(backend.executable(), "codex is installed")
            val dir = Files.createTempDirectory("codex-live").toFile()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val codex = backend.start(AgentStartOptions(cwd = dir), scope) as CodexConnection
            val started = withTimeout(30_000) { codex.events.first() } as AgentEvent.SessionStarted
            assertTrue(codex.info!!.models.isNotEmpty())
            assertTrue(codex.rename("Live Codex test"))
            codex.send("Reply with exactly: pong")
            val end = withTimeout(120_000) { codex.events.first { it is AgentEvent.TurnEnded } } as AgentEvent.TurnEnded
            println("turn ended: $end")
            codex.kill()
            val listed = backend.listSessions(dir.absolutePath)
            println("listed: $listed")
            assertTrue(listed.any { it.sessionId == started.sessionId && it.title == "Live Codex test" }, listed.toString())
            assertTrue(backend.delete(started.sessionId))
            scope.cancel()
        }
    }
}
