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

import com.vitorpamplona.amethyst.commons.model.ConcordDirectInviteDraft
import com.vitorpamplona.amethyst.commons.model.concord.ConcordCommunitySession
import com.vitorpamplona.amethyst.commons.model.concord.ConcordIngestOutcome
import com.vitorpamplona.amethyst.commons.model.concord.ConcordSessionRegistry
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.concord.cord02Community.ConcordChannel
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityFactory
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityListEntry
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityState
import com.vitorpamplona.quartz.concord.cord02Community.HeldRoot
import com.vitorpamplona.quartz.concord.cord02Community.NewConcordCommunity
import com.vitorpamplona.quartz.concord.cord02Community.PrivateChannelKey
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordChannelKeyring
import com.vitorpamplona.quartz.concord.cord04Roles.ChannelEntity
import com.vitorpamplona.quartz.concord.cord04Roles.ChannelOverwrite
import com.vitorpamplona.quartz.concord.cord04Roles.ConcordPermissions
import com.vitorpamplona.quartz.concord.cord04Roles.ControlEdition
import com.vitorpamplona.quartz.concord.cord04Roles.RoleEntity
import com.vitorpamplona.quartz.concord.cord05Invites.ConcordInviteVend
import com.vitorpamplona.quartz.concord.cord06Rekey.ChannelRekeyOutcome
import com.vitorpamplona.quartz.concord.cord06Rekey.ConcordChannelRekey
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Private Channels end to end, headless (CORD-03 §1-2, CORD-04 §2, CORD-05 §6, CORD-06 §1-2): create
 * with an access Role, vend on grant through a Direct Invite limited to the gained channel, the
 * recipient's click-free adoption, rotate on revoke to the remaining entitled set, and each member's
 * receive (the kept adopts, the cut drops the key and records the cut). Plus privatise/publicise.
 */
class ConcordPrivateChannelsTest {
    private val owner = NostrSignerInternal(KeyPair())
    private val alice = NostrSignerInternal(KeyPair())
    private val bob = NostrSignerInternal(KeyPair())

    private class World(
        val community: NewConcordCommunity,
        val editions: MutableList<ControlEdition>,
    ) {
        fun add(wrap: Event) {
            editions += ConcordActions.controlEditions(listOf(wrap), community.controlPlane)
        }

        fun state(): ConcordCommunityState = ConcordCommunityState.fold(editions, community.communityId, community.ownerPubKey)
    }

    private suspend fun world(): World {
        val c = ConcordCommunityFactory.create(owner, "Nostrichs", createdAt = 1L, relays = listOf("wss://relay.example"))
        return World(c, ConcordActions.controlEditions(c.genesisWraps, c.controlPlane).toMutableList())
    }

    private fun entryOf(
        c: NewConcordCommunity,
        channels: List<PrivateChannelKey> = emptyList(),
    ) = ConcordCommunityListEntry(
        id = c.communityIdHex,
        owner = c.ownerPubKey,
        ownerSalt = c.ownerSalt.toHexKey(),
        root = c.communityRoot.toHexKey(),
        rootEpoch = c.rootEpoch,
        controlPk = c.controlPkHex,
        privateChannels = channels,
        relays = listOf("wss://relay.example"),
        name = "Nostrichs",
        addedAt = 1_000L,
    )

