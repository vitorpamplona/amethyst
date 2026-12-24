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

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip43RelayMembers.list.RelayMembershipListEvent
import com.vitorpamplona.quartz.nip43RelayMembers.list.tags.RelayMember
import com.vitorpamplona.quartz.nip43RelayMembers.roles.RelayRole
import com.vitorpamplona.quartz.nip43RelayMembers.roles.RelayRoleEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class RelayRosterTest {
    private val relay = NostrSignerInternal(KeyPair())
    private val impostor = NostrSignerInternal(KeyPair())
    private val alice = "a".repeat(64)
    private val bob = "b".repeat(64)

    @Test
    fun keepsTheNewestOfWhatTheRelayItselfSigned() =
        runTest {
            val roster =
                RelayRoster.of(
                    relay.pubKey,
                    listOf(
                        relay.sign(RelayMembershipListEvent.buildWithRoles(listOf(RelayMember(alice, listOf("mod")), RelayMember(bob)), createdAt = 20)),
                        relay.sign(RelayMembershipListEvent.buildWithRoles(listOf(RelayMember(bob)), createdAt = 10)),
                        impostor.sign(RelayMembershipListEvent.buildWithRoles(emptyList(), createdAt = 30)),
                        relay.sign(RelayRoleEvent.build(RelayRole("mod", label = "Old"), createdAt = 10)),
                        relay.sign(RelayRoleEvent.build(RelayRole("mod", label = "Moderators"), createdAt = 20)),
                        impostor.sign(RelayRoleEvent.build(RelayRole("mod", label = "Fake"), createdAt = 30)),
                    ),
                )

            assertEquals(listOf(alice, bob), roster.members.map { it.pubKey })
            assertEquals(listOf(alice), roster.membersWith("mod"))
            assertEquals("Moderators", roster.roles["mod"]?.label)
        }

    @Test
    fun ofTwoVersionsFromTheSameSecondTheLowestIdIsCurrent() =
        runTest {
            val lists = listOf(alice, bob).map { relay.sign(RelayMembershipListEvent.buildWithRoles(listOf(RelayMember(it)), createdAt = 20)) }
            val roles = listOf("One", "Two").map { relay.sign(RelayRoleEvent.build(RelayRole("mod", label = it), createdAt = 20)) }
            val events = lists + roles

            listOf(events, events.reversed()).map { RelayRoster.of(relay.pubKey, it) }.forEach { roster ->
                assertEquals(lists.minBy { it.id }.members(), roster.members.map { it.pubKey })
                assertEquals(roles.minBy { it.id }.role().label, roster.roles["mod"]?.label)
            }
        }

    @Test
    fun aKeyNamedTwiceIsOneMemberWithBothRoles() =
        runTest {
            val list = relay.sign(RelayMembershipListEvent.buildWithRoles(listOf(RelayMember(alice, listOf("mod")), RelayMember(bob), RelayMember(alice, listOf("mod", "vip"))), createdAt = 20))
            assertEquals(listOf(RelayMember(alice, listOf("mod", "vip")), RelayMember(bob)), RelayRoster.of(relay.pubKey, listOf(list)).members)
        }

    /** Answers the read with [stored], and the live subscription with [stored] again and then [live]. */
    private class ScriptedRelay(
        private val stored: Event,
        private val live: Event,
    ) : INostrClient by EmptyNostrClient() {
        private var requests = 0

        override fun subscribe(
            subId: String,
            filters: Map<NormalizedRelayUrl, List<Filter>>,
            listener: SubscriptionListener?,
        ) {
            val answer = if (requests++ == 0) listOf(stored) else listOf(stored, live)
            CoroutineScope(Dispatchers.Unconfined).launch {
                filters.keys.forEach { relay ->
                    answer.forEach { listener?.onEvent(it, false, relay, null) }
                    listener?.onEose(relay, null)
                }
            }
        }
    }

    @Test
    fun theLiveFlowIsSilentAboutWhatWasAlreadyRead() =
        runTest {
            val before = relay.sign(RelayMembershipListEvent.buildWithRoles(listOf(RelayMember(alice)), createdAt = 10))
            val after = relay.sign(RelayMembershipListEvent.buildWithRoles(listOf(RelayMember(alice), RelayMember(bob)), createdAt = 20))

            val rosters = ScriptedRelay(before, after).relayRoster(NormalizedRelayUrl("wss://relay.example/"), relay.pubKey).take(2).toList()

            assertEquals(listOf(listOf(alice), listOf(alice, bob)), rosters.map { roster -> roster.members.map { it.pubKey } })
        }
}
