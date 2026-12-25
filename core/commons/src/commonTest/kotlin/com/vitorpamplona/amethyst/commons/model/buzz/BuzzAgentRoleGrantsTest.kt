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
package com.vitorpamplona.amethyst.commons.model.buzz

import com.vitorpamplona.quartz.buzz.oaAgentRoleGrants.AgentRole
import com.vitorpamplona.quartz.buzz.oaAgentRoleGrants.AgentRoleGrantEvent
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Agent role grants (kind 30181, block/buzz 918bd6297, #10212): what the owner publishes next. */
class BuzzAgentRoleGrantsTest {
    private val owner = "a".repeat(64)
    private val stranger = "9".repeat(64)
    private val agent = "b".repeat(64)
    private val relay = "c".repeat(64)
    private val groupA = "group-a"
    private val groupB = "group-b"

    private var seq = 0

    private fun signed(
        tpl: EventTemplate<AgentRoleGrantEvent>,
        by: String = owner,
    ) = AgentRoleGrantEvent((++seq).toString().padStart(64, '0'), by, tpl.createdAt, tpl.tags, tpl.content, "ff".repeat(64))

    @Test
    fun aRegrantIsDatedAfterTheGrantItReplaces() {
        val first = signed(AgentRoleGrantEvent.build(agent, AgentRole.ADMIN, relay, groupA, createdAt = 4_000_000_000))
        val next = BuzzAgentRoleGrants.grantTemplate(listOf(first), owner, agent, AgentRole.ADMIN, relay, groupA, now = 4_000_000_000)
        assertEquals(4_000_000_001, next.createdAt)
        // Another owner's grant at "the same" d is another address: no bump.
        val fresh = BuzzAgentRoleGrants.grantTemplate(listOf(first), stranger, agent, AgentRole.ADMIN, relay, groupA, now = 50)
        assertEquals(50, fresh.createdAt)
    }

    @Test
    fun retireNeedsAnActiveGrant() {
        assertNull(BuzzAgentRoleGrants.retireTemplate(emptyList(), owner, agent, AgentRole.USE, groupA))

        val use = signed(AgentRoleGrantEvent.build(agent, AgentRole.USE, relay, groupA, createdAt = 100))
        val retireTpl = assertNotNull(BuzzAgentRoleGrants.retireTemplate(listOf(use), owner, agent, AgentRole.USE, groupA, now = 100))
        assertEquals(101, retireTpl.createdAt)
        val retired = signed(retireTpl)
        assertEquals(use.id, retired.retires())
        assertTrue(retired.isWellFormed())
        // Once retired, there is nothing left to retire.
        assertNull(BuzzAgentRoleGrants.retireTemplate(listOf(use, retired), owner, agent, AgentRole.USE, groupA))
    }

    @Test
    fun oneAdminGroupAtATime() {
        val adminA = signed(AgentRoleGrantEvent.build(agent, AgentRole.ADMIN, relay, groupA, createdAt = 100))
        val useB = signed(AgentRoleGrantEvent.build(agent, AgentRole.USE, relay, groupB, createdAt = 100))
        assertEquals(listOf(groupA), BuzzAgentRoleGrants.otherAdminGroups(listOf(adminA, useB), owner, agent, groupB))
        assertEquals(emptyList(), BuzzAgentRoleGrants.otherAdminGroups(listOf(adminA, useB), owner, agent, groupA))
        // A stranger's admin grant holds no slot of this owner's.
        val strangers = signed(AgentRoleGrantEvent.build(agent, AgentRole.ADMIN, relay, groupA, createdAt = 100), by = stranger)
        assertEquals(emptyList(), BuzzAgentRoleGrants.otherAdminGroups(listOf(strangers), owner, agent, groupB))
    }
}
