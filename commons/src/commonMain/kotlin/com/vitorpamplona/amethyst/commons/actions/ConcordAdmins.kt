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
package com.vitorpamplona.amethyst.commons.actions

import com.vitorpamplona.amethyst.commons.model.concord.ConcordRoleRules
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityState
import com.vitorpamplona.quartz.concord.cord04Roles.ConcordPermissions
import com.vitorpamplona.quartz.concord.cord04Roles.ControlEdition
import com.vitorpamplona.quartz.concord.cord04Roles.RoleEntity
import com.vitorpamplona.quartz.concord.crypto.ControlPlaneKeys
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner

/**
 * The one-tap "admin" of a Concord community: a Role named "Admin" right under the owner
 * (position 1) carrying every management permission. Only the owner outranks it, so only the owner
 * may give or take it (CORD-04 §3).
 */
object ConcordAdmins {
    const val ROLE_NAME = "Admin"
    private const val POSITION = 1L

    /**
     * The Role a community gets the first time somebody is made its admin: every permission defined
     * today, the reference client's `ADMIN_ALL` bit for bit, so an admin made here can pin, read the
     * audit log and mention everyone exactly like one made there. There is no all-powerful bit
     * (CORD-04 §3): a permission added later is not inherited.
     */
    fun role(): RoleEntity =
        RoleEntity(
            name = ROLE_NAME,
            position = POSITION,
            permissions = ConcordPermissions.of(*ConcordRoleRules.EDITABLE_BITS.toIntArray()).toWire(),
        )

    /** The ids of [state]'s live Admin Roles; [promote] uses the first. */
    fun roleIds(state: ConcordCommunityState): List<HexKey> =
        state.roles.entries
            .filter { it.value.name == ROLE_NAME && it.value.position == POSITION }
            .map { it.key }

    /** Whether [member] holds an Admin Role of [state]. */
    fun isAdmin(
        state: ConcordCommunityState,
        member: HexKey,
    ): Boolean {
        val held = state.authority.rolesOf(member)
        return roleIds(state).any { it in held }
    }

    /** The Role set that makes [member] no admin and changes nothing else they hold (a channel's access Role, say). */
    fun rolesWithoutAdmin(
        state: ConcordCommunityState,
        member: HexKey,
    ): Set<HexKey> = state.authority.rolesOf(member) - roleIds(state).toSet()

    /**
     * The editions that make [member] an admin, in the order they are published: the Role's, when the
     * community has none yet (or its Role predates `role_id` in the content, which Armada ignores and
     * with it every Grant of it), then the Grant. A Grant replaces the member's whole Role set, so
     * Admin is added to what they already hold. Admin carries Control-writing bits, so that Grant also
     * delivers [controlRoot] (CORD-04 §3), or the new admin holds authority it cannot publish under.
     */
    suspend fun promote(
        actor: NostrSigner,
        controlPlane: ControlPlaneKeys,
        communityId: ByteArray,
        member: HexKey,
        state: ConcordCommunityState,
        current: List<ControlEdition>,
        createdAt: Long,
        owner: HexKey,
        controlRoot: ByteArray?,
        epoch: Long,
    ): List<Event> {
        val existingId = roleIds(state).firstOrNull()
        val existing = existingId?.let { state.roles[it] }
        val roleId = existingId ?: RandomInstance.bytes(32).toHexKey()
        val roleWrap =
            if (existing == null || existing.roleId.isNullOrEmpty()) {
                ConcordModeration.defineRole(actor, controlPlane, communityId, roleId.hexToByteArray(), existing ?: role(), current, createdAt, owner = owner)
            } else {
                null
            }
        val editions = if (roleWrap == null) current else current + ConcordActions.controlEditions(listOf(roleWrap), controlPlane)
        val grant =
            ConcordModeration.grantWithStaffDelivery(
                actor = actor,
                controlPlane = controlPlane,
                communityId = communityId,
                member = member,
                roleIds = (state.authority.rolesOf(member) + roleId).toList(),
                current = editions,
                createdAt = createdAt,
                owner = owner,
                controlRoot = controlRoot,
                epoch = epoch,
            )
        return listOfNotNull(roleWrap, grant)
    }
}
