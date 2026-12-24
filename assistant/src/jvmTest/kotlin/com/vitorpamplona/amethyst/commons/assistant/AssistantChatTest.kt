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

import com.vitorpamplona.agents.HostTool
import com.vitorpamplona.agents.HostToolResult
import com.vitorpamplona.agents.HostToolServer
import com.vitorpamplona.amethyst.commons.claudecode.ChatCompletionsApi
import com.vitorpamplona.amethyst.commons.claudecode.OnlineAgentBackend
import com.vitorpamplona.amethyst.commons.claudecode.OnlineSessionStore
import com.vitorpamplona.amethyst.commons.claudecode.ReadingToolServer
import com.vitorpamplona.amethyst.commons.claudecode.SocialToolServer
import com.vitorpamplona.amethyst.commons.claudecode.UndoLog
import com.vitorpamplona.amethyst.commons.claudecode.UndoableTools
import com.vitorpamplona.amethyst.commons.claudecode.markChanged
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nipFAAgentKeys.tags.AgentKeyTag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okio.Path.Companion.toOkioPath
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The assistant as a phone runs it: no agent program, the user's own AI key, a scripted provider. */
class AssistantChatTest {
    private lateinit var root: File
    private lateinit var scope: CoroutineScope
    private val key = AgentKeyTag("sk-test", "https://api.example.com/v1")

    private class ScriptedProvider(
        vararg responses: String,
    ) : ChatCompletionsApi {
        private val left = ArrayDeque(responses.toList())
        val sent = CopyOnWriteArrayList<String>()

        override suspend fun models(key: AgentKeyTag) = listOf("vendor/claude-sonnet-9")

        override suspend fun complete(
            key: AgentKeyTag,
            body: String,
        ): String {
            sent.add(body)
            return left.removeFirstOrNull() ?: throw IOException("no more scripted answers")
        }
    }

    private val postCall =
        """{"choices":[{"message":{"role":"assistant","content":"I'll post it.","tool_calls":[{"id":"c1","type":"function","function":{"name":"mcp__amethyst-account__post_note","arguments":"{\"text\":\"gm\"}"}}]}}]}"""
    private val done = """{"choices":[{"message":{"role":"assistant","content":"Done."}}]}"""