    @Test
    fun aPrivateChannelIsVendedOnGrantAndRotatedOnRevoke() =
        runTest {
            val w = world()
            val c = w.community
            val cid = c.communityId

            // 1. Create: an access Role at the bottom of the roster, the channel flagged private, a key at epoch 0.
            val build = assertNotNull(ConcordPrivateChannels.create(owner, c.controlPlane, cid, "mods", null, w.editions, w.state().authority, c.ownerPubKey, 2L))
            build.wraps.forEach { w.add(it) }
            val ch = build.channelIdHex
            assertEquals(0L, build.key.epoch)
            assertTrue(ch in w.state().privateChannelIds)
            val role = assertNotNull(w.state().roles[build.roleIdHex])
            assertEquals("channel", role.scope?.kind)
            assertEquals(ch, role.scope?.channelId)
            assertEquals("0", role.permissions)
            val ownerEntry = assertNotNull(ConcordChannelKeyring.withChannelKey(entryOf(c), build.key))

            // 2. Grant alice and bob the access Role: both gained the channel.
            val beforeGrant = w.state()
            w.add(ConcordModeration.grant(owner, c.controlPlane, cid, alice.pubKey, listOf(build.roleIdHex), w.editions, 3L, owner = c.ownerPubKey))
            w.add(ConcordModeration.grant(owner, c.controlPlane, cid, bob.pubKey, listOf(build.roleIdHex), w.editions, 3L, owner = c.ownerPubKey))
            val granted = ConcordPrivateChannels.accessChanges(beforeGrant, w.state()).single()
            assertEquals(setOf(alice.pubKey, bob.pubKey), granted.gained)

            // 3. Vend: a Direct Invite limited to the gained channel, from staff, adopted by alice without a click.
            val draft = assertIs<ConcordDirectInviteDraft.Ready>(ConcordActions.draftDirectInvite(ownerEntry, w.state(), owner.pubKey, alice.pubKey, onlyChannelIds = setOf(ch)))
            assertEquals(listOf(ch), draft.invite.channels.map { it.id })
            val aliceHeld = entryOf(c)
            assertEquals(
                ConcordInviteVend.CatchUpVerdict.ADOPT,
                ConcordInviteVend.judgeCatchUp(w.state().authority, w.state().privateChannelIds, alice.pubKey, owner.pubKey, draft.invite, aliceHeld),
            )
            val aliceEntry = assertNotNull(ConcordInviteVend.adoptCatchUp(aliceHeld, draft.invite))
            val bobEntry = assertNotNull(ConcordChannelKeyring.withChannelKey(entryOf(c), build.key))
            assertEquals(build.key.key, ConcordChannelKeyring.heldKey(aliceEntry, ch)?.key)

            // 4. Revoke bob: he lost the channel, so the owner rotates it to the remaining entitled set.
            val beforeRevoke = w.state()
            w.add(ConcordModeration.grant(owner, c.controlPlane, cid, bob.pubKey, emptyList(), w.editions, 4L, owner = c.ownerPubKey))
            val revoked = ConcordPrivateChannels.accessChanges(beforeRevoke, w.state()).single()
            assertEquals(setOf(bob.pubKey), revoked.lost)
            val keep = ConcordPrivateChannels.keepSet(w.state(), ch, owner.pubKey)
            assertEquals(setOf(owner.pubKey, alice.pubKey), keep)
            assertTrue(ConcordPrivateChannels.canRotate(w.state().authority, owner.pubKey, revoked.lost))
            // A plain member can't rotate anyone out.
            assertFalse(ConcordPrivateChannels.canRotate(w.state().authority, alice.pubKey, setOf(bob.pubKey)))

            val newKey = ConcordChannelRekey.mintKey()
            val held = assertNotNull(ConcordChannelKeyring.heldKey(ownerEntry, ch))
            val wraps = ConcordPrivateChannels.buildRotation(owner, c.communityRoot, held, newKey, keep, 5L, authority = null)

            // 5. Receive: alice adopts epoch 1, bob is cut and the cut is recorded.
            val aliceOut = ConcordPrivateChannels.receive(aliceEntry, wraps, w.editions, w.state().authority, alice)
            val adopted = assertIs<ChannelRekeyOutcome.Adopted>(aliceOut[ch])
            assertEquals(1L, adopted.epoch)
            val aliceNext = assertNotNull(ConcordPrivateChannels.applyOutcome(aliceEntry, aliceOut, mapOf(ch to 0L)))
            assertEquals(newKey.toHexKey(), ConcordChannelKeyring.heldKey(aliceNext, ch)?.key)
            assertEquals(1L, ConcordChannelKeyring.heldKey(aliceNext, ch)?.epoch)

            val bobOut = ConcordPrivateChannels.receive(bobEntry, wraps, w.editions, w.state().authority, bob)
            assertEquals(1L, assertIs<ChannelRekeyOutcome.Removed>(bobOut[ch]).epoch)
            val bobNext = assertNotNull(ConcordPrivateChannels.applyOutcome(bobEntry, bobOut, mapOf(ch to 0L)))
            assertNull(ConcordChannelKeyring.heldKey(bobNext, ch))
            assertEquals(mapOf(ch to 1L), ConcordChannelKeyring.cutsOf(bobNext))
            // The stale epoch-0 key can't come back through a bundle.
            assertTrue(ConcordInviteVend.catchUpChannelIds(bobNext, draft.invite).isEmpty())

            // A result computed from a stale epoch never rolls the List back.
            assertNull(ConcordPrivateChannels.applyOutcome(aliceNext, aliceOut, mapOf(ch to 0L)))
        }

