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
package com.vitorpamplona.amethyst.commons.relays.checkup

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.MyRelayList
import com.vitorpamplona.amethyst.commons.model.listedRelaysIn
import com.vitorpamplona.amethyst.commons.model.relaysIn
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.serialization.Serializable

/**
 * A job one of the account's relay lists does, as the Relay Checkup, Finder and Move tools name it.
 * See `commons/plans/2026-12-12-relay-checkup-finder-migration.md` §2 for what each role reads,
 * writes and should hold.
 *
 * [list] is the [MyRelayList] the role edits, null for the lists that enum does not cover
 * (key packages, local relays). [holdsUserData] is true when the relay should serve the user's own
 * events back, so the Checkup can test it by content. [idealCount] is how many healthy relays the
 * role should have (decided 2026-12-12: 3); null for roles with no count advice. [warnAboveIdeal]
 * adds a soft note when the role has more than [idealCount] relays.
 */
@Serializable
enum class RelayRole(
    val list: MyRelayList?,
    val holdsUserData: Boolean,
    val idealCount: Int?,
    val warnAboveIdeal: Boolean,
) {
    OUTBOX(MyRelayList.OUTBOX, holdsUserData = true, idealCount = 3, warnAboveIdeal = true),
    INBOX(MyRelayList.INBOX, holdsUserData = true, idealCount = 3, warnAboveIdeal = true),
    DM_INBOX(MyRelayList.DM_INBOX, holdsUserData = true, idealCount = 3, warnAboveIdeal = true),
    KEY_PACKAGE(null, holdsUserData = true, idealCount = 3, warnAboveIdeal = true),
    PRIVATE_HOME(MyRelayList.PRIVATE_HOME, holdsUserData = true, idealCount = 3, warnAboveIdeal = true),
    INDEXER(MyRelayList.INDEXER, holdsUserData = true, idealCount = 3, warnAboveIdeal = false),
    SEARCH(MyRelayList.SEARCH, holdsUserData = true, idealCount = 3, warnAboveIdeal = false),
    BROADCAST(MyRelayList.BROADCAST, holdsUserData = false, idealCount = null, warnAboveIdeal = false),
    PROXY(MyRelayList.PROXY, holdsUserData = false, idealCount = null, warnAboveIdeal = false),
    FAVORITE(MyRelayList.RELAY_FEEDS, holdsUserData = false, idealCount = null, warnAboveIdeal = false),
    TRUSTED(MyRelayList.TRUSTED, holdsUserData = false, idealCount = null, warnAboveIdeal = false),
    LOCAL(null, holdsUserData = true, idealCount = null, warnAboveIdeal = false),
    ;

    /** True when the app works without any relay here: an empty list is a suggestion, not a problem. */
    val optional: Boolean get() = this == PRIVATE_HOME

    /** True for the roles the Finder can suggest relays for. */
    val findable: Boolean get() = this != LOCAL && this != TRUSTED

    companion object {
        /** The roles the Checkup shows, in the order it shows them. */
        val CHECKUP_ORDER = listOf(OUTBOX, INBOX, DM_INBOX, KEY_PACKAGE, PRIVATE_HOME, INDEXER, SEARCH, BROADCAST, PROXY, FAVORITE, LOCAL)
    }
}

/**
 * The relays the user put in [role], as its settings screen shows them: never the defaults some
 * lists fall back to when the user has no list.
 */
fun Account.relaysIn(role: RelayRole): List<NormalizedRelayUrl> =
    when (role) {
        RelayRole.KEY_PACKAGE -> keyPackageRelayList.flow.value.toList()
        RelayRole.LOCAL -> localRelayList.flow.value.toList()
        else -> relaysIn(role.list!!)
    }

/** [relaysIn] for an edit: throws when the signer can't read the list's private relays, instead of leaving them out. */
suspend fun Account.listedRelaysIn(role: RelayRole): List<NormalizedRelayUrl> = role.list?.let { listedRelaysIn(it) } ?: relaysIn(role)

/** Every role in [roles] that holds [relay]. */
fun Account.rolesOf(
    relay: NormalizedRelayUrl,
    roles: Collection<RelayRole> = RelayRole.CHECKUP_ORDER,
): Set<RelayRole> = roles.filterTo(mutableSetOf()) { relay in relaysIn(it) }

/** Each relay in any of [roles], with the roles it holds. A relay in four roles appears once. */
fun Account.relaysByRole(roles: Collection<RelayRole> = RelayRole.CHECKUP_ORDER): Map<NormalizedRelayUrl, Set<RelayRole>> {
    val map = LinkedHashMap<NormalizedRelayUrl, MutableSet<RelayRole>>()
    roles.forEach { role -> relaysIn(role).forEach { map.getOrPut(it) { mutableSetOf() }.add(role) } }
    return map
}
