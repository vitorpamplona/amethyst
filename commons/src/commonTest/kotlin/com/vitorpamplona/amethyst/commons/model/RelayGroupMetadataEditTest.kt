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

import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupEditMetadataEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RelayGroupMetadataEditTest {
    private val current =
        GroupMetadataEvent(
            "a".repeat(64),
            "b".repeat(64),
            1_700_000_000,
            arrayOf(
                arrayOf("d", "abc"),
                arrayOf("name", "Name"),
                arrayOf("about", "About"),
                arrayOf("picture", "https://example.com/p.png"),
                arrayOf("banner", "https://example.com/b.png"),
                arrayOf("private"),
                arrayOf("hidden"),
                arrayOf("restricted"),
                arrayOf("livekit"),
                arrayOf("supported_kinds", "9", "11"),
                arrayOf("t", "topic"),
                arrayOf("g", "u"),
                arrayOf("g", "u0"),
                arrayOf("parent", "up"),
                arrayOf("child", "one"),
                arrayOf("child", "two"),
                arrayOf("newer", "field"),
            ),
            "",
            "",
        )

    private fun edited(
        changes: RelayGroupChanges,
        isBuzz: Boolean = false,
    ) = changes.toTemplate("abc", current, isBuzz).tags.map { it.toList() }

    private fun List<List<String>>.named(name: String) = filter { it[0] == name }

    /** A 9002 replaces everything, so what the caller did not name must be in it, unknown tags included. */
    @Test
    fun aRenameKeepsEveryOtherField() {
        val tags = edited(RelayGroupChanges(name = "New"))
        assertEquals(listOf(listOf("name", "New")), tags.named("name"))
        for (tag in current.tags.map { it.toList() }.filter { it[0] !in setOf("d", "name") }) {
            assertEquals(1, tags.count { it == tag }, "$tag is there once in $tags")
        }
    }

    @Test
    fun livekitAndKindsAreReplacedNotRepeated() {
        assertEquals(1, edited(RelayGroupChanges(livekit = true)).named("livekit").size)
        assertTrue(edited(RelayGroupChanges(livekit = false)).named("livekit").isEmpty())

        assertEquals(listOf(listOf("supported_kinds", "1", "2")), edited(RelayGroupChanges(supportedKinds = RelayGroupKinds(listOf(1, 2)))).named("supported_kinds"))
        // None and every kind are different things.
        assertEquals(listOf(listOf("supported_kinds")), edited(RelayGroupChanges(supportedKinds = RelayGroupKinds(emptyList()))).named("supported_kinds"))
        assertTrue(edited(RelayGroupChanges(supportedKinds = RelayGroupKinds(null))).named("supported_kinds").isEmpty())
    }

    /** Relays that patch a group keep a flag until told its opposite. */
    @Test
    fun aLiftedFlagNamesItsOpposite() {
        val tags = edited(RelayGroupChanges(isPrivate = false, isHidden = false, isRestricted = false))
        for (gone in listOf("private", "hidden", "restricted")) assertTrue(tags.named(gone).isEmpty(), gone)
        for (opposite in listOf("public", "visible", "unrestricted")) assertEquals(1, tags.named(opposite).size, opposite)
        // Nothing was lifted here.
        assertTrue(edited(RelayGroupChanges(name = "x")).none { it[0] in setOf("public", "visible", "unrestricted", "open") })
    }

    @Test
    fun childrenAreReorderedNeverDropped() {
        assertEquals(listOf("two", "one"), edited(RelayGroupChanges(children = listOf("two", "one"))).named("child").map { it[1] })
        assertEquals(emptyList(), RelayGroupChanges(children = listOf("two", "one", "new")).missingChildren(current))
        assertEquals(listOf("one"), RelayGroupChanges(children = listOf("two")).missingChildren(current))
        assertEquals(emptyList(), RelayGroupChanges(name = "x").missingChildren(current))
        assertTrue(edited(RelayGroupChanges(toRoot = true)).named("parent").isEmpty())
    }

    /** Buzz stamps its own tags on a 39000 and refuses an edit that echoes them. */
    @Test
    fun aBuzzEditEchoesNothing() {
        val tags = edited(RelayGroupChanges(name = "New", buzz = BuzzGroupSettings(unlisted = true)), isBuzz = true)
        assertTrue(tags.none { it[0] in setOf("newer", "livekit", "supported_kinds", "t") }, tags.toString())
        assertEquals(1, tags.named("unlisted").size)
    }

    /** Buzz announces every setting an edit carries, so one that already reads so is left out. */
    @Test
    fun aBuzzEditCarriesOnlyWhatChanges() {
        val renamed = edited(RelayGroupChanges(name = "New"), isBuzz = true)
        assertTrue(renamed.none { it[0] in setOf("about", "picture", "banner", "visibility") }, renamed.toString())
        val same = RelayGroupChanges(name = current.name()).toTemplate("abc", current, true)
        assertTrue(GroupEditMetadataEvent.changesNothingOnBuzz(same), same.tags.map { it.toList() }.toString())
    }
}