    /**
     * CORD-06 §3 "Authority": a Channel rotation takes MANAGE_CHANNELS **or BAN**, so a moderator who
     * can only ban still cuts the banned member from the Private Channels they could read, and every
     * reader honors that rotation.
     */
    @Test
    fun aBanCutsTheBannedMemberFromAPrivateChannelEvenFromAModeratorWhoCanOnlyBan() =
        runTest {
            val w = world()
            val c = w.community
            val cid = c.communityId
            val build = assertNotNull(ConcordPrivateChannels.create(owner, c.controlPlane, cid, "vault", null, w.editions, w.state().authority, c.ownerPubKey, 2L))
            build.wraps.forEach { w.add(it) }
            val ch = build.channelIdHex
            val modRole = RandomInstance.bytes(32)
            w.add(ConcordModeration.defineRole(owner, c.controlPlane, cid, modRole, RoleEntity(name = "Mod", position = 1, permissions = ConcordPermissions.of(ConcordPermissions.BAN).toWire()), w.editions, 3L, owner = c.ownerPubKey))
            // The access Role sits at the bottom of the roster: below Mod once both exist.
            w.add(ConcordModeration.defineRole(owner, c.controlPlane, cid, build.roleIdHex.hexToByteArray(), w.state().roles[build.roleIdHex]!!.copy(position = 2), w.editions, 3L, owner = c.ownerPubKey))
            w.add(ConcordModeration.grant(owner, c.controlPlane, cid, alice.pubKey, listOf(build.roleIdHex, modRole.toHexKey()), w.editions, 4L, owner = c.ownerPubKey))
            w.add(ConcordModeration.grant(owner, c.controlPlane, cid, bob.pubKey, listOf(build.roleIdHex), w.editions, 4L, owner = c.ownerPubKey))

            // Alice (BAN only) bans bob: he lost the channel, and she may rotate it.
            val before = w.state()
            w.add(ConcordModeration.ban(alice, c.controlPlane, cid, bob.pubKey, w.editions, 5L, owner = c.ownerPubKey))
            val after = w.state()
            assertTrue(after.authority.isBanned(bob.pubKey))
            assertEquals(setOf(bob.pubKey), ConcordPrivateChannels.accessChanges(before, after).single().lost)
            assertTrue(ConcordPrivateChannels.canRotate(after.authority, alice.pubKey, setOf(bob.pubKey)))
            // BAN is no licence over a peer or the owner.
            assertFalse(ConcordPrivateChannels.canRotate(after.authority, alice.pubKey, setOf(owner.pubKey)))

            val keep = ConcordPrivateChannels.keepSet(after, ch, alice.pubKey)
            assertEquals(setOf(owner.pubKey, alice.pubKey), keep)
            val newKey = ConcordChannelRekey.mintKey()
            val aliceEntry = assertNotNull(ConcordChannelKeyring.withChannelKey(entryOf(c), build.key))
            val citation = assertNotNull(ConcordReceive.rotationCitation(aliceEntry, w.editions, alice.pubKey))
            val wraps = ConcordPrivateChannels.buildRotation(alice, c.communityRoot, build.key, newKey, keep, 6L, citation)

            val ownerOut = ConcordPrivateChannels.receive(assertNotNull(ConcordChannelKeyring.withChannelKey(entryOf(c), build.key)), wraps, w.editions, after.authority, owner)
            assertContentEquals(newKey, assertIs<ChannelRekeyOutcome.Adopted>(ownerOut[ch]).key)
            val bobOut = ConcordPrivateChannels.receive(assertNotNull(ConcordChannelKeyring.withChannelKey(entryOf(c), build.key)), wraps, w.editions, after.authority, bob)
            assertIs<ChannelRekeyOutcome.Removed>(bobOut[ch])
        }

