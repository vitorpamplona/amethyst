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
package com.vitorpamplona.amethyst.commons.relayClient.channel.relayGroup

import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupChannel
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupParticipantsEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The 39004 request: only for groups with a LiveKit room, always by `#d`, and never sharing a filter
 * with another kind, since relay29-family relays close a REQ that breaks either rule.
 */
class FilterRelayGroupParticipantsTest {
    private val relayA = RelayUrlNormalizer.normalizeOrNull("wss://relay-a.example/")!!
    private val relayB = RelayUrlNormalizer.normalizeOrNull("wss://relay-b.example/")!!
    private val relayC = RelayUrlNormalizer.normalizeOrNull("wss://relay-c.example/")!!

    private fun channel(
        id: String,
        relay: NormalizedRelayUrl,
        livekit: Boolean,
    ) = RelayGroupChannel(GroupId(id, relay)).apply {
        val tags = if (livekit) arrayOf(arrayOf("d", id), arrayOf("livekit")) else arrayOf(arrayOf("d", id))
        updateGroupInfo(GroupMetadataEvent("e".repeat(64), "b".repeat(64), 1L, tags, "", "0".repeat(128)))
    }

    @Test
    fun `asks each host by id for its livekit groups only`() {
        val byRelay =
            listOf(
                channel("g2", relayA, livekit = true),
                channel("g1", relayA, livekit = true),
                channel("text", relayA, livekit = false),
                channel("text", relayB, livekit = false),
                channel("g3", relayC, livekit = true),
            ).groupBy { it.groupId.relayUrl }

        // relayC isn't among the relays this screen asks; relayB has no room.
        val only = filterRelayGroupParticipants(setOf(relayA, relayB), byRelay).single()

        assertEquals(relayA, only.relay)
        assertEquals(listOf(GroupParticipantsEvent.KIND), only.filter.kinds)
        assertEquals(mapOf("d" to listOf("g1", "g2")), only.filter.tags)
        assertNull(only.filter.since)
        assertNull(only.filter.limit)
    }

    @Test
    fun `a group whose metadata has not arrived is not asked for`() {
        val byRelay = mapOf(relayA to listOf(RelayGroupChannel(GroupId("g1", relayA))))
        assertTrue(filterRelayGroupParticipants(setOf(relayA), byRelay).isEmpty())
    }

    @Test
    fun `no filter carrying the directory kinds asks for participants`() {
        assertTrue(GroupParticipantsEvent.KIND !in RELAY_GROUP_DISCOVERY_KINDS)
        assertTrue(GroupParticipantsEvent.KIND !in RELAY_GROUP_METADATA_KINDS)
        assertTrue(GroupParticipantsEvent.KIND !in RELAY_GROUP_PIN_KINDS)
    }
}
