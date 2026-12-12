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

import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageEvent
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageRelayListEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip37Drafts.DraftWrapEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.EphemeralGiftWrapEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip78AppData.AppSpecificDataEvent

/**
 * What the Checkup asks of a relay in each [RelayRole]: plan §4's "Checks per role" table as data.
 * The engine ([RelayCheckupEngine]) runs exactly the probes a role names here.
 */
object RoleExpectations {
    /** The replaceables "Can others find you?" follows: profile, follows, relay list, DM relays, key package relays. */
    val FINDABILITY_KINDS =
        listOf(
            MetadataEvent.KIND,
            ContactListEvent.KIND,
            AdvertisedRelayListEvent.KIND,
            DmRelayListEvent.KIND,
            KeyPackageRelayListEvent.KIND,
        )

    /** The roles whose relays "Can others find you?" looks at. */
    val FINDABILITY_ROLES = setOf(RelayRole.INDEXER, RelayRole.OUTBOX)

    /** How far back the exact (by id) Holds comparison looks. Older history is only estimated (NIP-45). */
    const val HOLDS_WINDOW_SECONDS = 30L * 24 * 60 * 60

    /** At most this many events per relay and role in the exact comparison; past it the result is not exact. */
    const val HOLDS_CAP = 2_000

    /** Roles the user writes to: the user's own ephemeral write probe runs for them. */
    val OWN_WRITE_ROLES = setOf(RelayRole.OUTBOX, RelayRole.KEY_PACKAGE, RelayRole.PRIVATE_HOME, RelayRole.BROADCAST, RelayRole.LOCAL)

    /** What a stranger must be able to send to a relay in this role, if anything. */
    enum class StrangerWrite { NONE, EPHEMERAL_TAGGED, GIFT_WRAP }

    fun strangerWrite(role: RelayRole): StrangerWrite =
        when (role) {
            RelayRole.INBOX -> StrangerWrite.EPHEMERAL_TAGGED
            RelayRole.DM_INBOX -> StrangerWrite.GIFT_WRAP
            else -> StrangerWrite.NONE
        }

    fun writesOwn(role: RelayRole) = role in OWN_WRITE_ROLES

    /**
     * The replaceable (or addressable) kinds of the user this role must hold the newest of, compared
     * by `created_at` with the newest the app knows. Empty for roles with no such check.
     */
    fun replaceableKinds(role: RelayRole): List<Int> =
        when (role) {
            RelayRole.OUTBOX, RelayRole.INDEXER -> FINDABILITY_KINDS
            RelayRole.KEY_PACKAGE -> listOf(KeyPackageEvent.KIND)
            else -> emptyList()
        }

    /**
     * The role's events the relay should serve back, for the exact (by id) Holds comparison over
     * the last [HOLDS_WINDOW_SECONDS]. Null for roles compared only by replaceables or capability.
     */
    fun holdsFilter(
        role: RelayRole,
        me: HexKey,
        since: Long?,
        until: Long? = null,
        limit: Int? = HOLDS_CAP,
    ): Filter? =
        when (role) {
            RelayRole.OUTBOX, RelayRole.LOCAL -> {
                Filter(authors = listOf(me), since = since, until = until, limit = limit)
            }

            RelayRole.INBOX -> {
                Filter(tags = mapOf("p" to listOf(me)), since = since, until = until, limit = limit)
            }

            RelayRole.DM_INBOX -> {
                Filter(kinds = listOf(GiftWrapEvent.KIND, EphemeralGiftWrapEvent.KIND), tags = mapOf("p" to listOf(me)), since = since, until = until, limit = limit)
            }

            RelayRole.PRIVATE_HOME -> {
                Filter(kinds = listOf(DraftWrapEvent.KIND, AppSpecificDataEvent.KIND), authors = listOf(me), since = since, until = until, limit = limit)
            }

            else -> {
                null
            }
        }

    /**
     * True when the role's Holds filter is open-ended (any kind): replaceable and addressable events
     * are then left out of the by-id comparison, since two relays holding different versions of one
     * profile would otherwise each "miss" the other's. Those are compared by `created_at` instead.
     */
    fun comparesOnlyRegularEvents(role: RelayRole) = role == RelayRole.OUTBOX || role == RelayRole.INBOX || role == RelayRole.LOCAL

    /** True for roles whose older history (before the exact window) is estimated with NIP-45 counts. */
    fun estimatesHistory(role: RelayRole) = role == RelayRole.OUTBOX || role == RelayRole.INBOX || role == RelayRole.DM_INBOX || role == RelayRole.LOCAL

    /** The privacy probe: what a reader who never logs in asks for, and whether the relay must refuse it. */
    class AnonymousProbe(
        val filter: Filter,
        val shouldRefuse: Boolean,
    )

    fun anonymousProbe(
        role: RelayRole,
        me: HexKey,
    ): AnonymousProbe? =
        when (role) {
            RelayRole.DM_INBOX -> AnonymousProbe(Filter(kinds = listOf(GiftWrapEvent.KIND), tags = mapOf("p" to listOf(me)), limit = 20), shouldRefuse = true)
            RelayRole.PRIVATE_HOME -> AnonymousProbe(Filter(kinds = listOf(DraftWrapEvent.KIND, AppSpecificDataEvent.KIND), authors = listOf(me), limit = 20), shouldRefuse = true)
            RelayRole.OUTBOX -> AnonymousProbe(Filter(authors = listOf(me), limit = 20), shouldRefuse = false)
            RelayRole.KEY_PACKAGE -> AnonymousProbe(Filter(kinds = listOf(KeyPackageEvent.KIND), authors = listOf(me), limit = 5), shouldRefuse = false)
            else -> null
        }

    /** True for the roles tested by a NIP-50 search for the user's name. */
    fun searches(role: RelayRole) = role == RelayRole.SEARCH

    /** True for the roles that hold nothing of the user and are tested by a sample read. */
    fun samples(role: RelayRole) = role == RelayRole.PROXY || role == RelayRole.FAVORITE

    /** The sample read of [samples] roles: a few recent events of anyone. */
    fun sampleFilter() = Filter(limit = 10)

    fun searchFilter(name: String) = Filter(kinds = listOf(MetadataEvent.KIND), search = name, limit = 50)
}
