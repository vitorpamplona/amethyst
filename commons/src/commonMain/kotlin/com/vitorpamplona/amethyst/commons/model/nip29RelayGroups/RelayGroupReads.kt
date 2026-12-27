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

import com.vitorpamplona.quartz.buzz.membershipAuthority.MembershipAuthority
import com.vitorpamplona.quartz.buzz.membershipAuthority.ParsedList
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.FetchAllResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PagedFetchResult
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupAdminsEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMembersEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupRolesEvent

/** How sure we are that the host relay signed one of its group's 39000-39003 events. Best first. */
enum class RelayGroupTrust {
    /** Signed by the key the relay names as its own (`self`), or by its `pubkey` when it names no `self`. */
    VERIFIED,

    /** The relay speaks NIP-29 but names no key that matches: likely its own, not proven. */
    UNPROVEN,

    /** Nothing says this relay hosts groups at all, or its NIP-11 document could not be read. */
    UNKNOWN,

    /** The relay names its key, and this is another one: a forgery or a stray. */
    FOREIGN,
}

/**
 * Who counts as the host relay when reading a group. NIP-29: 39000-39003 are "signed by the relay
 * keypair directly … as stated by the NIP-11 `self` pubkey".
 *
 *  1. `self` present: only that key.
 *  2. No `self`, signed by `pubkey`: accepted and verified. By NIP-11 `pubkey` is the operator's
 *     contact, so it proves something only when it did sign the event.
 *  3. No `self`, another key, and the relay lists NIP 29: accepted, unproven.
 *  4. Neither, or no document: unknown. A read of one named group may still show it; a directory
 *     may not, or any general relay would list what its users made up.
 *
 * The key an address names (`addressKey`) proves nothing: whoever wrote the address chose it. Where
 * the relay names no `self`, it only narrows the read to that key's events, still trusted as above.
 */
class RelayGroupSigners(
    info: Nip11RelayInformation?,
    /** The key a group's own address (an naddr) names: with no `self`, only its events are read. */
    addressKey: HexKey? = null,
) {
    private val self = info?.self?.lowercase()?.ifBlank { null }
    private val named = addressKey?.lowercase()?.takeIf { self == null }
    private val contact = info?.pubkey?.lowercase()?.ifBlank { null }
    private val speaksGroups = info?.supported_nips?.any { it == "29" } == true

    fun trustOf(author: HexKey): RelayGroupTrust =
        when {
            self != null -> if (author == self) RelayGroupTrust.VERIFIED else RelayGroupTrust.FOREIGN
            named != null && author != named -> RelayGroupTrust.FOREIGN
            author == contact -> RelayGroupTrust.VERIFIED
            speaksGroups -> RelayGroupTrust.UNPROVEN
            else -> RelayGroupTrust.UNKNOWN
        }

    /** The newest of [events] by the signer we trust most, or null when all are foreign: a newer forgery never hides the relay's own. */
    fun <T : Event> best(events: List<T>): T? =
        events
            .filter { trustOf(it.pubKey) != RelayGroupTrust.FOREIGN }
            .minWithOrNull(compareBy<T> { trustOf(it.pubKey) }.thenByDescending { it.createdAt })

    /**
     * [base] asked so that forged copies can't crowd out the relay's own: of the relay's key alone
     * when it names one, else of the address's key, else of its contact key first and then of anyone.
     */
    fun filters(base: Filter): List<Filter> =
        when {
            self != null -> listOf(base.copy(authors = listOf(self)))
            named != null -> listOf(base.copy(authors = listOf(named)))
            contact != null -> listOf(base.copy(authors = listOf(contact)), base)
            else -> listOf(base)
        }
}

