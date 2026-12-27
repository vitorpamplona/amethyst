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

import com.vitorpamplona.amethyst.commons.relayClient.account.nip01Notifications.AllNotificationKinds
import com.vitorpamplona.amethyst.commons.relayClient.relay.PostsByRelayKinds
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageEvent
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageRelayListEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip37Drafts.DraftWrapEvent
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

    /**
     * What an indexer must hold: where the user posts (NIP-65). Many indexers refuse or drop
     * profiles, so an indexer is not judged on kind 0; follow, DM and key package lists are read
     * from the user's outbox.
     */
    val INDEXER_KINDS = listOf(AdvertisedRelayListEvent.KIND)

    /** The roles whose relays "Can others find you?" looks at, each for its [replaceableKinds]. */
    val FINDABILITY_ROLES = setOf(RelayRole.INDEXER, RelayRole.OUTBOX)

    /** How far back the exact (by id) Holds comparison looks. Older history is only estimated (NIP-45). */
    const val HOLDS_WINDOW_SECONDS = 30L * 24 * 60 * 60

    /** At most this many events per relay and role in the exact comparison; past it the result is not exact. */
    const val HOLDS_CAP = 2_000

    /** Roles the user writes to: the user's own ephemeral write probe runs for them. */
    val OWN_WRITE_ROLES = setOf(RelayRole.OUTBOX, RelayRole.KEY_PACKAGE, RelayRole.PRIVATE_HOME, RelayRole.BROADCAST, RelayRole.LOCAL)

    /** What a stranger must be able to send to a relay in this role, if anything. */
    enum class StrangerWrite { NONE, REACTION, GIFT_WRAP }

    fun strangerWrite(role: RelayRole): StrangerWrite =
        when (role) {
            RelayRole.INBOX -> StrangerWrite.REACTION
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
            RelayRole.OUTBOX -> FINDABILITY_KINDS
            RelayRole.INDEXER -> INDEXER_KINDS
            RelayRole.KEY_PACKAGE -> listOf(KeyPackageEvent.KIND)
            else -> emptyList()
        }

    /**
     * Kinds read from the role's relays as a bonus, never a warning: an indexer or a search relay
     * that also has the user's profile helps other apps, but many indexers don't accept profiles
     * and a search relay's job is to search, not to hold the user.
     */
    fun optionalKinds(role: RelayRole): List<Int> =
        when (role) {
            RelayRole.INDEXER, RelayRole.SEARCH -> listOf(MetadataEvent.KIND)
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
                // What the notifications feed pages an inbox for. Without kinds, gift wraps (DMs, often spam)
                // and others' follow lists would count too, and belong to other relays.
                Filter(kinds = AllNotificationKinds, tags = mapOf("p" to listOf(me)), since = since, until = until, limit = limit)
            }

            RelayRole.DM_INBOX -> {
                // Not kind 21059 too: some relays then leave the wraps out (see `filterGiftWrapsToPubkey`).
                Filter(kinds = listOf(GiftWrapEvent.KIND), tags = mapOf("p" to listOf(me)), since = since, until = until, limit = limit)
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

    /**
     * The reader probe: what another person asks the relay for, and whether the relay must refuse
     * it. [loggedIn] readers log in when the relay asks (NIP-42), as other people's apps do: an
     * outbox may require AUTH, it only must not turn readers away after they log in.
     */
    class AnonymousProbe(
        val filter: Filter,
        val shouldRefuse: Boolean,
        val loggedIn: Boolean = false,
    )

    fun anonymousProbe(
        role: RelayRole,
        me: HexKey,
    ): AnonymousProbe? =
        when (role) {
            RelayRole.DM_INBOX -> AnonymousProbe(Filter(kinds = listOf(GiftWrapEvent.KIND), tags = mapOf("p" to listOf(me)), limit = 20), shouldRefuse = true)
            RelayRole.PRIVATE_HOME -> AnonymousProbe(Filter(kinds = listOf(DraftWrapEvent.KIND, AppSpecificDataEvent.KIND), authors = listOf(me), limit = 20), shouldRefuse = true)
            RelayRole.OUTBOX -> AnonymousProbe(Filter(authors = listOf(me), limit = 20), shouldRefuse = false, loggedIn = true)
            RelayRole.KEY_PACKAGE -> AnonymousProbe(Filter(kinds = listOf(KeyPackageEvent.KIND), authors = listOf(me), limit = 5), shouldRefuse = false)
            else -> null
        }

    /**
     * The probe a relay must hand back to the user, after accepting it, to count as delivering:
     * the stranger's mention on the user's live subscription (inbox), the stranger's gift wrap read
     * back by id (DM inbox), the user's private item read back by id (private storage).
     */
    enum class Delivery { NONE, LIVE_MENTION, GIFT_WRAP_BY_ID, PRIVATE_ITEM_BY_ID }

    fun delivery(role: RelayRole): Delivery =
        when (role) {
            RelayRole.INBOX -> Delivery.LIVE_MENTION
            RelayRole.DM_INBOX -> Delivery.GIFT_WRAP_BY_ID
            RelayRole.PRIVATE_HOME -> Delivery.PRIVATE_ITEM_BY_ID
            else -> Delivery.NONE
        }

    /** How long the inbox check waits for the user's live subscription to open (its EOSE) before the stranger writes. */
    const val LIVE_READY_MS = 6_000L

    /** How long, after the stranger's OK, the inbox check waits for the mention to arrive. */
    const val DELIVERY_WAIT_MS = 5_000L

    /** The user's live subscription the inbox check listens on: reactions tagging the user. */
    fun liveMentionFilter(
        me: HexKey,
        since: Long,
    ) = Filter(kinds = listOf(ReactionEvent.KIND), tags = mapOf("p" to listOf(me)), since = since)

    /**
     * A probe read back by id, shaped the way a NIP-17 relay serves it only to its owner: the
     * gift wrap's `#p`, the private item's `authors`.
     */
    fun byIdFilter(
        delivery: Delivery,
        me: HexKey,
        id: HexKey,
    ): Filter =
        when (delivery) {
            Delivery.GIFT_WRAP_BY_ID -> Filter(ids = listOf(id), kinds = listOf(GiftWrapEvent.KIND), tags = mapOf("p" to listOf(me)))
            else -> Filter(ids = listOf(id), kinds = listOf(AppSpecificDataEvent.KIND), authors = listOf(me))
        }

    /**
     * True for the roles whose data only the user may read, so a stranger who logged in with its own
     * key (NIP-42) asks for it too, with the same filter as [anonymousProbe]. NIP-17 ("Relays"):
     * relays SHOULD only serve `kind:1059` events to users p-tagged on the event, enforced with
     * NIP-42 AUTH; a relay that merely asks for *a* login leaks them to anyone with an account.
     */
    fun probesLoggedInStranger(role: RelayRole) = role == RelayRole.DM_INBOX || role == RelayRole.PRIVATE_HOME

    /**
     * True for the roles where serving the user's events to strangers is a fault. Not for DMs: gift
     * wraps are encrypted and hide the sender, so a relay that delivers them works; it gets a note.
     */
    fun mustKeepPrivate(role: RelayRole) = role == RelayRole.PRIVATE_HOME

    /** True for the roles whose probe the user deletes (NIP-09) after reading it back, and the check reports. */
    fun deletesProbe(role: RelayRole) = role == RelayRole.DM_INBOX || role == RelayRole.PRIVATE_HOME

    /** True for the roles where a deletion the relay ignored is worth a note: messages the user wants gone stay. */
    fun shouldDelete(role: RelayRole) = role == RelayRole.DM_INBOX

    /**
     * True when events the role's other relays have and this one lacks are this relay's fault. Not for
     * DMs: each sender picks which of the user's DM relays to reach, and spam goes to the ones that
     * take anything, so a careful relay always has fewer. The stranger's round trip tests it instead.
     */
    fun mustHoldWhatOthersHold(role: RelayRole) = role != RelayRole.DM_INBOX

    /** True for private storage: other people's posts there mean it is a public relay. */
    fun checksOthers(role: RelayRole) = role == RelayRole.PRIVATE_HOME

    /** What the logged-in user asks a private relay for to see whose events it holds: recent ones of anyone. */
    fun othersFilter() = Filter(limit = 20)

    /** True for the roles rated on the user's follows' relay lists (what the app asks indexers for). */
    fun indexesFollows(role: RelayRole) = role == RelayRole.INDEXER

    /** How many follows the indexer and proxy checks sample. */
    const val FOLLOWS_SAMPLE = 20

    /** Fewer follows known to have a relay list than this and the indexer check rates nothing. */
    const val FOLLOWS_MIN_RATED = 5

    /**
     * An indexer with at least this share of the sampled follows' current relay lists is good. The
     * app falls back to other indexers and to the follows' own outboxes for the rest, so a few gaps
     * are harmless; below this, one in five follows' posts loads late or not at all.
     */
    const val FOLLOWS_GOOD_RATIO = 0.8

    /** Below this share the indexer misses most follows and is a problem ([RelayVerdict.POOR_INDEX]); between the two it is a warning. */
    const val FOLLOWS_WARN_RATIO = 0.5

    fun followsListsFilter(follows: List<HexKey>) = Filter(kinds = listOf(AdvertisedRelayListEvent.KIND), authors = follows, limit = follows.size * 2)

    /** How far back the proxy check asks for the follows' posts. */
    const val PROXY_SINCE_SECONDS = 3L * 24 * 60 * 60

    /** The proxy check: recent posts of the user's follows, which is what the app asks a proxy for. */
    fun followsPostsFilter(
        follows: List<HexKey>,
        since: Long,
    ) = Filter(authors = follows, since = since, limit = 20)

    /** True for the roles whose sample read asks for the user's follows' posts instead of anyone's. */
    fun samplesFollows(role: RelayRole) = role == RelayRole.PROXY

    /** True for the roles tested by a NIP-50 search for the user's name. */
    fun searches(role: RelayRole) = role == RelayRole.SEARCH

    /** True for the roles that hold nothing of the user and are tested by a sample read. */
    fun samples(role: RelayRole) = role == RelayRole.PROXY || role == RelayRole.FAVORITE

    /**
     * The sample read of [samples] roles: a few recent events of anyone, of the kinds a relay feed
     * asks for. A REQ naming no kind also asks for private ones, and relays that guard those
     * (nostr.wine) refuse it whole.
     */
    fun sampleFilter() = Filter(kinds = PostsByRelayKinds, limit = 10)

    /** What to search for when the app knows no name for the user: any word a search relay answers. */
    const val FALLBACK_SEARCH_TERM = "nostr"

    /**
     * The search check: profiles by name, as the app's own search asks. It names no author: some
     * search relays (search.nos.today) take many seconds over a search limited to one.
     */
    fun searchFilter(name: String) = Filter(kinds = listOf(MetadataEvent.KIND), search = name, limit = 50)
}
