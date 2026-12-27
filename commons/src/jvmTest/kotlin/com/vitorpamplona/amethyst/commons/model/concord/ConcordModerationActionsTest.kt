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
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AccountConcordActions
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityFactory
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityListEntry
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityState
import com.vitorpamplona.quartz.concord.cord02Community.NewConcordCommunity
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordChannelFields
import com.vitorpamplona.quartz.concord.cord04Roles.ChannelEntity
import com.vitorpamplona.quartz.concord.cord04Roles.ConcordPermissions
import com.vitorpamplona.quartz.concord.cord04Roles.RoleEntity
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.utils.TimeUtils
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What a member may do through [AccountConcordActions] while a Timeout (CORD-04 §8) runs, and forum titles (CORD-03 §3). */
class ConcordModerationActionsTest {
    private val owner = NostrSignerInternal(KeyPair())
    private val mod = NostrSignerInternal(KeyPair())
    private val member = NostrSignerInternal(KeyPair())

    private class World(
        val community: NewConcordCommunity,
        val controlWraps: MutableList<Event>,
    ) {
        fun state(): ConcordCommunityState = ConcordCommunityState.fold(ConcordActions.controlEditions(controlWraps, community.controlPlane), community.communityId, community.ownerPubKey)
    }

    private suspend fun world(): World {
        val c = ConcordCommunityFactory.create(owner, "Nostrichs", createdAt = 1L, relays = listOf("wss://relay.example"))
        val w = World(c, c.genesisWraps.toMutableList())
        val roleId = ByteArray(32) { 7 }
        val role = RoleEntity(name = "Mod", position = 5, permissions = ConcordPermissions.of(ConcordPermissions.MODERATE_MEMBERS).toWire())
        w.controlWraps += ConcordModeration.defineRole(owner, c.controlPlane, c.communityId, roleId, role, ConcordActions.controlEditions(w.controlWraps, c.controlPlane), 2L, owner = c.ownerPubKey)
        w.controlWraps += ConcordModeration.grant(owner, c.controlPlane, c.communityId, mod.pubKey, listOf(roleId.toHexKey()), ConcordActions.controlEditions(w.controlWraps, c.controlPlane), 3L, owner = c.ownerPubKey)
        return w
    }

    /** [member]'s view of the community: the session holds [wraps], the account signs as [member]. */
    private fun actionsAsMember(
        c: NewConcordCommunity,
        wraps: List<Event>,
    ): AccountConcordActions = actionsAs(member, c, wraps).second

    /** [signer]'s view of the community and its account; the owner holds `control_root`. */
    private fun actionsAs(
        signer: NostrSignerInternal,
        c: NewConcordCommunity,
        wraps: List<Event>,
    ): Pair<INostrClient, AccountConcordActions> {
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
                controlRoot = if (signer == owner) c.controlRoot.toHexKey() else null,
            )
        val session = ConcordCommunitySession(entry, signer.pubKey) { _, _, _, _ -> }.also { s -> wraps.forEach { s.ingest(it) } }
        val client = mockk<INostrClient>(relaxed = true)
        val account =
            mockk<Account>(relaxed = true).also {
                // A cancelled scope: the eager feeds this class starts never run against the mocks.
                every { it.scope } returns CoroutineScope(Job().apply { cancel() })
                every { it.signer } returns signer
                every { it.isWriteable() } returns true
                every { it.concordSessions.sessionFor(c.communityIdHex) } returns session
                every { it.client } returns client
            }
        return client to AccountConcordActions(account)
    }

    private fun guestbook(c: NewConcordCommunity) = ConcordActions.guestbookPlane(c.communityRoot, c.communityId, c.rootEpoch)

    @Test
    fun aTimedOutMemberMayNotNameThemselves() =
        runTest {
            val w = world()
            val c = w.community
            val now = TimeUtils.now()
            assertTrue(actionsAsMember(c, w.controlWraps).canSetConcordNickname(c.communityIdHex, member.pubKey))

            val timeout = ConcordActions.buildGuestbookTimeout(mod, guestbook(c), member.pubKey, now + 600, w.state().authority.citationFor(mod.pubKey), now - 10, subMs = 0)
            val silenced = actionsAsMember(c, w.controlWraps + timeout)
            assertFalse(silenced.canSetConcordNickname(c.communityIdHex, member.pubKey))
            assertFalse(silenced.setConcordNickname(c.communityIdHex, member.pubKey, "Neo"))
        }

    @Test
    fun anOverLongForumTitleRefusesTheSend() =
        runTest {
            val w = world()
            val c = w.community
            val actions = actionsAsMember(c, w.controlWraps)
            assertFalse(actions.sendConcordChannelMessage(c.communityIdHex, c.generalChannelIdHex, "body", title = "t".repeat(257)))
            assertFalse(actions.sendConcordChannelImageMessage(c.communityIdHex, c.generalChannelIdHex, "", emptyList(), title = "t".repeat(257)))
        }

    @Test
    fun anUnchangedTopicPublishesNothing() =
        runTest {
            val w = world()
            val c = w.community
            // #general already carries the topic "tea" (CORD-03 §2).
            w.controlWraps +=
                ConcordModeration.defineChannel(
                    owner,
                    c.controlPlane,
                    c.communityId,
                    c.generalChannelId,
                    ChannelEntity(name = "general"),
                    ConcordActions.controlEditions(w.controlWraps, c.controlPlane),
                    4L,
                    owner = c.ownerPubKey,
                    fields = { ConcordChannelFields.withTopic(it, "tea") ?: it },
                )
            val (client, actions) = actionsAs(owner, c, w.controlWraps)

            // Saving the same topic, or the same one with surrounding blanks, sends no edition.
            assertTrue(actions.setConcordChannelTopic(c.communityIdHex, c.generalChannelIdHex, "tea"))
            assertTrue(actions.setConcordChannelTopic(c.communityIdHex, c.generalChannelIdHex, "  tea "))
            verify(exactly = 0) { client.publish(any(), any()) }

            // A changed topic does.
            assertTrue(actions.setConcordChannelTopic(c.communityIdHex, c.generalChannelIdHex, "coffee"))
            verify(exactly = 1) { client.publish(any(), any()) }
        }
}
