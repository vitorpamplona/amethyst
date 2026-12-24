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
package com.vitorpamplona.amethyst.commons.model.concord

import com.vitorpamplona.amethyst.commons.actions.ConcordActions
import com.vitorpamplona.amethyst.commons.actions.ConcordModeration
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityFactory
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityListEntry
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityState
import com.vitorpamplona.quartz.concord.cord02Community.NewConcordCommunity
import com.vitorpamplona.quartz.concord.cord04Roles.ConcordPermissions
import com.vitorpamplona.quartz.concord.cord04Roles.RoleEntity
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Timeouts (CORD-04 §8) and Nicknames (§10) through the session fold: both ride the Guestbook, are
 * opened with its joins and judged against the folded roster.
 */
class ConcordTimeoutNicknameTest {
    private val owner = NostrSignerInternal(KeyPair())
    private val mod = NostrSignerInternal(KeyPair())
    private val target = NostrSignerInternal(KeyPair())
    private val bystander = NostrSignerInternal(KeyPair())

    private class World(
        val community: NewConcordCommunity,
        val controlWraps: MutableList<Event>,
    ) {
        fun state(): ConcordCommunityState = ConcordCommunityState.fold(ConcordActions.controlEditions(controlWraps, community.controlPlane), community.communityId, community.ownerPubKey)
    }

    /** A community whose owner granted [mod] a Mod role (position 5) that may time out and rename members. */
    private suspend fun world(): World {
        val c = ConcordCommunityFactory.create(owner, "Nostrichs", createdAt = 1L, relays = listOf("wss://relay.example"))
        val w = World(c, c.genesisWraps.toMutableList())
        val roleId = ByteArray(32) { 7 }
        val role = RoleEntity(name = "Mod", position = 5, permissions = ConcordPermissions.of(ConcordPermissions.MODERATE_MEMBERS, ConcordPermissions.MANAGE_NICKNAMES).toWire())
        w.controlWraps += ConcordModeration.defineRole(owner, c.controlPlane, c.communityId, roleId, role, ConcordActions.controlEditions(w.controlWraps, c.controlPlane), 2L, owner = c.ownerPubKey)
        w.controlWraps += ConcordModeration.grant(owner, c.controlPlane, c.communityId, mod.pubKey, listOf(roleId.toHexKey()), ConcordActions.controlEditions(w.controlWraps, c.controlPlane), 3L, owner = c.ownerPubKey)
        return w
    }

    private fun session(
        c: NewConcordCommunity,
        wraps: List<Event>,
    ): ConcordCommunitySession {
        val entry =
            ConcordCommunityListEntry(
                id = c.communityIdHex,
                owner = c.ownerPubKey,
                ownerSalt = c.ownerSalt.toHexKey(),
                root = c.communityRoot.toHexKey(),
                rootEpoch = c.rootEpoch,
                controlPk = c.controlPkHex,
                relays = listOf("wss://relay.example"),
                name = "Nostrichs",
                addedAt = 1_000L,
            )
        return ConcordCommunitySession(entry, owner.pubKey) { _, _, _, _ -> }.also { s -> wraps.forEach { s.ingest(it) } }
    }

    private fun guestbook(c: NewConcordCommunity) = ConcordActions.guestbookPlane(c.communityRoot, c.communityId, c.rootEpoch)

    @Test
    fun aModsTimeoutSilencesTheTargetAndALiftEndsIt() =
        runTest {
            val w = world()
            val c = w.community
            val gb = guestbook(c)
            val now = TimeUtils.now()
            val citation = w.state().authority.citationFor(mod.pubKey)
            val timeout = ConcordActions.buildGuestbookTimeout(mod, gb, target.pubKey, now + 600, citation, now - 10, subMs = 0)

            val silenced = session(c, w.controlWraps + timeout)
            assertEquals(now + 600, assertNotNull(silenced.runningTimeout(target.pubKey)).untilSecs)

            val lift = ConcordActions.buildGuestbookTimeout(mod, gb, target.pubKey, 0, citation, now - 5, subMs = 0)
            assertNull(session(c, w.controlWraps + timeout + lift).runningTimeout(target.pubKey))
        }