    /**
     * A ban whose rotation no relay took: the Banlist holds the member, so repeating the ban moves
     * nothing between the folds, yet they still read the channel. The plan must name it until the
     * key is newer than the ban, with or without the roles stripped.
     */
    @Test
    fun repeatingABanRotatesTheChannelsItsFirstAttemptLeftOpen() =
        runTest {
            val w = world()
            val c = w.community
            val cid = c.communityId
            val build = assertNotNull(ConcordPrivateChannels.create(owner, c.controlPlane, cid, "vault", null, w.editions, w.state().authority, c.ownerPubKey, 2L))
            build.wraps.forEach { w.add(it) }
            val other = assertNotNull(ConcordPrivateChannels.create(owner, c.controlPlane, cid, "other", null, w.editions, w.state().authority, c.ownerPubKey, 2L))
            other.wraps.forEach { w.add(it) }
            val ch = build.channelIdHex
            w.add(ConcordModeration.grant(owner, c.controlPlane, cid, bob.pubKey, listOf(build.roleIdHex), w.editions, 3L, owner = c.ownerPubKey))
            val entry = entryOf(c, listOf(build.key, other.key))

            w.add(ConcordModeration.ban(owner, c.controlPlane, cid, bob.pubKey, w.editions, 10L, owner = c.ownerPubKey))
            w.add(ConcordModeration.grant(owner, c.controlPlane, cid, bob.pubKey, emptyList(), w.editions, 10L, owner = c.ownerPubKey))
            // A later ban of someone else names bob again; his ban still dates from 10.
            w.add(ConcordModeration.ban(owner, c.controlPlane, cid, alice.pubKey, w.editions, 30L, owner = c.ownerPubKey))

            val banned = w.state()
            assertTrue(ConcordPrivateChannels.accessChanges(banned, banned).isEmpty())
            val owed = ConcordPrivateChannels.accessPlan(entry, banned, banned, w.editions, banned = bob.pubKey).single()
            assertEquals(ch, owed.channelIdHex)
            assertEquals(setOf(bob.pubKey), owed.lost)
            assertTrue(owed.rotate)
            // Alice could read neither channel, so her ban owes nothing.
            assertTrue(ConcordPrivateChannels.accessPlan(entry, banned, banned, w.editions, banned = alice.pubKey).isEmpty())

            // Rotated since: repeating the ban owes nothing.
            val rotated = assertNotNull(ConcordChannelKeyring.withRotatedKey(entry, ch, ConcordChannelRekey.mintKey().toHexKey(), 1L, retiredAt = 20L))
            assertTrue(ConcordPrivateChannels.accessPlan(rotated, banned, banned, w.editions, banned = bob.pubKey).isEmpty())
        }

    /** A rotation started and never finished (a revoke, a kick) is retried by the next access change. */
    @Test
    fun anUnfinishedRotationIsPartOfTheNextPlan() =
        runTest {
            val w = world()
            val c = w.community
            val build = assertNotNull(ConcordPrivateChannels.create(owner, c.controlPlane, c.communityId, "vault", null, w.editions, w.state().authority, c.ownerPubKey, 2L))
            build.wraps.forEach { w.add(it) }
            val entry = entryOf(c, listOf(build.key))
            val reserved = listOf(ConcordPrivateChannels.reservationId(build.key))
            val step = ConcordPrivateChannels.accessPlan(entry, w.state(), w.state(), w.editions, reserved = reserved).single()
            assertTrue(step.rotate)
            assertTrue(step.lost.isEmpty())
            val moved = assertNotNull(ConcordChannelKeyring.withRotatedKey(entry, build.channelIdHex, ConcordChannelRekey.mintKey().toHexKey(), 1L))
            assertTrue(ConcordPrivateChannels.accessPlan(moved, w.state(), w.state(), w.editions, reserved = reserved).isEmpty())
        }

    /** A reserved key someone cut since may already hold is delivered, but it can't be the last rotation. */
    @Test
    fun aReservedKeyMayHaveReachedSomeoneCutSince() {
        val key = ConcordChannelRekey.mintKey()
        val everyone = setOf(owner.pubKey, alice.pubKey, bob.pubKey)
        val left = setOf(owner.pubKey, alice.pubKey)
        assertTrue(ReservedChannelKey(key, everyone).mayHaveReachedOthers(left))
        assertFalse(ReservedChannelKey(key, left).mayHaveReachedOthers(left))
        assertFalse(ReservedChannelKey(key, left).mayHaveReachedOthers(everyone))
        assertTrue(ReservedChannelKey(key, null).mayHaveReachedOthers(left))
    }

