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
package com.vitorpamplona.amethyst.commons.actions

import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityFactory
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityState
import com.vitorpamplona.quartz.concord.cord04Roles.ConcordPermissions
import com.vitorpamplona.quartz.concord.cord04Roles.RoleEntity
import com.vitorpamplona.quartz.concord.cord05Invites.ConcordInviteListDocument
import com.vitorpamplona.quartz.concord.cord05Invites.ConcordInviteListEntry
import com.vitorpamplona.quartz.concord.cord05Invites.ConcordInviteListTombstone
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The one-tap admin: one shared Role, kept apart from whatever else the member holds. */
class ConcordAdminsTest {
    private val owner = NostrSignerInternal(KeyPair())
    private val alice = NostrSignerInternal(KeyPair())
    private val bob = NostrSignerInternal(KeyPair())

    @Test
    fun promotingKeepsTheMembersOtherRolesAndDefinesTheAdminRoleOnce() =
        runTest {
            val c = ConcordCommunityFactory.create(owner, "Guild", createdAt = 1L, relays = listOf("wss://r.example"))
            val editions = ConcordActions.controlEditions(c.genesisWraps, c.controlPlane).toMutableList()

            fun add(wraps: List<Event>) {
                editions += ConcordActions.controlEditions(wraps, c.controlPlane)
            }

            fun state() = ConcordCommunityState.fold(editions, c.communityId, c.ownerPubKey)

            val scouts = ByteArray(32) { 5 }
            val scoutsId = scouts.joinToString("") { "05" }
            add(listOf(ConcordModeration.defineRole(owner, c.controlPlane, c.communityId, scouts, RoleEntity(name = "Scouts", position = 9, permissions = ConcordPermissions.of(ConcordPermissions.KICK).toWire()), editions, 2L, owner = c.ownerPubKey)))
            add(listOf(ConcordModeration.grant(owner, c.controlPlane, c.communityId, alice.pubKey, listOf(scoutsId), editions, 3L, owner = c.ownerPubKey)))
            assertFalse(ConcordAdmins.isAdmin(state(), alice.pubKey))

            val first = ConcordAdmins.promote(owner, c.controlPlane, c.communityId, alice.pubKey, state(), editions.toList(), 4L, c.ownerPubKey, null, 0L)
            assertEquals(2, first.size, "the Admin Role, then the Grant")
            add(first)
            assertTrue(ConcordAdmins.isAdmin(state(), alice.pubKey))
            assertTrue(scoutsId in state().authority.rolesOf(alice.pubKey))
            assertEquals(setOf(scoutsId), ConcordAdmins.rolesWithoutAdmin(state(), alice.pubKey))

            val second = ConcordAdmins.promote(owner, c.controlPlane, c.communityId, bob.pubKey, state(), editions.toList(), 5L, c.ownerPubKey, null, 0L)
            assertEquals(1, second.size, "the Role is there already")
            add(second)
            assertEquals(1, ConcordAdmins.roleIds(state()).size)
            assertTrue(ConcordAdmins.isAdmin(state(), bob.pubKey))
        }

    @Test
    fun aRetiredLinkOrAnotherCommunitysIsNotLive() {
        fun link(
            token: String,
            community: String,
            at: Long,
        ) = ConcordInviteListEntry(token = token, signerSk = "", communityId = community, url = "https://x.example/$token", createdAt = at)

        val list =
            ConcordInviteListDocument(
                entries = listOf(link("old", "a", 1), link("new", "a", 3), link("retired", "a", 2), link("other", "b", 4)),
                tombstones = listOf(ConcordInviteListTombstone(token = "retired", communityId = "a")),
            )
        assertEquals(listOf("new", "old"), ConcordActions.liveInviteLinks(list, "a").map { it.token })
    }
}
