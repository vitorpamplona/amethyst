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

import com.vitorpamplona.amethyst.commons.model.pendingRelayGroupRequests
import com.vitorpamplona.amethyst.commons.model.relayGroupPutUsersTemplate
import com.vitorpamplona.amethyst.commons.model.relayGroupShareLink
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupPutUserEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupRemoveUserEvent
import com.vitorpamplona.quartz.nip29RelayGroups.request.GroupJoinRequestEvent
import com.vitorpamplona.quartz.nip29RelayGroups.request.GroupLeaveRequestEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class RelayGroupRequestsTest {
    private val admin = NostrSignerInternal(KeyPair())
    private val alice = NostrSignerInternal(KeyPair())
    private val bob = NostrSignerInternal(KeyPair())
    private val carol = NostrSignerInternal(KeyPair())

    private suspend fun <T : Event> NostrSignerInternal.at(
        createdAt: Long,
        template: EventTemplate<T>,
    ): T = sign(createdAt, template.kind, template.tags, template.content)

    @Test
    fun aRequestIsPendingUntilSomeoneAnswersIt() =
        runTest {
            val first = alice.at(10, GroupJoinRequestEvent.build("g", reason = "hi"))
            val again = alice.at(20, GroupJoinRequestEvent.build("g", reason = "please"))
            val member = bob.at(10, GroupJoinRequestEvent.build("g"))
            val refused = carol.at(10, GroupJoinRequestEvent.build("g"))
            val refusal = admin.at(15, GroupRemoveUserEvent.build("g", listOf(carol.pubKey)))
            val requests = listOf(first, again, member, refused)

            // Alice's newest only; Bob is in; Carol was turned down.
            assertEquals(listOf(again.id), pendingRelayGroupRequests(requests, setOf(bob.pubKey), decisions = listOf(refusal)).map { it.id })
            // Carol asks again after that, and Alice takes hers back.
            val retry = carol.at(30, GroupJoinRequestEvent.build("g"))
            val withdrawn = alice.at(25, GroupLeaveRequestEvent.build("g"))
            assertEquals(listOf(retry.id), pendingRelayGroupRequests(requests + retry, setOf(bob.pubKey), listOf(withdrawn), listOf(refusal)).map { it.id })
        }

    @Test
    fun putUsersNamesEveryoneWithTheRoles() {
        val template = relayGroupPutUsersTemplate("g", listOf(alice.pubKey, bob.pubKey), listOf("moderator"))
        assertEquals(GroupPutUserEvent.KIND, template.kind)
        assertEquals(listOf(listOf(alice.pubKey, "moderator"), listOf(bob.pubKey, "moderator")), template.tags.filter { it[0] == "p" }.map { it.drop(1) })

        // Buzz reads a role in the `p` tag first and refuses NIP-29's there.
        val buzz = relayGroupPutUsersTemplate("g", listOf(alice.pubKey), listOf("moderator"), buzzRole = "admin")
        assertEquals(listOf(listOf(alice.pubKey)), buzz.tags.filter { it[0] == "p" }.map { it.drop(1) })
        assertEquals("admin", buzz.tags.first { it[0] == "role" }[1])
    }

    @Test
    fun theLinkCarriesTheCodeOnlyWhenThereIsOne() {
        assertEquals("nostr:naddr1x", relayGroupShareLink("naddr1x"))
        assertEquals("nostr:naddr1x?invite=abc", relayGroupShareLink("naddr1x", "abc"))
    }
}
