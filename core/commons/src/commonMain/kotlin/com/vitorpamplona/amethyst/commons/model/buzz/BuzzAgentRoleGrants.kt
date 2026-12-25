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
import com.vitorpamplona.quartz.buzz.oaAgentRoleGrants.AgentRoleGrants
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * The client side of Buzz agent role grants (kind:30181, NIP-OA §Delegation): what to read and
 * what to publish so the relay takes it. An agent's recorded owner delegates `admin` (members of
 * the group may add the `owner_only` agent to channels and remove it) or `use` (the agent's host
 * lets them use it) to a group; retiring the grant is the only revocation.
 *
 * Everything here is pure: the caller reads the grants with [agentFilter] / [groupFilter], hands
 * them in, signs as the owner and publishes to the one relay the grant names.
 */
object BuzzAgentRoleGrants {
    /** An agent's grants (`#p`). */
    fun agentFilter(agent: HexKey) = Filter(kinds = listOf(AgentRoleGrantEvent.KIND), tags = mapOf("p" to listOf(agent)))

    /** A group's grants (`#a` = its `39000:<relay key>:<group id>`). */
    fun groupFilter(
        relayPubKey: HexKey,
        groupId: String,
    ) = Filter(kinds = listOf(AgentRoleGrantEvent.KIND), tags = mapOf("a" to listOf(AgentRoleGrantEvent.groupAddressFor(relayPubKey, groupId))))

    /** The current grant [owner] holds at agent/role/group, active or retired, or null. */
    fun currentAt(
        grants: Collection<AgentRoleGrantEvent>,
        owner: HexKey,
        agent: HexKey,
        role: AgentRole,
        groupId: String,
    ): AgentRoleGrantEvent? {
        val d = AgentRoleGrantEvent.dTagFor(agent, role, groupId)
        return AgentRoleGrants.current(grants).firstOrNull { it.pubKey == owner && it.dTag() == d }
    }

    /**
     * Groups other than [groupId] holding an active `admin` grant on [agent] from [owner]. The relay
     * refuses a second active `admin` grant, so moving `admin` means retiring that one first.
     */
    fun otherAdminGroups(
        grants: Collection<AgentRoleGrantEvent>,
        owner: HexKey,
        agent: HexKey,
        groupId: String,
    ): List<String> =
        AgentRoleGrants
            .activeFor(agent, owner, grants)
            .filter { it.role() == AgentRole.ADMIN && it.groupId() != groupId }
            .mapNotNull { it.groupId() }

    /**
     * The active grant to publish, dated after whatever [owner] already holds at that address (the
     * relay refuses a grant that loses a same-second tie with the current one).
     */
    fun grantTemplate(
        grants: Collection<AgentRoleGrantEvent>,
        owner: HexKey,
        agent: HexKey,
        role: AgentRole,
        relayPubKey: HexKey,
        groupId: String,
        now: Long = TimeUtils.now(),
    ): EventTemplate<AgentRoleGrantEvent> {
        val held = currentAt(grants, owner, agent, role, groupId)
        val createdAt = if (held != null) maxOf(now, held.createdAt + 1) else now
        return AgentRoleGrantEvent.build(agent, role, relayPubKey, groupId, createdAt)
    }

    /** The retirement of [owner]'s active grant at agent/role/group, or null when none is active there. */
    fun retireTemplate(
        grants: Collection<AgentRoleGrantEvent>,
        owner: HexKey,
        agent: HexKey,
        role: AgentRole,
        groupId: String,
        now: Long = TimeUtils.now(),
    ): EventTemplate<AgentRoleGrantEvent>? {
        val held = currentAt(grants, owner, agent, role, groupId)?.takeIf { it.isActive() } ?: return null
        return AgentRoleGrantEvent.buildRetire(held, maxOf(now, held.createdAt + 1))
    }
}