    /** On Roles v2 a Private Channel is opened by overwrites (CORD-04 §8), not by Roles scoped to it. */
    @Test
    fun onRolesV2TheKeepSetAndTheCutFollowTheChannelsOverwrites() =
        runTest {
            val w = world()
            val c = w.community
            val cid = c.communityId
            w.add(ConcordModeration.switchToRolesV2(owner, c.controlPlane, cid, w.editions, 2L, owner = c.ownerPubKey))
            val roleId = RandomInstance.bytes(32)
            w.add(ConcordModeration.defineRole(owner, c.controlPlane, cid, roleId, RoleEntity(name = "Insiders", position = 1, permissions = "0"), w.editions, 3L, owner = c.ownerPubKey))
            w.add(ConcordModeration.grant(owner, c.controlPlane, cid, alice.pubKey, listOf(roleId.toHexKey()), w.editions, 4L, owner = c.ownerPubKey))

            val ch = "4c".repeat(32)
            val view = ConcordPermissions.of(ConcordPermissions.VIEW_CHANNEL)
            val overwrites =
                listOf(
                    ChannelOverwrite(ch, ChannelOverwrite.ROLE, roleId.toHexKey(), view, ConcordPermissions.NONE),
                    ChannelOverwrite(ch, ChannelOverwrite.MEMBER, bob.pubKey, view, ConcordPermissions.NONE),
                )

            fun state() = w.state().let { s -> s.copy(channels = s.channels + (ch to ConcordChannel(ch, ChannelEntity(name = "vault", private = true))), overwrites = overwrites) }

            assertTrue(state().isRolesV2)
            assertEquals(setOf(owner.pubKey, alice.pubKey, bob.pubKey), ConcordPrivateChannels.entitledMembers(state(), ch))

            val before = state()
            w.add(ConcordModeration.ban(owner, c.controlPlane, cid, bob.pubKey, w.editions, 5L, owner = c.ownerPubKey))
            val change = ConcordPrivateChannels.accessChanges(before, state()).single()
            assertEquals(ch, change.channelIdHex)
            assertEquals(setOf(bob.pubKey), change.lost)
            assertTrue(change.gained.isEmpty())
            assertEquals(setOf(owner.pubKey, alice.pubKey), ConcordPrivateChannels.keepSet(state(), ch, owner.pubKey))
        }

    @Test
    fun aRotationFromAMemberWithoutAuthorityIsIgnored() =
        runTest {
            val w = world()
            val c = w.community
            val build = assertNotNull(ConcordPrivateChannels.create(owner, c.controlPlane, c.communityId, "mods", null, w.editions, w.state().authority, c.ownerPubKey, 2L))
            build.wraps.forEach { w.add(it) }
            w.add(ConcordModeration.grant(owner, c.controlPlane, c.communityId, alice.pubKey, listOf(build.roleIdHex), w.editions, 3L, owner = c.ownerPubKey))
            w.add(ConcordModeration.grant(owner, c.controlPlane, c.communityId, bob.pubKey, listOf(build.roleIdHex), w.editions, 3L, owner = c.ownerPubKey))
            val aliceEntry = assertNotNull(ConcordChannelKeyring.withChannelKey(entryOf(c), build.key))

            // Bob holds the key but no MANAGE_CHANNELS: holding a key is never authority (CORD-06 §3).
            val forged = ConcordPrivateChannels.buildRotation(bob, c.communityRoot, build.key, ConcordChannelRekey.mintKey(), setOf(bob.pubKey), 5L, authority = null)
            assertTrue(ConcordPrivateChannels.receive(aliceEntry, forged, w.editions, w.state().authority, alice).isEmpty())
        }

    @Test
    fun aSessionWatchesAndBuffersItsChannelRekeys() =
        runTest {
            val c = world().community
            val chId = ByteArray(32) { 0x5C }
            val key = PrivateChannelKey(chId.toHexKey(), "10".repeat(32), 3, "mods")
            val entry = entryOf(c, listOf(key))
            val session = ConcordCommunitySession(entry, alice.pubKey)

            // The next LOOKAHEAD channel epochs past the held one, under the current root.
            val next = ConcordChannelRekey.address(c.communityRoot, chId, 4).publicKeyHex
            assertTrue(next in session.channelRekeyAddresses())
            assertTrue(ConcordChannelRekey.address(c.communityRoot, chId, 3 + ConcordChannelRekey.LOOKAHEAD.toLong()).publicKeyHex in session.channelRekeyAddresses())
            assertFalse(ConcordChannelRekey.address(c.communityRoot, chId, 3).publicKeyHex in session.channelRekeyAddresses())
            assertTrue(session.ownsPlane(next))
            // Also subscribed with the auxiliary planes.
            assertTrue(ConcordSubscriptionPlanner.auxiliaryPlaneSubs(listOf(entry)).any { it.pubKeyHex == next })

            val wraps = ConcordPrivateChannels.buildRotation(owner, c.communityRoot, key, ConcordChannelRekey.mintKey(), setOf(alice.pubKey), 5L, null)
            assertEquals(ConcordIngestOutcome.STRUCTURAL, session.ingest(wraps.single()))
            assertEquals(ConcordIngestOutcome.NON_STRUCTURAL, session.ingest(wraps.single()))
            assertEquals(listOf(wraps.single().id), session.pendingChannelRekeyWraps().map { it.id })
        }

