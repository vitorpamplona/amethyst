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
package com.vitorpamplona.amethyst.commons.model

import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupEditMetadataEvent
import com.vitorpamplona.quartz.utils.EventFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A Buzz channel edit carries only what changed: Buzz announces every setting it is handed. */
class BuzzMetadataEditChangesTest {
    private val gid = "0b6f3c1e-4a2d-4c8e-9f10-2a3b4c5d6e7f"

    private fun current(vararg tags: Array<String>) = EventFactory.create("00".repeat(32), "aa".repeat(32), 100, GroupMetadataEvent.KIND, arrayOf(arrayOf("d", gid)) + tags, "", "") as GroupMetadataEvent

    private fun edit(
        name: String,
        about: String?,
        isPrivate: Boolean,
        current: GroupMetadataEvent,
    ) = GroupEditMetadataEvent.buildEdit(
        gid,
        currentMetadata = current,
        isBuzz = true,
        name = name,
        about = about,
        picture = null,
        banner = null,
        status = if (isPrivate) setOf(GroupMetadataEvent.GroupStatus.PRIVATE) else emptySet(),
        hashtags = emptyList(),
        geohashes = emptyList(),
        parent = null,
        children = emptyList(),
        buzzLabels = null,
        onlyChanges = true,
    )

    // What editRelayGroupMetadata sends a Buzz relay: the changes, or nothing when none are left.
    private fun buzzMetadataEditChanges(edit: EventTemplate<GroupEditMetadataEvent>) = edit.takeUnless { GroupEditMetadataEvent.changesNothingOnBuzz(it) }

    private fun names(tags: Array<Array<String>>) = tags.map { it[0] }.toSet()

    @Test
    fun aRenameOfAnOpenChannelSendsNoVisibility() {
        val now = current(arrayOf("name", "lab"), arrayOf("about", "a lab"))
        val changes = buzzMetadataEditChanges(edit("lab-2", "a lab", isPrivate = false, now))!!
        assertEquals(setOf("h", "name"), names(changes.tags))
        assertEquals("lab-2", changes.tags.first { it[0] == "name" }[1])
    }

    @Test
    fun makingItPrivateSendsTheVisibility() {
        val now = current(arrayOf("name", "lab"))
        val changes = buzzMetadataEditChanges(edit("lab", null, isPrivate = true, now))!!
        assertEquals(listOf("private"), changes.tags.filter { it[0] == "visibility" }.map { it[1] })
        assertEquals(false, "name" in names(changes.tags))
    }

    @Test
    fun anEditThatChangesNothingIsNotSent() {
        val now = current(arrayOf("name", "lab"), arrayOf("about", "a lab"), arrayOf("private"))
        assertNull(buzzMetadataEditChanges(edit("lab", "a lab", isPrivate = true, now)))
    }
}