    @Test
    fun aTimeoutFromSomeoneWithoutTheBitIsDropped() =
        runTest {
            val w = world()
            val c = w.community
            val now = TimeUtils.now()
            val timeout = ConcordActions.buildGuestbookTimeout(bystander, guestbook(c), target.pubKey, now + 600, null, now - 10, subMs = 0)
            assertNull(session(c, w.controlWraps + timeout).runningTimeout(target.pubKey))
        }

    @Test
    fun ownAndModeratorNicknamesShowAndAStrangersDoNot() =
        runTest {
            val w = world()
            val c = w.community
            val gb = guestbook(c)
            val now = TimeUtils.now()
            val own = ConcordActions.buildGuestbookNickname(target, gb, target.pubKey, "Neo", null, now - 30, subMs = 0)
            val byMod = ConcordActions.buildGuestbookNickname(mod, gb, bystander.pubKey, "Trinity", w.state().authority.citationFor(mod.pubKey), now - 20, subMs = 0)
            val byStranger = ConcordActions.buildGuestbookNickname(bystander, gb, mod.pubKey, "Smith", null, now - 10, subMs = 0)

            val names = session(c, w.controlWraps + own + byMod + byStranger).nicknames.value.at(now)
            assertEquals("Neo", names[target.pubKey.lowercase()])
            assertEquals("Trinity", names[bystander.pubKey.lowercase()])
            assertNull(names[mod.pubKey.lowercase()])
        }

    @Test
    fun aTimedOutMembersOwnNicknameNamesNobody() =
        runTest {
            val w = world()
            val c = w.community
            val gb = guestbook(c)
            val now = TimeUtils.now()
            val timeout = ConcordActions.buildGuestbookTimeout(mod, gb, target.pubKey, now + 600, w.state().authority.citationFor(mod.pubKey), now - 30, subMs = 0)
            val own = ConcordActions.buildGuestbookNickname(target, gb, target.pubKey, "Neo", null, now - 10, subMs = 0)
            assertNull(session(c, w.controlWraps + timeout + own).nicknames.value.at(now)[target.pubKey.lowercase()])
        }

    @Test
    fun aTimedOutMembersOwnNicknameComesBackWhenTheTimeoutEnds() =
        runTest {
            val w = world()
            val c = w.community
            val gb = guestbook(c)
            val now = TimeUtils.now()
            val timeout = ConcordActions.buildGuestbookTimeout(mod, gb, target.pubKey, now + 600, w.state().authority.citationFor(mod.pubKey), now - 30, subMs = 0)
            val own = ConcordActions.buildGuestbookNickname(target, gb, target.pubKey, "Neo", null, now - 10, subMs = 0)
            val names = session(c, w.controlWraps + timeout + own).nicknames.value
            assertNull(names.at(now + 599)[target.pubKey.lowercase()])
            // Nothing refolds at `until`: the read alone has to lift the silence.
            assertEquals("Neo", names.at(now + 600)[target.pubKey.lowercase()])
        }

    @Test
    fun aGuestbookJoinDoesNotRerunTheModerationFolds() =
        runTest {
            val w = world()
            val c = w.community
            val gb = guestbook(c)
            val now = TimeUtils.now()
            val own = ConcordActions.buildGuestbookNickname(target, gb, target.pubKey, "Neo", null, now - 30, subMs = 0)
            val s = session(c, w.controlWraps + own)
            val folds = s.moderationFolds
            s.ingest(ConcordActions.buildGuestbookJoin(bystander, gb, now - 20))
            s.ingest(ConcordActions.buildGuestbookJoin(mod, gb, now - 10))
            assertEquals(folds, s.moderationFolds)
            assertTrue(bystander.pubKey.lowercase() in s.members.value && mod.pubKey.lowercase() in s.members.value)

            // A moderation wrap does refold, and its result shows.
            s.ingest(ConcordActions.buildGuestbookNickname(mod, gb, bystander.pubKey, "Trinity", w.state().authority.citationFor(mod.pubKey), now - 5, subMs = 0))
            assertEquals(folds + 1, s.moderationFolds)
            assertEquals("Trinity", s.nicknames.value.at(now)[bystander.pubKey.lowercase()])
            assertEquals("Neo", s.nicknames.value.at(now)[target.pubKey.lowercase()])
        }
}
