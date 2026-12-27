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
package com.vitorpamplona.amethyst.commons.model.nip29RelayGroups

import com.vitorpamplona.amethyst.commons.model.buzz.BuzzRelayDialect
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.model.cache.LocalCacheHost
import com.vitorpamplona.quartz.buzz.notifications.MemberAddedNotificationEvent
import com.vitorpamplona.quartz.buzz.notifications.MemberRemovedNotificationEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupAdminsEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMembersEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.utils.EventFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A Buzz relay republishes a channel's 39000, 39001 and 39002 together, in the same second, on every
 * membership change (buzz `emit_group_discovery_events`). The open channel must follow each one.
 */
class RelayGroupLiveRosterTest {
    private val relaySelf = "aa".repeat(32)
    private val owner = "bb".repeat(32)
    private val me = "cc".repeat(32)
    private val gid = "62a49daf-009c-4ab3-979e-d95162cc92b7"
    private val relay = RelayUrlNormalizer.normalize("ws://127.0.0.1:7502")

    @BeforeTest
    fun setUp() {
        BuzzRelayDialect.clearForTesting()
        BuzzRelayDialect.mark(relay)
    }

    @AfterTest
    fun tearDown() = BuzzRelayDialect.clearForTesting()

    private fun cache() =
        EventCache().apply {
            appHost =
                object : LocalCacheHost {
                    override val scope = CoroutineScope(Dispatchers.Unconfined)
                    override val isDebug = false
                    override val nip95Blobs = null
                    override val relayStats = null

                    override fun relaySelfPubKey(relay: NormalizedRelayUrl): HexKey = relaySelf

                    override fun relayInfo(relay: NormalizedRelayUrl) = Nip11RelayInformation(self = relaySelf)
                }
        }

    private var seq = 0

    private fun id() = (++seq).toString(16).padStart(64, '0')

    private fun metadata(createdAt: Long) = EventFactory.create(id(), relaySelf, createdAt, GroupMetadataEvent.KIND, arrayOf(arrayOf("d", gid), arrayOf("name", "n"), arrayOf("public"), arrayOf("t", "stream"), arrayOf("join_role", "member")), "", "22".repeat(64)) as GroupMetadataEvent

    private fun admins(
        createdAt: Long,
        vararg entries: Pair<String, String>,
    ) = EventFactory.create(id(), relaySelf, createdAt, GroupAdminsEvent.KIND, (listOf(arrayOf("d", gid), arrayOf("t", "stream")) + entries.map { arrayOf("p", it.first, it.second) }).toTypedArray(), "", "22".repeat(64)) as GroupAdminsEvent

    private fun members(
        createdAt: Long,
        vararg entries: Pair<String, String>,
    ) = EventFactory.create(id(), relaySelf, createdAt, GroupMembersEvent.KIND, (listOf(arrayOf("d", gid), arrayOf("t", "stream")) + entries.map { arrayOf("p", it.first, "", it.second) }).toTypedArray(), "", "22".repeat(64)) as GroupMembersEvent

    private fun EventCache.state(
        t: Long,
        admins: List<Pair<String, String>>,
        members: List<Pair<String, String>>,
    ) {
        justConsume(metadata(t), relay, true)
        justConsume(admins(t, *admins.toTypedArray()), relay, true)
        justConsume(members(t, *members.toTypedArray()), relay, true)
    }

    @Test
    fun anAdminWhoLeftAndCameBackAsAMemberIsAMember() {
        val cache = cache()
        cache.state(100, listOf(owner to "owner", me to "admin"), listOf(owner to "owner", me to "admin"))
        val channel = cache.getRelayGroupChannelIfExists(GroupId(gid, relay))!!
        assertEquals(RelayGroupMembership.ADMIN, channel.membershipOf(me))
        assertEquals(2, channel.memberCount())

        // Leave: the relay drops me from both lists.
        cache.state(101, listOf(owner to "owner"), listOf(owner to "owner"))
        assertEquals(1, channel.memberCount())
        assertEquals(false, channel.membershipOf(me) == RelayGroupMembership.ADMIN)

        // Re-added as a plain member.
        cache.state(102, listOf(owner to "owner"), listOf(owner to "owner", me to "member"))
        assertEquals(RelayGroupMembership.MEMBER, channel.membershipOf(me))
        assertEquals(2, channel.memberCount())
    }

