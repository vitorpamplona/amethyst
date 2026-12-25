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
package com.vitorpamplona.amethyst.commons.model.buzz

import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.utils.EventFactory
import kotlin.test.Test
import kotlin.test.assertEquals

class BuzzGroupMentionsTest {
    private val relaySelf = "aa".repeat(32)
    private val creator = "11".repeat(32)
    private val g1 = "3f2a7b1c-0d4e-4f5a-8b6c-9d0e1f2a3b4c"
    private val g2 = "4f2a7b1c-0d4e-4f5a-8b6c-9d0e1f2a3b4c"

    private fun group(
        id: String,
        createdAt: Long,
        handle: String,
        mentionable: Boolean = true,
        archived: Boolean = false,
        type: String = "group",
    ): GroupMetadataEvent {
        val tags =
            listOfNotNull(
                arrayOf("d", id),
                if (archived) arrayOf("archived", "true") else null,
                if (mentionable) arrayOf("mentionable") else null,
                arrayOf("handle", handle),
                arrayOf("t", type),
                arrayOf("P", creator),
                if (mentionable) arrayOf("t", "mentionable") else null,
            ).toTypedArray()
        return EventFactory.create(createdAt.toString(16).padStart(64, '0'), relaySelf, createdAt, GroupMetadataEvent.KIND, tags, "", "22".repeat(64)) as GroupMetadataEvent
    }

    @Test
    fun findsTheOneMentionableGroupWithTheHandle() {
        val found = BuzzGroupMentions.resolve("@Design", listOf(group(g1, 10, "design"), group(g2, 10, "ops")))
        assertEquals(BuzzGroupMentions.Resolution.Found(g1, "design"), found)
    }

    @Test
    fun theNewestSnapshotOfEachGroupDecides() {
        // g1 gave the handle up (renamed to design-old), g2 took it.
        val snapshots = listOf(group(g1, 10, "design"), group(g1, 20, "design-old"), group(g2, 30, "design"))
        assertEquals(BuzzGroupMentions.Resolution.Found(g2, "design"), BuzzGroupMentions.resolve("design", snapshots))
        // g1 stopped being mentionable.
        val off = listOf(group(g1, 10, "design"), group(g1, 20, "design", mentionable = false))
        assertEquals(BuzzGroupMentions.Resolution.NotFound("design"), BuzzGroupMentions.resolve("design", off))
    }

    @Test
    fun archivedStreamsAndSharedHandlesDoNotResolve() {
        assertEquals(BuzzGroupMentions.Resolution.NotFound("design"), BuzzGroupMentions.resolve("design", listOf(group(g1, 10, "design", archived = true))))
        assertEquals(BuzzGroupMentions.Resolution.NotFound("design"), BuzzGroupMentions.resolve("design", listOf(group(g1, 10, "design", type = "stream"))))
        assertEquals(
            BuzzGroupMentions.Resolution.Ambiguous("design", listOf(g1, g2)),
            BuzzGroupMentions.resolve("design", listOf(group(g1, 10, "design"), group(g2, 10, "design"))),
        )
        assertEquals(BuzzGroupMentions.Resolution.Invalid("not a handle"), BuzzGroupMentions.resolve("not a handle", emptyList()))
    }
}