/** Why a relay's answer can't be taken as "it holds nothing". */
data class RelayReadFailure(
    val reason: Reason,
    val message: String,
) {
    enum class Reason(
        val code: String,
    ) {
        TIMEOUT("timeout"),
        CLOSED("closed"),
        AUTH_REQUIRED("auth_required"),
        UNREACHABLE("unreachable"),
    }

    companion object {
        /** Why [relay] did not serve this fetch to its EOSE, or null when it did. */
        fun of(
            result: FetchAllResult,
            relay: NormalizedRelayUrl,
        ): RelayReadFailure? {
            val done = result.doneReasons[relay]
            if (done == null) return if (relay in result.stalled) SILENT else NOT_DIALED
            val message = done.substringAfter(':', "").trim()
            return when (done.substringBefore(':')) {
                "eose" -> null
                "closed" -> RelayReadFailure(Reason.CLOSED, message)
                "auth-refused" -> RelayReadFailure(Reason.AUTH_REQUIRED, message)
                else -> RelayReadFailure(Reason.UNREACHABLE, message)
            }
        }

        /** Why each of [relays] that did not serve this fetch to its EOSE didn't. Empty: what [result] lacks, none of them holds. */
        fun allOf(
            result: FetchAllResult,
            relays: Collection<NormalizedRelayUrl>,
        ): Map<NormalizedRelayUrl, RelayReadFailure> = relays.mapNotNull { relay -> of(result, relay)?.let { relay to it } }.toMap()

        /** Why a paged walk ended before the relay had given everything it was asked for, or null. */
        fun of(result: PagedFetchResult): RelayReadFailure? =
            when (result.end) {
                PagedFetchResult.End.CLOSED -> RelayReadFailure(Reason.CLOSED, result.message.orEmpty())
                PagedFetchResult.End.AUTH_REQUIRED -> RelayReadFailure(Reason.AUTH_REQUIRED, result.message.orEmpty())
                PagedFetchResult.End.CANNOT_CONNECT -> RelayReadFailure(Reason.UNREACHABLE, result.message.orEmpty())
                PagedFetchResult.End.IDLE -> SILENT
                else -> null
            }

        val SILENT = RelayReadFailure(Reason.TIMEOUT, "no answer in time")
        val NOT_DIALED = RelayReadFailure(Reason.UNREACHABLE, "not dialed: blocked, or outside this machine's network")
    }
}

/** One group as its host relay describes it. */
class RelayGroupState(
    val metadata: GroupMetadataEvent?,
    val admins: GroupAdminsEvent?,
    val members: GroupMembersEvent?,
    val roles: GroupRolesEvent?,
    val verified: Boolean,
)

/** What came of reading one group from its host. Only [Missing] means the relay has no such group. */
sealed interface RelayGroupRead {
    class Found(
        val state: RelayGroupState,
    ) : RelayGroupRead

    /** The relay answered and holds nothing for the group. */
    data object Missing : RelayGroupRead

    /** It answered only with events signed by keys that aren't the relay's. */
    class Unverified(
        val signers: Set<HexKey>,
    ) : RelayGroupRead

    class Failed(
        val failure: RelayReadFailure,
    ) : RelayGroupRead

    companion object {
        private val STATE_KINDS = listOf(GroupMetadataEvent.KIND, GroupAdminsEvent.KIND, GroupMembersEvent.KIND, GroupRolesEvent.KIND)

        /** How many copies to take where anyone's events come back: enough to see past a few forgeries. */
        private const val COPIES = 40

        /** The filters of a whole read ([metadataOnly]: its 39000 alone), kept to the 39000-39003 block relay29 refuses to mix. */
        fun filters(
            groupId: String,
            info: Nip11RelayInformation?,
            addressKey: HexKey? = null,
            metadataOnly: Boolean = false,
        ): List<Filter> {
            val scope = mapOf("d" to listOf(groupId))
            val base = Filter(kinds = if (metadataOnly) listOf(GroupMetadataEvent.KIND) else STATE_KINDS, tags = scope, limit = COPIES)
            val filters = RelayGroupSigners(info, addressKey).filters(base)
            // NIP-MA: there the member list is signed by the key the 39000 names, not by the relay.
            if (metadataOnly || info == null || filters.any { it.authors == null } || !info.supportsExtension(MembershipAuthority.NIP11_EXTENSION)) return filters
            return filters + Filter(kinds = listOf(GroupMembersEvent.KIND), tags = scope, limit = COPIES)
        }

        /**
         * Sorts [result], the answer of [relay] to [filters]. A read the relay did not finish is
         * [Failed] whatever arrived before it stopped: half a roster looks like a whole one.
         */
        fun of(
            result: FetchAllResult,
            relay: NormalizedRelayUrl,
            groupId: String,
            info: Nip11RelayInformation?,
            addressKey: HexKey? = null,
        ): RelayGroupRead {
            RelayReadFailure.of(result, relay)?.let { return Failed(it) }
            val signers = RelayGroupSigners(info, addressKey)
            val events = result.events.mapNotNull { (from, event) -> event.takeIf { from == relay && it.kind in STATE_KINDS && it.tags.any { tag -> tag.size > 1 && tag[0] == "d" && tag[1] == groupId } } }

            val metadata = signers.best(events.filterIsInstance<GroupMetadataEvent>())
            val admins = signers.best(events.filterIsInstance<GroupAdminsEvent>())
            val roles = signers.best(events.filterIsInstance<GroupRolesEvent>())
            val memberLists = events.filterIsInstance<GroupMembersEvent>()
            // NIP-MA: on a relay that advertises it, the key the relay-signed 39000 names signs the
            // member list instead, and only a well-formed list of that key's is the roster.
            val authority = metadata?.membershipAuthority()?.takeIf { info?.supportsExtension(MembershipAuthority.NIP11_EXTENSION) == true }
            val members =
                if (authority == null) {
                    signers.best(memberLists)
                } else {
                    val community = metadata.buzzCommunity()
                    memberLists
                        .filter { community != null && MembershipAuthority.parseList(it, authority, groupId, community, metadata.buzzChannelType()) is ParsedList.Ok }
                        .maxByOrNull { it.createdAt }
                }

            val head = metadata ?: admins ?: members ?: roles
            return when {
                head != null -> Found(RelayGroupState(metadata, admins, members, roles, verified = signers.trustOf(head.pubKey) == RelayGroupTrust.VERIFIED))
                events.isEmpty() -> Missing
                else -> Unverified(events.mapTo(LinkedHashSet()) { it.pubKey })
            }
        }
    }
}