    /**
     * Armada's ban is a Refounding: in one second it publishes the base rekey and each Private
     * Channel's rekey, the latter sealed under the PRIOR root (CORD-06 §3). The old session buffers
     * the channel rekey, the base-rekey drain adopts the new root first, and the registry rebuilds
     * the session. The live subscription's `since` is already past the wrap, so a rebuild that
     * drops the buffer leaves the channel unreadable until a restart re-fetches it.
     */
    @Test
    fun aChannelRekeyBufferedBeforeARefoundingSurvivesTheSessionRebuild() =
        runTest {
            val w = world()
            val c = w.community
            val build = assertNotNull(ConcordPrivateChannels.create(owner, c.controlPlane, c.communityId, "mods", null, w.editions, w.state().authority, c.ownerPubKey, 2L))
            build.wraps.forEach { w.add(it) }
            w.add(ConcordModeration.grant(owner, c.controlPlane, c.communityId, alice.pubKey, listOf(build.roleIdHex), w.editions, 3L, owner = c.ownerPubKey))
            val ch = build.channelIdHex
            val aliceEntry = assertNotNull(ConcordChannelKeyring.withChannelKey(entryOf(c), build.key))

            val registry = ConcordSessionRegistry()
            registry.sync(listOf(aliceEntry), alice.pubKey)

            // The Refounding's channel rekey, sealed under the prior (current) root, lands first.
            val newKey = ConcordChannelRekey.mintKey()
            val rekey = ConcordPrivateChannels.buildRotation(owner, c.communityRoot, build.key, newKey, setOf(alice.pubKey), 5L, authority = null).single()
            assertTrue(registry.ingest(rekey).claimed)

            // The base-rekey drain adopts the new root; the registry rebuilds the session at epoch 1.
            val refounded = ConcordReceive.withAdoptedRoot(aliceEntry, RandomInstance.bytes(32), c.rootEpoch + 1)
            assertEquals(setOf(c.communityIdHex), registry.sync(listOf(refounded), alice.pubKey))
            val session = assertNotNull(registry.sessionFor(c.communityIdHex))
            assertEquals(c.rootEpoch + 1, session.entry.rootEpoch)

            // The rebuilt session still holds the rotation, and the channel-rekey drain adopts from it.
            assertEquals(listOf(rekey.id), session.pendingChannelRekeyWraps().map { it.id })
            val out = ConcordPrivateChannels.receive(session.entry, session.pendingChannelRekeyWraps(), w.editions, w.state().authority, alice)
            val adopted = assertIs<ChannelRekeyOutcome.Adopted>(out[ch])
            assertEquals(build.key.epoch + 1, adopted.epoch)
            assertContentEquals(newKey, adopted.key)
        }

    @Test
    fun privatizeClimbsTheChannelEpochAndPublicizeFlipsTheFlagBack() =
        runTest {
            val w = world()
            val c = w.community
            val general = c.generalChannelIdHex
            val standing = assertNotNull(w.state().channels[general]).definition
            assertFalse(standing.private)

            val build = assertNotNull(ConcordPrivateChannels.privatize(owner, c.controlPlane, entryOf(c), general, standing, "insiders", w.editions, w.state().authority, 2L))
            build.wraps.forEach { w.add(it) }
            // The first privatisation is epoch 1 (CORD-03 §2); a floor seen on the wire lifts it.
            assertEquals(1L, build.key.epoch)
            assertTrue(general in w.state().privateChannelIds)
            assertEquals("insiders", w.state().roles[build.roleIdHex]?.name)
            val later = assertNotNull(ConcordPrivateChannels.privatize(owner, c.controlPlane, entryOf(c), general, standing, null, w.editions, w.state().authority, 2L, observedFloor = 4))
            assertEquals(5L, later.key.epoch)
            // Already private: nothing to do.
            assertNull(ConcordPrivateChannels.privatize(owner, c.controlPlane, entryOf(c), general, w.state().channels[general]!!.definition, null, w.editions, w.state().authority, 2L))

            val flip = assertNotNull(ConcordPrivateChannels.publicize(owner, c.controlPlane, c.communityId, general, w.state().channels[general]!!.definition, w.editions, c.ownerPubKey, 3L))
            w.add(flip)
            assertFalse(general in w.state().privateChannelIds)
            // The held private-era key keeps reading its history once the channel is public again.
            val heldEntry = assertNotNull(ConcordChannelKeyring.withChannelKey(entryOf(c), build.key))
            val planes = ConcordActions.historicalChannelPlanes(heldEntry, general, isPrivate = false)
            assertTrue(planes.any { it.epoch == 1L })
            // And the next privatisation climbs past it.
            assertEquals(2L, ConcordChannelKeyring.nextChannelEpoch(heldEntry, general))
            assertTrue(general.hexToByteArray().size == 32)
        }

