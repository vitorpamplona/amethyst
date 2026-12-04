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

import com.vitorpamplona.agents.ContentBlock
import com.vitorpamplona.agents.TranscriptEntry
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.util.Base64
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChatTranscriptTest {
    private fun entry(
        role: TranscriptEntry.Role,
        vararg blocks: ContentBlock,
    ) = TranscriptEntry("u", role, blocks.toList(), null, null)

    @Test
    fun historyPairsToolResultsWithTheirCalls() {
        val transcript = ChatTranscript()
        transcript.addHistory(
            listOf(
                entry(TranscriptEntry.Role.USER, ContentBlock.Text("list files")),
                entry(TranscriptEntry.Role.ASSISTANT, ContentBlock.Thinking(""), ContentBlock.ToolUse("t1", "Bash", JsonObject(mapOf("command" to JsonPrimitive("ls"))))),
                entry(TranscriptEntry.Role.USER, ContentBlock.ToolResult("t1", "a.txt", false)),
                entry(TranscriptEntry.Role.ASSISTANT, ContentBlock.Text("One file.")),
            ),
        )
        val items = transcript.snapshot()
        assertEquals(3, items.size)
        assertEquals("list files", (items[0] as ChatItem.UserText).text)
        val call = items[1] as ChatItem.ToolCall
        assertEquals("ls", call.summary)
        assertEquals("a.txt", call.result)
        assertEquals("One file.", (items[2] as ChatItem.AssistantText).text)
    }

    @Test
    fun savedPromptsKeepThatImagesWereSent() {
        val transcript = ChatTranscript()
        transcript.addHistory(
            listOf(
                entry(TranscriptEntry.Role.USER, ContentBlock.Image("image/png"), ContentBlock.Image("image/png"), ContentBlock.Text("what is this?")),
                entry(TranscriptEntry.Role.USER, ContentBlock.Image("image/jpeg")),
            ),
        )
        val items = transcript.snapshot().map { it as ChatItem.UserText }
        assertEquals(2, items.size)
        assertEquals("what is this?", items[0].text)
        assertEquals(2, items[0].images.size)
        // An image sent on its own still shows as a message.
        assertEquals("", items[1].text)
        assertEquals(1, items[1].images.size)
    }

    @Test
    fun aToolsImagesShowOnItsOwnUnfoldedRow() {
        val dir = createTempDirectory("tool-images").toFile()
        try {
            val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 4, 5, 6)
            val transcript = ChatTranscript(SavedImages(dir))
            val command = JsonObject(mapOf("command" to JsonPrimitive("./gradlew test")))
            val read = JsonObject(mapOf("file_path" to JsonPrimitive("/work/shot.png")))
            transcript.addAssistantBlocks(
                listOf(
                    ContentBlock.ToolUse("t1", "Bash", command),
                    ContentBlock.ToolUse("t2", "Read", read),
                    ContentBlock.ToolUse("t3", "Bash", command),
                    ContentBlock.ToolUse("t4", "Bash", command),
                ),
            )
            val image = ContentBlock.Image("image/png", base64 = Base64.getEncoder().encodeToString(png))
            transcript.addUserBlocks(
                listOf(
                    ContentBlock.ToolResult("t1", "ok", false),
                    ContentBlock.ToolResult("t2", "", false, listOf(image)),
                    ContentBlock.ToolResult("t3", "ok", false),
                    ContentBlock.ToolResult("t4", "ok", false),
                ),
                typedByUser = false,
            )
            val call = transcript.snapshot().filterIsInstance<ChatItem.ToolCall>().single { it.toolUseId == "t2" }
            assertContentEquals(png, File(assertNotNull(call.images.single().file)).readBytes())
            // The screenshot splits the run: a command on its own, the screenshot, then the other two folded.
            val rows = transcript.snapshot().toChatRows()
            assertEquals(3, rows.size)
            assertEquals("t1", ((rows[0] as ChatRow.Single).item as ChatItem.ToolCall).toolUseId)
            assertEquals("t2", ((rows[1] as ChatRow.Single).item as ChatItem.ToolCall).toolUseId)
            assertEquals(listOf("t3", "t4"), (rows[2] as ChatRow.ToolGroup).calls.map { it.toolUseId })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun savedImagesShowFromTheBytesTheSessionKept() {
        val dir = createTempDirectory("saved-images").toFile()
        try {
            val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3)
            val base64 = Base64.getEncoder().encodeToString(png)
            val transcript = ChatTranscript(SavedImages(dir))
            transcript.addHistory(
                listOf(
                    entry(TranscriptEntry.Role.USER, ContentBlock.Image("image/png", base64 = base64), ContentBlock.Text("what is this?")),
                    // The same picture sent again is one file.
                    entry(TranscriptEntry.Role.USER, ContentBlock.Image("image/png", base64 = base64)),
                    entry(TranscriptEntry.Role.USER, ContentBlock.Image("image/png")),
                ),
            )
            val items = transcript.snapshot().map { it as ChatItem.UserText }
            val shown = File(assertNotNull(items[0].images.single().file))
            assertTrue(shown.isFile)
            assertContentEquals(png, shown.readBytes())
            assertEquals(shown.absolutePath, items[1].images.single().file)
            assertEquals(1, dir.listFiles().orEmpty().size)
            // A session that kept no bytes still says an image was sent.
            assertNull(items[2].images.single().file)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aCopyCutBeforeAMessageKeepsWhatCameBefore() {
        val entries = listOf("u1", "a1", "u2", "a2").map { TranscriptEntry(it, if (it.startsWith("u")) TranscriptEntry.Role.USER else TranscriptEntry.Role.ASSISTANT, listOf(ContentBlock.Text(it)), null, null) }
        with(ClaudeChat) {
            assertEquals(listOf("u1", "a1"), entries.cutBefore("u2").map { it.uuid })
            assertEquals(entries, entries.cutBefore("gone"))
        }
    }

    @Test
    fun aSubagentsWorkGoesInsideItsCall() {
        val transcript = ChatTranscript()
        transcript.addAssistantBlocks(listOf(ContentBlock.ToolUse("agent1", "Agent", JsonObject(mapOf("description" to JsonPrimitive("Read a.txt"))))))
        transcript.addUserBlocks(listOf(ContentBlock.ToolResult("agent1", "Async agent launched", false)), typedByUser = false)
        transcript.setSubagentRunning("agent1", true)
        // Live, the subagent's messages carry the Agent call's id as their parent.
        transcript.addSubagentAssistant("agent1", listOf(ContentBlock.ToolUse("read1", "Read", JsonObject(mapOf("file_path" to JsonPrimitive("a.txt"))))))
        transcript.addSubagentUser("agent1", listOf(ContentBlock.Text("Read a.txt"), ContentBlock.ToolResult("read1", "hello", false)))
        transcript.addSubagentAssistant("agent1", listOf(ContentBlock.Text("It says hello.")))

        val call = transcript.snapshot().single() as ChatItem.ToolCall
        assertTrue(call.subagentRunning)
        assertEquals(2, call.subagent.size)
        assertEquals("hello", (call.subagent[0] as ChatItem.ToolCall).result)
        assertEquals("It says hello.", (call.subagent[1] as ChatItem.AssistantText).text)

        transcript.setSubagentRunning("agent1", false)
        assertTrue(!(transcript.snapshot().single() as ChatItem.ToolCall).subagentRunning)
    }

    @Test
    fun cliNotesAndWrappersAreNotUserMessages() {
        val transcript = ChatTranscript()
        transcript.addUserBlocks(listOf(ContentBlock.Text("[Request interrupted by user]")), typedByUser = false)
        transcript.addNotice(NoticeKind.INTERRUPTED)
        transcript.addUserBlocks(listOf(ContentBlock.Text("<command-name>/clear</command-name>")), typedByUser = true)

        val items = transcript.snapshot()
        assertEquals(1, items.size)
        assertEquals(NoticeKind.INTERRUPTED, (items.single() as ChatItem.Notice).kind)
    }

    @Test
    fun snapshotIsStableUntilSomethingChanges() {
        val transcript = ChatTranscript()
        transcript.addPrompt("hi")
        val first = transcript.snapshot()
        assertTrue(first === transcript.snapshot())
        transcript.addPrompt("again")
        assertEquals(2, transcript.snapshot().size)
    }
}

class ChatRowsTest {
    private var id = 0L

    private fun call(
        name: String,
        done: Boolean = true,
    ) = ChatItem.ToolCall(id++, "t$id", name, null, "{}", if (done) "ok" else null, false)

    private fun text(t: String) = ChatItem.AssistantText(id++, t)

    @Test
    fun runsOfToolCallsFoldIntoOneRow() {
        val items = listOf(text("a"), call("Bash"), call("Read"), call("Bash"), text("b"), call("Grep"), call("Bash", done = false))
        val rows = items.toChatRows()

        assertEquals(4, rows.size)
        val first = rows[1] as ChatRow.ToolGroup
        assertEquals(listOf(ToolKind.COMMAND to 2, ToolKind.READ to 1), first.counts)
        val last = rows[3] as ChatRow.ToolGroup
        assertEquals("Bash", last.running?.name)
    }

    @Test
    fun editsKeepTheirOwnRows() {
        val rows = listOf(call("Read"), call("Grep"), call("Edit"), call("Read"), call("Write"), call("Bash")).toChatRows()
        // Read+Grep fold; the edit stands alone; the lone Read stays single; the write stands alone; then Bash.
        assertEquals(listOf("group", "Edit", "Read", "Write", "Bash"), rows.map { (it as? ChatRow.Single)?.let { s -> (s.item as ChatItem.ToolCall).name } ?: "group" })
    }

    @Test
    fun aSingleCallStaysOnItsOwnRow() {
        val rows = listOf(text("a"), call("Write"), text("b")).toChatRows()
        assertEquals(3, rows.size)
        assertTrue((rows[1] as ChatRow.Single).item is ChatItem.ToolCall)
    }
}

class CloneUrlTest {
    @Test
    fun sshRemotesBecomeHttpsCloneUrls() {
        assertEquals("https://github.com/vitorpamplona/amethyst.git", httpsCloneUrl("git@github.com:vitorpamplona/amethyst.git"))
        assertEquals("https://codeberg.org/me/repo.git", httpsCloneUrl("ssh://git@codeberg.org/me/repo.git"))
        assertEquals("https://example.com/r.git", httpsCloneUrl("https://example.com/r.git"))
        assertEquals("/srv/git/r.git", httpsCloneUrl("/srv/git/r.git"))
    }
}
