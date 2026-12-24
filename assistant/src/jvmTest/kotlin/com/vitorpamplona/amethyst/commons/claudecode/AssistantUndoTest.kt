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

import com.vitorpamplona.agents.HostToolResult
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AssistantUndoTest {
    private val social = SocialToolServer.TOOLS.associateBy { it.name }
    private val activities = ActivitiesToolServer.TOOLS.associateBy { it.name }

    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject

    @Test
    fun undoingAnUndoGivesTheFirstToolBack() {
        assertEquals(SocialToolServer.UNFOLLOW, AssistantUndo.inverseOf(SocialToolServer.NAME, SocialToolServer.FOLLOW))
        assertEquals(SocialToolServer.FOLLOW, AssistantUndo.inverseOf(SocialToolServer.NAME, SocialToolServer.UNFOLLOW))
        assertNull(AssistantUndo.inverseOf(SocialToolServer.NAME, SocialToolServer.REPORT))
        assertNull(AssistantUndo.inverseOf(ActivitiesToolServer.NAME, SocialToolServer.FOLLOW))
    }

    @Test
    fun eachUndoIsAToolThatTakesTheSameArguments() {
        val pairs =
            (social.keys.map { SocialToolServer.NAME to it } + activities.keys.map { ActivitiesToolServer.NAME to it })
                .mapNotNull { (server, tool) -> AssistantUndo.inverseOf(server, tool)?.let { Triple(server, tool, it) } }
        assertTrue(pairs.size >= 20, pairs.toString())
        pairs.forEach { (server, tool, inverse) ->
            val tools = if (server == SocialToolServer.NAME) social else activities
            val undo = tools[inverse] ?: error("$inverse, the undo of $tool, is not a tool of $server")
            assertEquals(tools.getValue(tool).inputSchema["required"].toString(), undo.inputSchema["required"].toString(), "$tool and $inverse need the same arguments")
        }
    }

    @Test
    fun aCallThatChangedNothingLeavesNothingToUndo() =
        runBlocking {
            val log = UndoLog(SocialToolServer.NAME)
            val input = json("""{"user":"npub1a"}""")
            log.record(SocialToolServer.FOLLOW, input) { HostToolResult("Nothing to follow. Already followed: A.") }
            assertNull(log.undoOf(SocialToolServer.FOLLOW, input))
        }

    @Test
    fun aFailedCallLeavesNothingToUndo() =
        runBlocking {
            val log = UndoLog(SocialToolServer.NAME)
            val input = json("""{"user":"npub1a"}""")
            log.record(SocialToolServer.FOLLOW, input) {
                markChanged()
                HostToolResult("It failed.", isError = true)
            }
            assertNull(log.undoOf(SocialToolServer.FOLLOW, input))
        }

    @Test
    fun undoTakesBackOnlyWhatChangedAndOnlyOnce() =
        runBlocking {
            val log = UndoLog(SocialToolServer.NAME)
            val input = json("""{"users":["npub1a","npub1b"]}""")
            val changed = json("""{"users":["npub1b"]}""")
            log.record(SocialToolServer.FOLLOW, input) {
                markChanged(changed)
                HostToolResult("Followed B. Already followed: A.")
            }
            assertEquals(UndoStep(SocialToolServer.UNFOLLOW, changed), log.undoOf(SocialToolServer.FOLLOW, input))
            assertEquals(UndoStep(SocialToolServer.UNFOLLOW, changed), log.takeUndo(SocialToolServer.FOLLOW, input))
            assertNull(log.takeUndo(SocialToolServer.FOLLOW, input))
        }

    @Test
    fun aToolWithNoOppositeRecordsNothing() =
        runBlocking {
            val log = UndoLog(SocialToolServer.NAME)
            val input = json("""{"note":"note1x"}""")
            log.record(SocialToolServer.REPORT, input) {
                markChanged()
                HostToolResult("Reported.")
            }
            assertNull(log.undoOf(SocialToolServer.REPORT, input))
        }
}