/** A relay's group directory: what it signed, and how many 39000s were left out because it didn't. */
class RelayGroupDirectory(
    val groups: List<GroupMetadataEvent>,
    val dropped: Int,
    /** Whether [groups] is proven to be what the relay signed. Never of an empty list that left groups out. */
    val verified: Boolean,
) {
    companion object {
        fun of(
            events: List<Event>,
            info: Nip11RelayInformation?,
        ): RelayGroupDirectory {
            val signers = RelayGroupSigners(info)
            val all = events.filterIsInstance<GroupMetadataEvent>().distinctBy { it.id }
            val (own, strays) = all.partition { signers.trustOf(it.pubKey) <= RelayGroupTrust.UNPROVEN }
            val groups =
                own
                    .groupBy { it.groupId() }
                    .values
                    .mapNotNull { signers.best(it) }
                    .sortedBy { it.name()?.lowercase() ?: it.groupId() }
            // With no document nothing says who the relay is, and "none of these" proves nothing either.
            val told = info != null && (groups.isNotEmpty() || strays.isEmpty())
            return RelayGroupDirectory(groups, strays.size, verified = told && groups.all { signers.trustOf(it.pubKey) == RelayGroupTrust.VERIFIED })
        }
    }
}

/**
 * What an edit of a group may start from. A kind-9002 replaces the whole metadata, so without the
 * current 39000 it would erase every field the user did not name.
 */
sealed interface RelayGroupEditBase {
    /** Merge into [metadata]; null only when the caller forced an edit of a group that has none. */
    class Use(
        val metadata: GroupMetadataEvent?,
    ) : RelayGroupEditBase

    /** Publish nothing. */
    class Refused(
        val why: Why,
        val failure: RelayReadFailure? = null,
    ) : RelayGroupEditBase

    enum class Why { READ_FAILED, UNVERIFIED, MISSING }

    companion object {
        /**
         * [acceptUnverified] merges into a 39000 whose signer can't be proven to be the relay's.
         * [force] edits a group the relay says it holds no 39000 of; it never gets past a failed read.
         */
        fun of(
            read: RelayGroupRead,
            acceptUnverified: Boolean = false,
            force: Boolean = false,
        ): RelayGroupEditBase {
            val state = (read as? RelayGroupRead.Found)?.state
            val metadata = state?.metadata
            return when {
                read is RelayGroupRead.Failed -> Refused(Why.READ_FAILED, read.failure)
                read is RelayGroupRead.Unverified -> Refused(Why.UNVERIFIED)
                metadata == null -> if (force) Use(null) else Refused(Why.MISSING)
                state.verified || acceptUnverified -> Use(metadata)
                else -> Refused(Why.UNVERIFIED)
            }
        }
    }
}
