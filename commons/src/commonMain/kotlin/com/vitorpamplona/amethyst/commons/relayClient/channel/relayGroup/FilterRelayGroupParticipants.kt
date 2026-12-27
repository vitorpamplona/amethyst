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
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.ExplainedFilter
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.SubPurpose
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.tags.dTag.DTag
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupParticipantsEvent

/**
 * Who is in the LiveKit room (kind 39004) of every group already known on [relays] whose 39000 says it
 * has one: one `#d` filter per relay, on the group's host. [channelsByRelay] is [relayGroupChannelsByRelay].
 *
 * It can't join the directory's kind list, nor be asked without ids: relay29-family relays close a REQ
 * that mixes 39000-39003 with any other kind (see [RELAY_GROUP_PIN_KINDS]), and one that asks for any
 * other kind with neither `h` nor `d`. Naming the groups also keeps it off relays with no such group,
 * and out of the directory's `limit`. It has no `since` or `limit` of its own: a list from before the
 * feed's window is still who is in the room, and there is one per group.
 */
fun filterRelayGroupParticipants(
    relays: Set<NormalizedRelayUrl>,
    channelsByRelay: Map<NormalizedRelayUrl, List<RelayGroupChannel>>,
): List<RelayBasedFilter> =
    relays.mapNotNull { relay ->
        val groupIds =
            channelsByRelay[relay]
                .orEmpty()
                .filter { it.hasLivekit() }
                .map { it.groupId.id }
                .sorted()
        if (groupIds.isEmpty()) return@mapNotNull null
        RelayBasedFilter(
            relay = relay,
            filter =
                ExplainedFilter(
                    purpose = SubPurpose.RELAY_GROUPS,
                    entityIds = groupIds,
                    kinds = listOf(GroupParticipantsEvent.KIND),
                    tags = mapOf(DTag.TAG_NAME to groupIds),
                ),
        )
    }
