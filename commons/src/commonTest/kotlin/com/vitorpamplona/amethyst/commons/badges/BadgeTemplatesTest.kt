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
package com.vitorpamplona.amethyst.commons.badges

import com.vitorpamplona.amethyst.commons.badges.actions.BadgeTemplates
import com.vitorpamplona.amethyst.commons.badges.actions.ProfileBadges
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip58Badges.accepted.AcceptedBadgeSetEvent
import com.vitorpamplona.quartz.nip58Badges.award.BadgeAwardEvent
import com.vitorpamplona.quartz.nip58Badges.definition.BadgeDefinitionEvent
import com.vitorpamplona.quartz.nip58Badges.profile.ProfileBadgesEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The badge events the app's badge screens (through `Account`) and `amy badge` both build. */
class BadgeTemplatesTest {
    private val issuer = "1".repeat(64)
    private val me = "2".repeat(64)
    private val definition =
        BadgeDefinitionEvent("d".repeat(64), issuer, 1, arrayOf(arrayOf("d", "bravery"), arrayOf("name", "Bravery")), "", "0".repeat(128))
    private val award =
        BadgeAwardEvent("a".repeat(64), issuer, 2, arrayOf(arrayOf("a", "30009:$issuer:bravery"), arrayOf("p", me)), "", "0".repeat(128))

    @Test
    fun aDefinitionTrimsAndDropsBlankFields() {
        val template = BadgeTemplates.definition(" bravery ", " Bravery ", " ", null, null)
        assertEquals("bravery", template.tags.first { it[0] == "d" }[1])
        assertEquals("Bravery", template.tags.first { it[0] == "name" }[1])
        assertTrue(template.tags.none { it[0] == "image" || it[0] == "description" })
    }

    @Test
    fun anAwardNamesTheDefinitionAndEachAwardeeOnce() {
        val template = BadgeTemplates.award(definition, listOf(PTag(me), PTag(me)))!!
        assertEquals(listOf("30009:$issuer:bravery"), template.tags.filter { it[0] == "a" }.map { it[1] })
        assertEquals(listOf(me), template.tags.filter { it[0] == "p" }.map { it[1] })
        assertNull(BadgeTemplates.award(definition, emptyList()))
    }

    @Test
    fun acceptingAddsThePairOnceAndDatesItAfterTheOldList() {
        val accepted = BadgeTemplates.accept(emptyArray(), award, definition, latestCreatedAt = 5_000, now = 100)!!
        assertEquals(5_001, accepted.createdAt)
        assertEquals(listOf("30009:$issuer:bravery"), accepted.tags.filter { it[0] == "a" }.map { it[1] })
        assertEquals(listOf(award.id), accepted.tags.filter { it[0] == "e" }.map { it[1] })

        val current = accepted.tags
        assertNull(BadgeTemplates.accept(current, award, definition, 5_001), "already accepted")

        val removed = BadgeTemplates.unaccept(current, award.id, latestCreatedAt = 5_001, now = 100)!!
        assertEquals(5_002, removed.createdAt)
        assertTrue(removed.tags.none { it[0] == "e" })
        assertNull(BadgeTemplates.unaccept(emptyArray(), award.id, 0))
    }

    @Test
    fun anEditKeepsWhatItDoesNotName() {
        val current =
            BadgeDefinitionEvent(
                "d".repeat(64),
                issuer,
                5_000,
                arrayOf(arrayOf("d", "bravery"), arrayOf("name", "Bravery"), arrayOf("image", "https://i.example/a.png", "10x20"), arrayOf("description", "Old"), arrayOf("client", "x")),
                "",
                "0".repeat(128),
            )
        val edited = BadgeTemplates.edit(current, name = "Courage", description = "", now = 100)
        assertEquals(5_001, edited.createdAt)
        assertEquals(
            setOf(listOf("d", "bravery"), listOf("name", "Courage"), listOf("image", "https://i.example/a.png", "10x20"), listOf("client", "x")),
            edited.tags.map { it.toList() }.toSet(),
        )
        // The old size is not the new picture's.
        assertEquals(
            listOf("image", "https://i.example/b.png"),
            BadgeTemplates
                .edit(current, imageUrl = "https://i.example/b.png")
                .tags
                .first { it[0] == "image" }
                .toList(),
        )
    }

    @Test
    fun onlyTheLegacyProfileSetCountsAsWorn() {
        val pair = arrayOf(arrayOf("a", "30009:$issuer:bravery"), arrayOf("e", award.id))
        val collection = AcceptedBadgeSetEvent("b".repeat(64), me, 9, arrayOf(arrayOf("d", "my-collection")) + pair, "", "0".repeat(128))
        val legacy = AcceptedBadgeSetEvent("b".repeat(64), me, 9, arrayOf(arrayOf("d", "profile_badges")) + pair, "", "0".repeat(128))
        assertEquals(emptyList(), ProfileBadges.accepted(null, collection))
        assertEquals(setOf(award.id), ProfileBadges.acceptedAwardIds(null, legacy))
        // An empty profile event is an answer: the old set is not worn any more.
        assertEquals(emptyList(), ProfileBadges.accepted(ProfileBadgesEvent("f".repeat(64), me, 10, emptyArray(), "", "0".repeat(128)), legacy))
    }

    @Test
    fun acceptedAwardsComeFirstThenTheNewest() {
        fun award(
            id: String,
            at: Long,
            to: String = me,
        ) = BadgeAwardEvent(id.repeat(64), issuer, at, arrayOf(arrayOf("a", "30009:$issuer:bravery"), arrayOf("p", to)), "", "0".repeat(128))
        val old = award("1", 1)
        val mid = award("2", 2)
        val new = award("3", 3)
        assertEquals(listOf(old, new, mid), ProfileBadges.received(listOf(mid, old, award("4", 9, issuer), new), me, setOf(old.id)))
    }

    @Test
    fun anAwardGoesToTheOutboxAndEveryAwardeesInbox() {
        val a = RelayUrlNormalizer.normalizeOrNull("wss://a.example")!!
        val b = RelayUrlNormalizer.normalizeOrNull("wss://b.example")!!
        assertEquals(setOf(a, b), BadgeTemplates.awardRelays(setOf(a), listOf(b, a)))
    }

    @Test
    fun aListEditKeepsAnAwardListedWithoutItsBadgeAndTheUnknownTags() {
        val loose = "9".repeat(64)
        val current = arrayOf(arrayOf("x-other", "1"), arrayOf("e", loose), arrayOf("a", "30009:$issuer:set"), arrayOf("a", "30009:$issuer:bravery"), arrayOf("e", award.id))
        assertNull(BadgeTemplates.accept(current, award, definition, 1))

        val removed = BadgeTemplates.unaccept(current, award.id, 1)!!
        assertEquals(listOf("x-other", "e", "a"), removed.tags.map { it[0] })
        assertEquals("30009:$issuer:set", removed.tags.last()[1])
        assertEquals(current.size - 1, BadgeTemplates.unaccept(current, loose, 1)!!.tags.size)

        // Listed without its badge: accepting it again gives it one.
        val paired = BadgeTemplates.accept(arrayOf(arrayOf("e", award.id)), award, definition, 1)!!
        assertEquals(listOf("a", "e"), paired.tags.map { it[0] })
    }
}
