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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AssistantUndoTest {
    private val social = SocialToolServer.TOOLS.associateBy { it.name }
    private val activities = ActivitiesToolServer.TOOLS.associateBy { it.name }

    private fun q(
        server: String,
        tool: String,
    ) = "mcp__${server}__$tool"

    @Test
    fun undoingAnUndoGivesTheFirstToolBack() {
        val follow = q(SocialToolServer.NAME, SocialToolServer.FOLLOW)
        val unfollow = q(SocialToolServer.NAME, SocialToolServer.UNFOLLOW)
        assertEquals(unfollow, AssistantUndo.inverseOf(follow))
        assertEquals(follow, AssistantUndo.inverseOf(unfollow))
    }

    @Test
    fun readsAndPostsHaveNoUndo() {
        assertNull(AssistantUndo.inverseOf(q(SocialToolServer.NAME, SocialToolServer.REPORT)))
        assertNull(AssistantUndo.inverseOf(SocialToolServer.FOLLOW))
    }

    @Test
    fun eachUndoTakesTheInputOfTheToolItUndoes() {
        val pairs =
            (social.keys.map { SocialToolServer.NAME to it } + activities.keys.map { ActivitiesToolServer.NAME to it })
                .mapNotNull { (server, tool) -> AssistantUndo.inverseOf(q(server, tool))?.let { Triple(server, tool, it.substringAfterLast("__")) } }
        assertTrue(pairs.size >= 20, pairs.toString())
        pairs.forEach { (server, tool, inverse) ->
            val tools = if (server == SocialToolServer.NAME) social else activities
            val undo = tools[inverse] ?: error("$inverse, the undo of $tool, is not a tool of $server")
            val given = tools.getValue(tool).inputSchema["required"].toString()
            assertEquals(given, undo.inputSchema["required"].toString(), "$tool and $inverse need the same arguments")
        }
    }
}
