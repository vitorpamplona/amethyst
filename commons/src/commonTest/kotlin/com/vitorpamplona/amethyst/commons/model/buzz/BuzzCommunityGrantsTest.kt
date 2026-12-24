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

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip43RelayMembers.list.RelayMembershipListEvent
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Buzz community grants (block/buzz bc6f615a3, #10048): what the roster says and who may change it. */
class BuzzCommunityGrantsTest {
    private val owner = "a".repeat(64)
    private val admin = "b".repeat(64)
    private val member = "c".repeat(64)
    private val maintainer = "d".repeat(64)
    private val relay = RelayUrlNormalizer.normalize("wss://buzz.example.com")

    // The roster shape buzz-db relay_members.rs writes: member tags with the role, then grant tags.
    private val roster =
        RelayMembershipListEvent(
            "00".repeat(32),
            "ee".repeat(32),
            100,
            arrayOf(
                arrayOf("-"),
                arrayOf("member", owner, "owner"),
                arrayOf("member", admin, "admin"),
                arrayOf("member", member, "member"),
                arrayOf("member", maintainer, "member"),
                arrayOf("grant", maintainer, "maintainer"),
            ),
            "",
            "ff".repeat(64),
        )

    @AfterTest
    fun reset() = BuzzCommunityMembership.clearForTesting()

    @Test
    fun theRosterGivesEachMemberARoleAndGrants() {
        val standing = BuzzCommunityGrants.standingsOf(roster)
        assertEquals(BuzzCommunityStanding("owner"), standing[owner])
        assertEquals(BuzzCommunityStanding("member", listOf("maintainer")), standing[maintainer])
        assertTrue(standing.getValue(maintainer).isMaintainer())
        assertTrue(standing.getValue(maintainer).mayMaintainChannels())
        assertFalse(standing.getValue(member).mayMaintainChannels())
        assertTrue(standing.getValue(admin).mayMaintainChannels())
    }

    @Test
    fun whoMayChangeWhoseGrants() {
        val s = BuzzCommunityGrants.standingsOf(roster)
        // An owner: admins and members, never an owner (itself included).
        assertTrue(BuzzCommunityGrants.mayChangeGrants(s[owner], s[admin]))
        assertTrue(BuzzCommunityGrants.mayChangeGrants(s[owner], s[member]))
        assertFalse(BuzzCommunityGrants.mayChangeGrants(s[owner], s[owner]))
        // An admin: members only.
        assertTrue(BuzzCommunityGrants.mayChangeGrants(s[admin], s[maintainer]))
        assertFalse(BuzzCommunityGrants.mayChangeGrants(s[admin], s[admin]))
        assertFalse(BuzzCommunityGrants.mayChangeGrants(s[admin], s[owner]))
        // A member or maintainer: nobody's, their own included. A non-member target: refused.
        assertFalse(BuzzCommunityGrants.mayChangeGrants(s[member], s[member]))
        assertFalse(BuzzCommunityGrants.mayChangeGrants(s[maintainer], s[member]))
        assertFalse(BuzzCommunityGrants.mayChangeGrants(s[owner], null))
    }

    @Test
    fun theMembershipCacheKeepsStandingsFromTheSnapshot() {
        val standing = BuzzCommunityGrants.standingsOf(roster)
        assertTrue(BuzzCommunityMembership.updateSnapshot(relay, standing.keys, 100, standing))
        assertTrue(BuzzCommunityMembership.standingOf(relay, maintainer)!!.isMaintainer())

        // A revoke republishes the roster without the grant tag: a change.
        val revoked = standing + (maintainer to BuzzCommunityStanding("member"))
        assertTrue(BuzzCommunityMembership.updateSnapshot(relay, revoked.keys, 101, revoked))
        assertFalse(BuzzCommunityMembership.standingOf(relay, maintainer)!!.isMaintainer())
        // The same snapshot again changes nothing; an older one is ignored.
        assertFalse(BuzzCommunityMembership.updateSnapshot(relay, revoked.keys, 101, revoked))
        assertFalse(BuzzCommunityMembership.updateSnapshot(relay, standing.keys, 100, standing))

        // A removal delta drops the member and its standing.
        assertTrue(BuzzCommunityMembership.applyDelta(relay, remove = setOf(maintainer), createdAt = 102))
        assertNull(BuzzCommunityMembership.standingOf(relay, maintainer))
        assertFalse(BuzzCommunityMembership.isMember(relay, maintainer))
    }
}
