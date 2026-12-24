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
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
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
        val accepted = BadgeTemplates.accept(emptyList(), award, definition, latestCreatedAt = 5_000, now = 100)!!
        assertEquals(5_001, accepted.createdAt)
        assertEquals(listOf("30009:$issuer:bravery"), accepted.tags.filter { it[0] == "a" }.map { it[1] })
        assertEquals(listOf(award.id), accepted.tags.filter { it[0] == "e" }.map { it[1] })

        val signedList = ProfileBadgesEvent("f".repeat(64), me, 5_001, accepted.tags, "", "0".repeat(128))
        val current = signedList.acceptedBadges()
        assertNull(BadgeTemplates.accept(current, award, definition, 5_001), "already accepted")

        val removed = BadgeTemplates.unaccept(current, award.id, latestCreatedAt = 5_001, now = 100)!!
        assertEquals(5_002, removed.createdAt)
        assertTrue(removed.tags.none { it[0] == "e" })
        assertNull(BadgeTemplates.unaccept(emptyList(), award.id, 0))
    }

    @Test
    fun anAwardGoesToTheOutboxAndEveryAwardeesInbox() {
        val a = RelayUrlNormalizer.normalizeOrNull("wss://a.example")!!
        val b = RelayUrlNormalizer.normalizeOrNull("wss://b.example")!!
        assertEquals(setOf(a, b), BadgeTemplates.awardRelays(setOf(a), listOf(b, a)))
    }
}
