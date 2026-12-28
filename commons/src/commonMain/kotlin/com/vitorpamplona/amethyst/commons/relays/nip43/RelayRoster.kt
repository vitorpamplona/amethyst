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
package com.vitorpamplona.amethyst.commons.relays.nip43

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.SubPurpose
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.taggedAs
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.fetchAsFlow
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.subscribeAsFlow
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip43RelayMembers.list.RelayMembershipListEvent
import com.vitorpamplona.quartz.nip43RelayMembers.list.tags.RelayMember
import com.vitorpamplona.quartz.nip43RelayMembers.roles.RelayRole
import com.vitorpamplona.quartz.nip43RelayMembers.roles.RelayRoleEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.lastOrNull

/** A relay's NIP-43 members and the roles it defines, as the relay itself signed them. */
@Immutable
class RelayRoster(
    /** The newest membership list (13534), or null when the relay publishes none. */
    val membership: RelayMembershipListEvent? = null,
    /** The newest definition (33534) of each role, by its id. */
    val roles: Map<String, RelayRole> = emptyMap(),
) {
    /** Each key once, with the roles of all its tags when the relay named it twice. */
    val members: List<RelayMember> =
        membership
            ?.membersWithRoles()
            ?.groupBy { it.pubKey }
            ?.map { (_, same) -> if (same.size == 1) same[0] else same[0].copy(roles = same.flatMap { it.roles }.distinct()) }
            ?: emptyList()

    fun membersWith(roleId: String): List<HexKey> = members.filter { roleId in it.roles }.map { it.pubKey }

    companion object {
        /** NIP-01's order: of two versions from the same second, the lowest id is the current one. */
        private val NewestFirst = compareByDescending<Event> { it.createdAt }.thenBy { it.id }

        /** What to ask a relay whose own key is [self] for its roster: the list and every role definition. */
        fun filters(self: HexKey): List<Filter> =
            listOf(
                Filter(kinds = listOf(RelayMembershipListEvent.KIND), authors = listOf(self), limit = 1),
                Filter(kinds = listOf(RelayRoleEvent.KIND), authors = listOf(self)),
            )

        /** The newest of [events] by [self], the key in the relay's NIP-11 document: NIP-43 takes no other author. */
        fun of(
            self: HexKey,
            events: Collection<Event>,
        ) = RelayRoster(
            membership =
                events
                    .mapNotNull { it as? RelayMembershipListEvent }
                    .filter { it.pubKey == self }
                    .minWithOrNull(NewestFirst),
            roles =
                events
                    .mapNotNull { it as? RelayRoleEvent }
                    .filter { it.pubKey == self }
                    .groupBy { it.roleId() }
                    .mapValues { (_, versions) -> versions.minWith(NewestFirst).role() },
        )
    }
}

/**
 * The roster [relay] holds now, read to its EOSE so an empty answer is one too, and then again each
 * time the relay, whose own key is [self], publishes a change to it.
 */
fun INostrClient.relayRoster(
    relay: NormalizedRelayUrl,
    self: HexKey,
): Flow<RelayRoster> =
    flow {
        val filters = RelayRoster.filters(self)
        val client = taggedAs(SubPurpose.RELAY_INFO, "Members")

        // By id, since the live flow re-sends its whole list on each event.
        val seen = LinkedHashMap<String, Event>()
        // The relay dates its events with its own clock, which may run behind this one.
        val since = TimeUtils.now() - TimeUtils.TEN_MINUTES

        client.fetchAsFlow(relay, filters).lastOrNull()?.forEach { seen[it.id] = it }
        emit(RelayRoster.of(self, seen.values))

        client.subscribeAsFlow(relay, filters.map { it.copy(since = since) }).collect { events ->
            // The first ones are often those just read: a list of thousands is not built again for them.
            val new = events.filter { it.id !in seen }
            if (new.isNotEmpty()) {
                new.forEach { seen[it.id] = it }
                emit(RelayRoster.of(self, seen.values))
            }
        }
    }
