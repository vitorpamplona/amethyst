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
import com.vitorpamplona.quartz.buzz.membershipAuthority.MembershipAuthority
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMembersEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.utils.EventFactory
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * NIP-MA (buzz #10398; buzz-app #5578, buzz-mobile #223): on a relay that advertises
 * `buzz-membership-authority`, a channel whose relay-signed 39000 names a `membership_authority` takes
 * its roster only from that key's 39002; elsewhere the tag means nothing and the relay's list stands.
 */
class RelayGroupMembershipAuthorityTest {
    private val relaySelf = "aa".repeat(32)
    private val authority = "a1".repeat(32)
    private val stranger = "b2".repeat(32)
    private val creator = "c3".repeat(32)
    private val bob = "d4".repeat(32)
    private val carol = "e5".repeat(32)
    private val gid = "3f2a7b1c-0d4e-4f5a-8b6c-9d0e1f2a3b4c"
    private val community = "6b1c9e2f-1a2b-4c3d-8e9f-0a1b2c3d4e5f"
    private val relay = RelayUrlNormalizer.normalize("ws://127.0.0.1:7501")
    private val now = TimeUtils.now()

    @BeforeTest
    fun setUp() {
        BuzzRelayDialect.clearForTesting()
        BuzzRelayDialect.mark(relay)
    }

    @AfterTest
    fun tearDown() = BuzzRelayDialect.clearForTesting()

    private fun cache(extensions: List<String>) =
        EventCache().apply {
            appHost =
                object : LocalCacheHost {
                    override val scope = CoroutineScope(Dispatchers.Unconfined)
                    override val isDebug = false
                    override val nip95Blobs = null
                    override val relayStats = null

                    override fun relaySelfPubKey(relay: NormalizedRelayUrl): HexKey = relaySelf

                    override fun relayInfo(relay: NormalizedRelayUrl) = Nip11RelayInformation(self = relaySelf, supported_extensions = extensions)
                }
        }

    private fun metadata(
        createdAt: Long,
        authority: String? = this.authority,
    ): GroupMetadataEvent {
        val tags =
            listOfNotNull(
                arrayOf("d", gid),
                arrayOf("name", "reviewers"),
                arrayOf("public"),
                arrayOf("t", "group"),
                arrayOf("P", creator),
                authority?.let { arrayOf("membership_authority", it) },
                arrayOf("community", community),
            ).toTypedArray()
        return EventFactory.create(createdAt.toString(16).padStart(64, '0'), relaySelf, createdAt, GroupMetadataEvent.KIND, tags, "", "22".repeat(64)) as GroupMetadataEvent
    }

    private fun list(
        signer: String,
        createdAt: Long,
        vararg members: Pair<String, String>,
        comm: String = community,
    ): GroupMembersEvent {
        val tags =
            (
                listOf(arrayOf("d", gid), arrayOf("t", "group"), arrayOf("P", creator), arrayOf("community", comm), arrayOf("valid_until", (createdAt + 3600).toString())) +
                    members.map { arrayOf("p", it.first, "", it.second) }
            ).toTypedArray()
        return EventFactory.create(createdAt.toString(16).padStart(64, '1'), signer, createdAt, GroupMembersEvent.KIND, tags, "", "22".repeat(64)) as GroupMembersEvent
    }

    private fun EventCache.channel() = getRelayGroupChannelIfExists(GroupId(gid, relay))!!

    @Test
    fun theAuthoritysListIsTheRosterAndTheRelaysIsNot() {
        val cache = cache(listOf(MembershipAuthority.NIP11_EXTENSION))
        cache.justConsume(metadata(now - 100), relay, true)
        assertEquals(authority, cache.channel().buzzMembershipAuthority)

        cache.justConsume(list(authority, now - 50, creator to "owner", bob to "member"), relay, true)
        assertEquals(setOf(creator, bob), cache.channel().members)

        // The relay's own list, and anyone else's, never count for this channel.
        cache.justConsume(list(relaySelf, now - 10, creator to "owner", carol to "member"), relay, true)
        cache.justConsume(list(stranger, now - 5, creator to "owner", carol to "member"), relay, true)
        assertEquals(setOf(creator, bob), cache.channel().members)

        // A newer list from the authority replaces it whole.
        cache.justConsume(list(authority, now - 1, creator to "owner"), relay, true)
        assertEquals(setOf(creator), cache.channel().members)
    }

    @Test
    fun aListThatCameBeforeTheMetadataWaitsForIt() {
        val cache = cache(listOf(MembershipAuthority.NIP11_EXTENSION))
        cache.justConsume(list(authority, now - 50, creator to "owner", bob to "member"), relay, true)
        cache.justConsume(metadata(now - 100), relay, true)
        assertEquals(setOf(creator, bob), cache.channel().members)
    }

    @Test
    fun aMalformedAuthorityListIsIgnored() {
        val cache = cache(listOf(MembershipAuthority.NIP11_EXTENSION))
        cache.justConsume(metadata(now - 100), relay, true)
        // Another community's list, and one with no owner.
        cache.justConsume(list(authority, now - 50, creator to "owner", bob to "member", comm = "00000000-0000-0000-0000-000000000000"), relay, true)
        cache.justConsume(list(authority, now - 40, bob to "member"), relay, true)
        assertEquals(emptySet(), cache.channel().members)
    }

    @Test
    fun withoutTheExtensionTheTagMeansNothing() {
        val cache = cache(emptyList())
        cache.justConsume(metadata(now - 100), relay, true)
        assertNull(cache.channel().buzzMembershipAuthority)
        cache.justConsume(list(authority, now - 50, creator to "owner", bob to "member"), relay, true)
        cache.justConsume(list(relaySelf, now - 60, creator to "owner", carol to "member"), relay, true)
        assertEquals(setOf(creator, carol), cache.channel().members)
    }

    @Test
    fun aHandoffBackToTheRelayRestoresTheRelaysList() {
        val cache = cache(listOf(MembershipAuthority.NIP11_EXTENSION))
        cache.justConsume(list(relaySelf, now - 300, creator to "owner", carol to "member"), relay, true)
        cache.justConsume(metadata(now - 200), relay, true)
        cache.justConsume(list(authority, now - 150, creator to "owner", bob to "member"), relay, true)
        assertEquals(setOf(creator, bob), cache.channel().members)
        // The relay re-signs the 39000 without an authority, and publishes its own newer list.
        cache.justConsume(metadata(now - 100, authority = null), relay, true)
        cache.justConsume(list(relaySelf, now - 90, creator to "owner", bob to "member", carol to "member"), relay, true)
        assertNull(cache.channel().buzzMembershipAuthority)
        assertEquals(setOf(creator, bob, carol), cache.channel().members)
    }

    @Test
    fun theRelaysListStopsBeingTheRosterOnceAnAuthorityIsNamed() {
        val cache = cache(listOf(MembershipAuthority.NIP11_EXTENSION))
        cache.justConsume(list(relaySelf, now - 300, creator to "owner", carol to "member"), relay, true)
        cache.justConsume(metadata(now - 200), relay, true)
        assertEquals(emptySet(), cache.channel().members)
    }

    @Test
    fun aRelayInfoThatLoadsLateStillHandsTheRosterToTheAuthority() {
        val extensions = mutableListOf<String>()
        val cache = cache(extensions)
        cache.justConsume(list(relaySelf, now - 300, creator to "owner", carol to "member"), relay, true)
        cache.justConsume(metadata(now - 200), relay, true)
        assertNull(cache.channel().buzzMembershipAuthority)
        assertEquals(setOf(creator, carol), cache.channel().members)

        // The NIP-11 arrives; the next member list the relay serves re-reads the 39000.
        extensions += MembershipAuthority.NIP11_EXTENSION
        cache.justConsume(list(authority, now - 150, creator to "owner", bob to "member"), relay, true)
        assertEquals(authority, cache.channel().buzzMembershipAuthority)
        assertEquals(setOf(creator, bob), cache.channel().members)
    }
}