    private fun notice(
        kind: Int,
        createdAt: Long,
    ) = EventFactory.create<Event>(id(), relaySelf, createdAt, kind, arrayOf(arrayOf("p", me), arrayOf("h", gid)), "", "22".repeat(64))

    @Test
    fun aRevokedLiveSubscriptionIsAskedAgainOnceInAWhile() {
        val channel = RelayGroupChannel(GroupId(gid, relay))
        assertEquals(0L, channel.liveGeneration.value)
        assertTrue(RelayGroupChannel.isAccessRevocation("restricted: channel access revoked"))
        assertFalse(RelayGroupChannel.isAccessRevocation("auth-required: please authenticate"))

        channel.onLiveSubscriptionRevoked(now = 1000)
        assertEquals(1L, channel.liveGeneration.value)
        // The relay ends the new one too: not again before the pause, so a refusing relay can't loop.
        channel.onLiveSubscriptionRevoked(now = 1010)
        assertEquals(1L, channel.liveGeneration.value)
        // A relay that keeps refusing is not asked again every 30 seconds: one retry per revocation.
        channel.onLiveSubscriptionRevoked(now = 1000 + RelayGroupChannel.RESUBSCRIBE_AFTER_REVOCATION_SECS)
        assertEquals(1L, channel.liveGeneration.value)
        channel.onLiveSubscriptionRevoked(now = 1000 + 10 * RelayGroupChannel.RESUBSCRIBE_AFTER_REVOCATION_SECS)
        assertEquals(1L, channel.liveGeneration.value)
        // Once the relay answers again, a later revocation asks again.
        channel.onLiveSubscriptionAnswered()
        channel.onLiveSubscriptionRevoked(now = 1000 + 11 * RelayGroupChannel.RESUBSCRIBE_AFTER_REVOCATION_SECS)
        assertEquals(2L, channel.liveGeneration.value)
    }

    @Test
    fun aMembershipNoticeReArmsTheRevocationRetry() {
        val channel = RelayGroupChannel(GroupId(gid, relay))
        channel.onLiveSubscriptionRevoked(now = 1000)
        assertEquals(1L, channel.liveGeneration.value)
        channel.onLiveSubscriptionRevoked(now = 2000)
        assertEquals(1L, channel.liveGeneration.value)
        channel.onMembershipNotice(createdAt = 2001)
        assertEquals(2L, channel.liveGeneration.value)
        channel.onLiveSubscriptionRevoked(now = 3000)
        assertEquals(3L, channel.liveGeneration.value)
    }

    @Test
    fun aNoticeOlderThanTheLiveSubscriptionAsksNothingAgain() {
        val channel = RelayGroupChannel(GroupId(gid, relay))
        channel.onLiveSubscriptionOpened(now = 5000)
        // History read at startup: already reflected in the subscription opened at 5000.
        channel.onMembershipNotice(createdAt = 4000)
        channel.onMembershipNotice(createdAt = 4500)
        assertEquals(0L, channel.liveGeneration.value)
        channel.onMembershipNotice(createdAt = 5001)
        assertEquals(1L, channel.liveGeneration.value)
    }

    @Test
    fun aMembershipNoticeMakesTheOpenChannelSubscribeAgain() {
        val cache = cache()
        cache.state(100, listOf(owner to "owner"), listOf(owner to "owner"))
        val channel = cache.getRelayGroupChannelIfExists(GroupId(gid, relay))!!
        assertEquals(0L, channel.liveGeneration.value)

        cache.justConsume(notice(MemberRemovedNotificationEvent.KIND, 101), relay, true)
        assertEquals(1L, channel.liveGeneration.value)
        cache.justConsume(notice(MemberAddedNotificationEvent.KIND, 102), relay, true)
        assertEquals(2L, channel.liveGeneration.value)
        // An older notice, read late from history, changes nothing.
        cache.justConsume(notice(MemberAddedNotificationEvent.KIND, 50), relay, true)
        assertEquals(2L, channel.liveGeneration.value)
    }
}