    @BeforeTest
    fun setUp() {
        root = Files.createTempDirectory("assistant-chat").toFile()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @AfterTest
    fun tearDown() {
        scope.cancel()
        root.deleteRecursively()
    }

    private fun runtime(provider: ChatCompletionsApi?) =
        AssistantRuntime(File(root, "assistant"), File(root, "online").toOkioPath(), scope = scope).also { runtime ->
            if (provider != null) runtime.online.access = OnlineAgentBackend.Access({ key }, provider)
        }

    private suspend fun waitFor(condition: () -> Boolean) =
        withTimeout(10_000) {
            while (!condition()) delay(10)
        }

    @Test
    fun withNoKeyAndNoAgentItSaysSo() =
        runBlocking {
            val chat = runtime(null).chat
            chat.open()
            waitFor { chat.state.value.status == AssistantStatus.NO_AGENT }
        }

    @Test
    fun aPostWaitsForTheUserAndNoIsTheDefault() =
        runBlocking {
            val provider = ScriptedProvider(postCall, done)
            val chat = runtime(provider).chat
            chat.open()
            waitFor { chat.state.value.status == AssistantStatus.IDLE }

            chat.send("post gm")
            waitFor {
                chat.state.value.pending
                    .isNotEmpty()
            }
            val asked =
                chat.state.value.pending
                    .single()
            assertEquals(AssistantStatus.NEEDS_APPROVAL, chat.state.value.status)
            assertEquals("mcp__amethyst-account__post_note", asked.toolName)
            assertTrue(asked.defaultToNo, "a post must default to No")
            assertTrue(asked.suppressAlwaysAllow, "a post must never offer don't ask again")

            chat.deny(asked)
            waitFor {
                chat.state.value.status == AssistantStatus.IDLE &&
                    chat.state.value.items
                        .lastOrNull() is AssistantItem.Reply
            }
            val items = chat.state.value.items
            assertEquals("post gm", (items.first() as AssistantItem.Prompt).text)
            val call = items.filterIsInstance<AssistantItem.ToolCall>().single()
            assertEquals("post_note", call.tool)
            assertTrue(call.isError, "a declined call comes back as an error")
            assertEquals("Done.", (items.last() as AssistantItem.Reply).text)
            assertTrue(provider.sent.last().contains("declined"), "the model hears that the user said no")
        }

    @Test
    fun theConversationComesBackAfterARestart() =
        runBlocking {
            val first = runtime(ScriptedProvider(done)).chat
            first.open()
            waitFor { first.state.value.status == AssistantStatus.IDLE }
            first.send("hello")
            waitFor {
                first.state.value.items
                    .lastOrNull() is AssistantItem.Reply
            }
            first.close()

            val second = runtime(ScriptedProvider()).chat
            second.open()
            waitFor {
                second.state.value.items
                    .isNotEmpty()
            }
            val items = second.state.value.items
            assertEquals("hello", (items.first() as AssistantItem.Prompt).text)
            assertEquals("Done.", (items.last() as AssistantItem.Reply).text)
        }

    @Test
    fun aReadKeepsTheNotesItNamesOnItsRow() =
        runBlocking {
            val id = "c".repeat(64)
            val held = Note(id)
            val reader =
                object : HostToolServer {
                    override val name = ReadingToolServer.NAME
                    override val tools = listOf(HostTool(ReadingToolServer.READ_FEED, "Reads the feed", JsonObject(emptyMap())))

                    override suspend fun call(
                        tool: String,
                        arguments: JsonObject,
                    ) = HostToolResult("Latest notes:\n\n${NNote.create(id)} · Bob · 2m · kind 1\ngm")
                }
            val readCall =
                """{"choices":[{"message":{"role":"assistant","content":"","tool_calls":[{"id":"r1","type":"function","function":{"name":"${reader.qualifiedName(ReadingToolServer.READ_FEED)}","arguments":"{}"}}]}}]}"""
            val online = OnlineAgentBackend(OnlineSessionStore(File(root, "online").toOkioPath()))
            online.access = OnlineAgentBackend.Access({ key }, ScriptedProvider(readCall, done))
            val asked = CopyOnWriteArrayList<Pair<String, String>>()
            val chat =
                AssistantChat(
                    folder = File(root, "assistant"),
                    agent = { online },
                    tools = listOf(reader),
                    preApproved = listOf(reader.qualifiedName(ReadingToolServer.READ_FEED)),
                    instructions = "",
                    scope = scope,
                    notesOf = { tool, result ->
                        asked.add(tool to result)
                        listOf(held)
                    },
                )
            chat.open()
            waitFor { chat.state.value.status == AssistantStatus.IDLE }

            chat.send("show my feed")
            waitFor {
                chat.state.value.status == AssistantStatus.IDLE &&
                    chat.state.value.items
                        .lastOrNull() is AssistantItem.Reply
            }
            val call =
                chat.state.value.items
                    .filterIsInstance<AssistantItem.ToolCall>()
                    .single()
            // The row holds the very note, so the cache can't forget it while the chat shows it.
            assertSame(held, call.notes.single())
            assertEquals(ReadingToolServer.READ_FEED, asked.single().first)
            assertTrue(asked.single().second.contains(NNote.create(id)))
        }

    /** A follow tool that finds A already followed and follows B; unfollow notes what it was given. */
    private class FollowServer :
        HostToolServer,
        UndoableTools {
        private val log = UndoLog(SocialToolServer.NAME)
        val unfollowed = CopyOnWriteArrayList<JsonObject>()
        override val name = SocialToolServer.NAME
        override val tools =
            listOf(
                HostTool(SocialToolServer.FOLLOW, "Follows", JsonObject(emptyMap())),
                HostTool(SocialToolServer.UNFOLLOW, "Unfollows", JsonObject(emptyMap())),
            )

        override suspend fun call(
            tool: String,
            arguments: JsonObject,
        ) = log.record(tool, arguments) {
            if (tool == SocialToolServer.UNFOLLOW) {
                unfollowed.add(arguments)
                // Two taps on Undo would show here as a second unfollow.
                delay(200)
                HostToolResult("Unfollowed B.")
            } else {
                markChanged(JsonObject(mapOf("users" to JsonArray(listOf(JsonPrimitive("B"))))))
                HostToolResult("Followed B. Already followed: A.")
            }
        }

        override fun undoOf(
            tool: String,
            arguments: JsonObject,
        ) = log.undoOf(tool, arguments)

        override fun takeUndo(
            tool: String,
            arguments: JsonObject,
        ) = log.takeUndo(tool, arguments)
    }

    @Test
    fun undoTakesBackOnlyWhoTheCallFollowedAndOnlyOnce() =
        runBlocking {
            val server = FollowServer()
            val followCall =
                """{"choices":[{"message":{"role":"assistant","content":"","tool_calls":[{"id":"f1","type":"function","function":{"name":"${server.qualifiedName(SocialToolServer.FOLLOW)}","arguments":"{\"users\":[\"A\",\"B\"]}"}}]}}]}"""
            val online = OnlineAgentBackend(OnlineSessionStore(File(root, "online").toOkioPath()))
            val provider = ScriptedProvider(followCall, done, done)
            online.access = OnlineAgentBackend.Access({ key }, provider)
            val chat =
                AssistantChat(
                    folder = File(root, "assistant"),
                    agent = { online },
                    tools = listOf(server),
                    preApproved = listOf(server.qualifiedName(SocialToolServer.FOLLOW)),
                    instructions = "",
                    scope = scope,
                )
            chat.open()
            waitFor { chat.state.value.status == AssistantStatus.IDLE }
            chat.send("follow A and B")
            waitFor {
                chat.state.value.status == AssistantStatus.IDLE &&
                    chat.state.value.items
                        .lastOrNull() is AssistantItem.Reply
            }
            val call =
                chat.state.value.items
                    .filterIsInstance<AssistantItem.ToolCall>()
                    .single()
            assertTrue(chat.canUndo(call))

            chat.undo(call)
            chat.undo(call)
            waitFor {
                chat.state.value.items
                    .filterIsInstance<AssistantItem.ToolCall>()
                    .single()
                    .undone
            }
            delay(400)
            // B only: A was followed before the call, and stays followed.
            assertEquals(listOf("""{"users":["B"]}"""), server.unfollowed.map { it.toString() })
            assertFalse(
                chat.canUndo(
                    chat.state.value.items
                        .filterIsInstance<AssistantItem.ToolCall>()
                        .single(),
                ),
            )

            // The agent hears of it with the next message.
            chat.send("thanks")
            waitFor { provider.sent.size == 3 }
            assertTrue(provider.sent.last().contains("the user undid"))
        }
}
