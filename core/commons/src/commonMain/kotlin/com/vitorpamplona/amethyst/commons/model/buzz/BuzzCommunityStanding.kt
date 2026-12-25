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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.buzz.relayAdmin.buzzRosterGrants
import com.vitorpamplona.quartz.buzz.relayAdmin.tags.CommunityGrant
import com.vitorpamplona.quartz.buzz.relayAdmin.tags.RoleTag
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip43RelayMembers.list.RelayMembershipListEvent

/**
 * A Buzz community member's standing, as the relay-signed kind:13534 roster lists it: one [role]
 * (`owner` / `admin` / `member`, the value after the pubkey of its `member` tag; null when the
 * roster gives none) and any number of [grants] (`["grant", <pubkey>, <grant>]`, today only
 * [CommunityGrant.MAINTAINER]). Grants are community-wide and never change a channel role.
 */
@Immutable
data class BuzzCommunityStanding(
    val role: String?,
    val grants: List<String> = emptyList(),
) {
    fun isOwner() = role == RoleTag.OWNER

    fun isAdmin() = role == RoleTag.ADMIN

    /** An owner or an admin: who appoints grants and manages members. */
    fun isSteward() = isOwner() || isAdmin()

    fun hasGrant(grant: String) = grant in grants

    fun isMaintainer() = hasGrant(CommunityGrant.MAINTAINER)

    /** May curate the community's channels: an owner, an admin or a maintainer (`may_maintain_channels`). */
    fun mayMaintainChannels() = isSteward() || isMaintainer()
}

/**
 * The rules a Buzz relay applies to community grants (kind:9034), so a client offers only the
 * changes the relay would take: an owner may change the grants of admins and members, an admin only
 * of members, and nobody an owner's (themselves included). The target must already be a member.
 * Ground truth: NOSTR.md "Community maintainers", `buzz-relay/src/handlers/relay_admin.rs`.
 */
object BuzzCommunityGrants {
    fun mayChangeGrants(
        actor: BuzzCommunityStanding?,
        target: BuzzCommunityStanding?,
    ): Boolean {
        if (actor == null || target == null) return false
        return when (actor.role) {
            RoleTag.OWNER -> target.role == RoleTag.ADMIN || target.role == RoleTag.MEMBER
            RoleTag.ADMIN -> target.role == RoleTag.MEMBER
            else -> false
        }
    }

    /** Every member's standing on [roster]: the first value after each `member` pubkey, plus its grant tags. */
    fun standingsOf(roster: RelayMembershipListEvent): Map<HexKey, BuzzCommunityStanding> {
        val grants = roster.tags.buzzRosterGrants()
        val out = LinkedHashMap<HexKey, BuzzCommunityStanding>()
        roster.membersWithRoles().forEach { member ->
            out[member.pubKey] = BuzzCommunityStanding(member.roles.firstOrNull(), grants[member.pubKey].orEmpty())
        }
        return out
    }
}
