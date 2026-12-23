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
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityFactory
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityListEntry
import com.vitorpamplona.quartz.concord.cord02Community.NewConcordCommunity
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * "X is typing…" ends when X's message lands, not when the heartbeat ages out: otherwise the row
 * (and the channel-list preview) keeps saying they are typing under the message they just sent.
 */
class ConcordTypingClearsOnPostTest {
    private val owner = NostrSignerInternal(KeyPair())
    private val alice = NostrSignerInternal(KeyPair())
    private val bob = NostrSignerInternal(KeyPair())

    private fun entryFor(community: NewConcordCommunity) =
        ConcordCommunityListEntry(
            id = community.communityIdHex,
            owner = community.ownerPubKey,
            ownerSalt = community.ownerSalt.toHexKey(),
            root = community.communityRoot.toHexKey(),
            rootEpoch = community.rootEpoch,
            controlPk = community.controlPkHex,
            controlRoot = community.controlRoot.toHexKey(),
            relays = listOf("wss://r.example"),
            name = "Nostrichs",
        )

    @Test
    fun aMessageClearsItsAuthorsTypingButNotAnyoneElses() =
        runTest {
            val community = ConcordCommunityFactory.create(owner, "Nostrichs", createdAt = 1L, relays = listOf("wss://r.example"))
            val session = ConcordCommunitySession(entryFor(community), owner.pubKey)
            community.genesisWraps.forEach { session.ingest(it) }

            val channelId = community.generalChannelIdHex
            val plane = ConcordActions.publicChannel(community.communityRoot, community.generalChannelId, community.rootEpoch)
            val epoch = community.rootEpoch
            val now = TimeUtils.now()

            session.ingest(ConcordActions.buildChannelTyping(alice, plane, channelId, epoch, now))
            session.ingest(ConcordActions.buildChannelTyping(bob, plane, channelId, epoch, now))
            assertTrue(session.typing.value[channelId]?.containsKey(alice.pubKey.lowercase()) == true)

            session.ingest(ConcordActions.buildChannelMessage(alice, plane, channelId, epoch, "hi", now))
            assertFalse(session.typing.value[channelId]?.containsKey(alice.pubKey.lowercase()) == true, "alice posted: she is no longer typing")
            assertTrue(session.typing.value[channelId]?.containsKey(bob.pubKey.lowercase()) == true, "bob is still composing")
        }

    @Test
    fun aHeartbeatNewerThanTheMessageStays() =
        runTest {
            val community = ConcordCommunityFactory.create(owner, "Nostrichs", createdAt = 1L, relays = listOf("wss://r.example"))
            val session = ConcordCommunitySession(entryFor(community), owner.pubKey)
            community.genesisWraps.forEach { session.ingest(it) }

            val channelId = community.generalChannelIdHex
            val plane = ConcordActions.publicChannel(community.communityRoot, community.generalChannelId, community.rootEpoch)
            val now = TimeUtils.now()

            // She already started the next message when the previous one arrived late.
            session.ingest(ConcordActions.buildChannelTyping(alice, plane, channelId, community.rootEpoch, now))
            session.ingest(ConcordActions.buildChannelMessage(alice, plane, channelId, community.rootEpoch, "earlier", now - 3))
            assertTrue(session.typing.value[channelId]?.containsKey(alice.pubKey.lowercase()) == true)
        }
}