    @Test
    fun aConversionToPrivateHandsTheKeyToAKeylessMemberAndExtendsAnEarlierEra() =
        runTest {
            val w = world()
            val c = w.community
            val general = c.generalChannelIdHex
            val root = PrivateChannelKey(general, c.communityRoot.toHexKey(), 0)

            // Armada's privatiseChannel: the sealed edition flags the channel private, and a rotation
            // at epoch 1 committing to (0, community_root) carries the key to the audience.
            val build = assertNotNull(ConcordPrivateChannels.privatize(owner, c.controlPlane, entryOf(c), general, w.state().channels[general]!!.definition, null, w.editions, w.state().authority, 2L))
            build.wraps.forEach { w.add(it) }
            val first = build.key.key.hexToByteArray()
            val wraps1 = ConcordPrivateChannels.buildRotation(owner, c.communityRoot, root, first, setOf(owner.pubKey, alice.pubKey), 3L, authority = null)

            val aliceEntry = entryOf(c)
            val keyless = ConcordPrivateChannels.keylessPrivateChannels(aliceEntry, w.state())
            assertEquals(listOf(general), keyless)
            // Watched, and subscribed through the folded state's planes.
            val address = ConcordChannelRekey.address(c.communityRoot, general.hexToByteArray(), 1).publicKeyHex
            assertTrue(address in ConcordPrivateChannels.watchKeys(aliceEntry, keyless))
            assertTrue(ConcordSubscriptionPlanner.channelPlaneSubs(aliceEntry, w.state()).any { it.pubKeyHex == address })

            val out1 = ConcordPrivateChannels.receive(aliceEntry, wraps1, w.editions, w.state().authority, alice, keyless = keyless)
            val adopted1 = assertIs<ChannelRekeyOutcome.Adopted>(out1[general])
            assertEquals(1L, adopted1.epoch)
            // The root is not a channel key: it is never kept as a prior.
            assertTrue(adopted1.steppedOver.isEmpty())
            val aliceNext = assertNotNull(ConcordPrivateChannels.applyOutcome(aliceEntry, out1, emptyMap()))
            assertEquals(build.key.key, ConcordChannelKeyring.heldKey(aliceNext, general)?.key)

            // Bob was left out of the conversion and holds nothing: no key, and no cut either.
            val bobOut = ConcordPrivateChannels.receive(entryOf(c), wraps1, w.editions, w.state().authority, bob, keyless = keyless)
            assertTrue(bobOut.isEmpty())

            // Public again, then private again: the second conversion commits to (1, community_root),
            // not to the epoch-1 key alice holds, and still extends her chain (Armada convertsChannel).
            w.add(assertNotNull(ConcordPrivateChannels.publicize(owner, c.controlPlane, c.communityId, general, w.state().channels[general]!!.definition, w.editions, c.ownerPubKey, 4L)))
            val second = ConcordChannelRekey.mintKey()
            val wraps2 = ConcordPrivateChannels.buildRotation(owner, c.communityRoot, PrivateChannelKey(general, c.communityRoot.toHexKey(), 1), second, setOf(owner.pubKey, alice.pubKey), 5L, authority = null)
            val out2 = ConcordPrivateChannels.receive(aliceNext, wraps2, w.editions, w.state().authority, alice)
            val adopted2 = assertIs<ChannelRekeyOutcome.Adopted>(out2[general])
            assertEquals(2L, adopted2.epoch)
            val aliceThird = assertNotNull(ConcordPrivateChannels.applyOutcome(aliceNext, out2, mapOf(general to 1L)))
            assertEquals(second.toHexKey(), ConcordChannelKeyring.heldKey(aliceThird, general)?.key)
            // The first era's key stays, to read its own history.
            assertTrue(ConcordChannelKeyring.historicalKeys(aliceThird, general).any { it.epoch == 1L && it.key == build.key.key })

            // A conversion from a member without MANAGE_CHANNELS hands nothing over.
            val forged = ConcordPrivateChannels.buildRotation(bob, c.communityRoot, root, ConcordChannelRekey.mintKey(), setOf(bob.pubKey, alice.pubKey), 6L, authority = null)
            assertTrue(ConcordPrivateChannels.receive(entryOf(c), forged, w.editions, w.state().authority, alice, keyless = keyless).isEmpty())
        }

    @Test
    fun publicizePublishesThePrivateEraInHistoryForMembersWhoNeverHeldItsKey() =
        runTest {
            val w = world()
            val c = w.community
            val general = c.generalChannelIdHex
            val standing = assertNotNull(w.state().channels[general]).definition
            val build = assertNotNull(ConcordPrivateChannels.privatize(owner, c.controlPlane, entryOf(c), general, standing, "insiders", w.editions, w.state().authority, 2L))
            build.wraps.forEach { w.add(it) }
            val heldEntry = assertNotNull(ConcordChannelKeyring.withChannelKey(entryOf(c), build.key))

            // CORD-03 §2: on the legacy Roster @everyone always reads the history, so the private
            // era's plane is published, never one keyed by the root.
            assertTrue(w.state().everyoneReadsHistory(general))
            val history = ConcordActions.privateEraHistory(heldEntry, general)
            assertEquals(listOf(1L), history.map { it.epoch })
            val privatePlane = ConcordActions.privateChannel(build.key.key.hexToByteArray(), general.hexToByteArray(), 1L)
            assertEquals(privatePlane.publicKeyHex, history.single().key.publicKeyHex)

            val flip = assertNotNull(ConcordPrivateChannels.publicize(owner, c.controlPlane, c.communityId, general, w.state().channels[general]!!.definition, w.editions, c.ownerPubKey, 3L, history))
            w.add(flip)
            val channel = assertNotNull(w.state().channels[general])
            assertFalse(channel.definition.private)
            assertEquals(listOf(privatePlane.publicKeyHex), channel.history.map { it.key.publicKeyHex })

            // A member who joined later, holding no private key, reads that plane off the metadata.
            val planes = ConcordActions.historicalChannelPlanes(entryOf(c), general, isPrivate = false, published = channel.history)
            val fromHistory = assertNotNull(planes.firstOrNull { it.key.publicKeyHex == privatePlane.publicKeyHex })
            assertEquals(1L, fromHistory.epoch)
            assertContentEquals(privatePlane.conversationKey, fromHistory.key.conversationKey)
            // The holder sees it once: its own key wins.
            assertEquals(1, ConcordActions.historicalChannelPlanes(heldEntry, general, isPrivate = false, published = channel.history).count { it.key.publicKeyHex == privatePlane.publicKeyHex })
        }

    @Test
    fun aRefoundingsPastRootLandsInEachPublicChannelsHistoryOnce() =
        runTest {
            val w = world()
            val c = w.community
            val general = c.generalChannelIdHex
            val moved =
                ConcordCommunityListEntry(
                    id = c.communityIdHex,
                    owner = c.ownerPubKey,
                    ownerSalt = c.ownerSalt.toHexKey(),
                    root = RandomInstance.bytes(32).toHexKey(),
                    rootEpoch = 1L,
                    controlPk = c.controlPkHex,
                    heldRoots = listOf(HeldRoot(0L, c.communityRoot.toHexKey())),
                    relays = listOf("wss://relay.example"),
                    name = "Nostrichs",
                    addedAt = 1_000L,
                )
            // A plane that holds nothing is never published, and only a manager publishes.
            assertTrue(ConcordPrivateChannels.pastRootHistoryEditions(owner, c.controlPlane, moved, w.state(), w.editions, 5L) { false }.isEmpty())
            assertTrue(ConcordPrivateChannels.pastRootHistoryEditions(alice, c.controlPlane, moved, w.state(), w.editions, 5L).isEmpty())

            val wraps = ConcordPrivateChannels.pastRootHistoryEditions(owner, c.controlPlane, moved, w.state(), w.editions, 5L)
            assertEquals(w.state().orderedChannels.count { !it.definition.private }, wraps.size)
            wraps.forEach { w.add(it) }
            val history = assertNotNull(w.state().channels[general]).history
            assertEquals(listOf(0L), history.map { it.epoch })
            assertEquals(ConcordActions.publicChannel(c.communityRoot, general.hexToByteArray(), 0L).publicKeyHex, history.single().key.publicKeyHex)
            // Already published: the next pass has nothing to add.
            assertTrue(ConcordPrivateChannels.pastRootHistoryEditions(owner, c.controlPlane, moved, w.state(), w.editions, 6L).isEmpty())
        }
}
