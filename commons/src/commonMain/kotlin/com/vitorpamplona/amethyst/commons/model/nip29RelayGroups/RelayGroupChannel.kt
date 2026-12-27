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

import androidx.compose.runtime.Stable
import com.vitorpamplona.amethyst.commons.model.Channel
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzCommunityMembership
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzIdentityNames
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzRelayDialect
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.buzz.pmPinnedMessages.ChannelPinsEvent
import com.vitorpamplona.quartz.buzz.workspace.BUZZ_ROLE_GUEST
import com.vitorpamplona.quartz.buzz.workspace.BUZZ_ROLE_MEMBER
import com.vitorpamplona.quartz.buzz.workspace.BUZZ_ROLE_WRITER
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.paging.RelayLoadingCursors
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupAdminsEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMembersEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupParticipantsEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupPinnedEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupRolesEvent
import com.vitorpamplona.quartz.nip29RelayGroups.tags.AddressPin
import com.vitorpamplona.quartz.nip29RelayGroups.tags.EventPin
import com.vitorpamplona.quartz.nip29RelayGroups.tags.GroupAdminTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.GroupPin
import com.vitorpamplona.quartz.nip29RelayGroups.tags.RoleTag
import com.vitorpamplona.quartz.utils.cache.LargeCache
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.concurrent.Volatile

/**
 * A NIP-29 relay-based group ("channel" in Discord terms). Unlike a NIP-C7
 * [com.vitorpamplona.amethyst.commons.model.emphChat.EphemeralChatChannel] — a
 * bare relay+room with no server-owned metadata — a relay group has a
 * relay-signed metadata event (kind 39000) carrying its name, picture, about and
 * status flags, so this channel is metadata-backed like a NIP-28
 * [com.vitorpamplona.amethyst.commons.model.nip28PublicChats.PublicChatChannel].
 *
 * It is keyed by [GroupId] (host relay + group id): the group only exists on its
 * host relay, so every read and write is pinned there via [relays].
 */
@Stable
class RelayGroupChannel(
    val groupId: GroupId,
) : Channel() {
    /**
     * Per-relay backward-pagination cursors for this group's chat history. The live tail
     * (RelayGroupOpenChatTailSubAssembler) holds the recent window; this pages older kind-9/poll
     * messages by `until`+`limit` on the host relay, the NIP-29 analog of the per-conversation
     * NIP-04 / Concord history. Held here so the cursors share the channel's cache lifetime.
     */
    val history = RelayLoadingCursors()

    /**
     * Per-relay backward-pagination cursors for this group's **Threads** tab (kind-11 roots + kind-1111
     * comments), kept apart from [history] so paging the forum doesn't move the chat's cursor. The Threads
     * live tail holds the recent window; this pages older thread content by `until`+`limit` on the host relay
     * so a group with more threads than the relay's default result cap doesn't silently hide the older ones.
     */
    val threadsHistory = RelayLoadingCursors()

    /** The latest relay-signed kind 39000 metadata event, when known. */
    var event: GroupMetadataEvent? = null

    /** Long-term reference to the metadata note (LocalCache holds weak references). */
    var metadataNote: Note? = null

    var updatedMetadataAt: Long = 0
        private set

    /** Relay-signed member pubkeys (kind 39002). */
    @Volatile
    var members: Set<HexKey> = emptySet()
        private set
    private var membersUpdatedAt: Long = 0

    /**
     * Buzz only: the members whose 39002 entry (`["p", pubkey, "", role]`) carries the `guest` role.
     * Guests can read and leave, but the relay refuses their posts, reactions, edits and typing
     * (buzz `d97f6b4c6`, `MemberRole::can_post`).
     */
    @Volatile
    var guests: Set<HexKey> = emptySet()
        private set

    /**
     * Buzz only: the write-only members, whose 39002 role is `writer` (buzz `199778f42`). A writer
     * may post chat messages, reply, react and edit or delete its own messages, but reads nothing of
     * a private channel, so it never sees this list itself; members who can read it do.
     */
    @Volatile
    var writers: Set<HexKey> = emptySet()
        private set

    /** Relay-signed admins with their roles (kind 39001). */
    @Volatile
    var admins: List<GroupAdminTag> = emptyList()
        private set
    private var adminsUpdatedAt: Long = 0

    /**
     * Relay-signed pin list (kind 39005) in the relay's display order: `e` pins (regular
     * events, by id) and `a` pins (addressable events, by address) interleaved. Pinning
     * replaces the whole list, so this is always the full current set — and a pin/unpin must
     * re-submit it intact, `a` entries and their extra tag values included.
     */
    @Volatile
    var pins: List<GroupPin> = emptyList()
        private set

    /** Only the `e`-tagged pinned event ids of [pins], in order. */
    @Volatile
    var pinnedEventIds: List<HexKey> = emptyList()
        private set

    /** Only the `a`-tagged pinned addresses of [pins], in order. */
    @Volatile
    var pinnedAddresses: List<Address> = emptyList()
        private set
    private var pinnedUpdatedAt: Long = 0

    /**
     * Relay-declared roles this group supports (kind 39003), e.g. `admin`, `moderator`,
     * `ceo`. Empty until (or unless) the relay publishes a 39003 for the group. These are
     * the role names a moderation UI should offer when assigning a role, since the exact
     * set is relay-defined (NIP-29 §Group management).
     */
    var groupRoles: List<RoleTag> = emptyList()
        private set
    private var groupRolesUpdatedAt: Long = 0

    /**
     * Relay-signed list of who is connected to the group's LiveKit room now (kind 39004). The relay
     * replaces it only when somebody joins or leaves, so it holds until a newer one arrives, however
     * old it is: an unchanged list means a quiet room, not a stale one. An empty list means nobody.
     */
    @Volatile
    var liveParticipants: Set<HexKey> = emptySet()
        private set
    private var liveParticipantsUpdatedAt: Long = 0

    /**
     * Members ∪ admins, recomputed only when a roster event lands. [memberCount] and the discovery
     * feed read this per note / per recomposition, so caching it avoids rebuilding the set each read.
     */
    @Volatile
    private var allMembers: Set<HexKey> = emptySet()

    /** Members and admins, as of the last roster event. */
    fun memberKeys(): Set<HexKey> = allMembers

    private fun recomputeAllMembers() {
        allMembers = if (admins.isEmpty()) members else members + admins.mapTo(HashSet()) { it.pubKey }
        // Who is in the channel decides which names collide there.
        if (BuzzRelayDialect.isBuzz(groupId.relayUrl)) BuzzIdentityNames.invalidate()
    }

    /**
     * Kind-11 threads (forum-style posts) scoped to this group, kept apart from the
     * kind-9 chat [Channel.notes] so the chat feed stays clean. Surfaced through the
     * group's "Threads" view; each thread's own comment tree (kind 1111) is loaded
     * on demand by the thread-detail screen.
     */
    private val threadNotes = LargeCache<HexKey, Note>()
    private val _threads = MutableStateFlow<List<Note>>(emptyList())
    val threads: StateFlow<List<Note>> = _threads

    private fun republishThreads() {
        _threads.value = threadNotes.values().sortedByDescending { it.createdAt() ?: 0L }
    }

    /** Add a kind-11 thread note; newest-first snapshot is re-published to [threads]. */
    fun addThread(note: Note) {
        if (threadNotes.containsKey(note.idHex)) return
        threadNotes.put(note.idHex, note)
        republishThreads()
    }

    fun removeThread(note: Note) {
        if (!threadNotes.containsKey(note.idHex)) return
        threadNotes.remove(note.idHex)
        republishThreads()
    }

    fun threadCount(): Int = threadNotes.size()

    /**
     * Whether this channel has received any relay-signed state — metadata, roster, roles or pins. Only the
     * group's **host** relay signs those (via the `isRelaySignedGroupEvent`-gated consume paths), so this is
     * true only for a confirmed host channel and never for a "phantom" one minted from a stray content event
     * that arrived from a non-host relay. Used to redirect such strays back to the real host (see
     * `LocalCache.attachToRelayGroupIfScoped` / the serving-relay hazard).
     */
    fun hasRelaySignedState(): Boolean =
        event != null ||
            members.isNotEmpty() ||
            admins.isNotEmpty() ||
            groupRoles.isNotEmpty() ||
            pins.isNotEmpty()

    /** A relay group lives on exactly one relay: its host. */
    override fun relays() = setOf(groupId.relayUrl)

    override fun toBestDisplayName(): String = event?.name() ?: groupId.id

    fun summary(): String? = event?.about()

    fun profilePicture(): String? = event?.picture()

    /** The NIP-29 `banner` header image, when the relay's metadata carries one. */
    fun bannerPicture(): String? = event?.banner()

    fun isPrivate(): Boolean = event?.isPrivate() ?: false

    /** Buzz-only: the relay has archived this channel (hidden from the sidebar, but not deleted). */
    fun isArchived(): Boolean = event?.isArchived() ?: false

    fun isRestricted(): Boolean = event?.isRestricted() ?: false

    /**
     * NIP-29 `closed`: joining needs an invite. Buzz stamps it on **private** channels only (it used
     * to stamp every channel; buzz `d97f6b4c6` changed that), and who may post there is decided by
     * [canPost], not by this flag.
     */
    fun isClosed(): Boolean = event?.isClosed() ?: false

    /**
     * Buzz only: the role a person gets on joining, from the 39000's `["join_role", …]` (`member`
     * when absent, as on relays from before announce channels). Any value other than `member` reads
     * as `guest`, as the relay's own `ChannelJoinRole::parse_fail_closed` does, so it never widens
     * who may write.
     */
    fun buzzJoinRole(): String = event?.buzzJoinRole() ?: BUZZ_ROLE_MEMBER

    /**
     * Buzz only: an **announce channel**, an open channel whose joiners become read-only guests
     * (`join_role` = `guest`). Anyone can find, read and join it; only members it was given to can
     * post.
     */
    fun isBuzzAnnounceChannel(): Boolean = BuzzRelayDialect.isBuzz(groupId.relayUrl) && !isPrivate() && buzzJoinRole() == BUZZ_ROLE_GUEST

    /** Buzz only: whether [pubkey] is in this channel as a guest (read-only). */
    fun isBuzzGuest(pubkey: HexKey): Boolean = pubkey in guests && admins.none { it.pubKey == pubkey }

    /** Buzz only: whether [pubkey] is in this channel as a write-only `writer`. */
    fun isBuzzWriter(pubkey: HexKey): Boolean = pubkey in writers && admins.none { it.pubKey == pubkey }

    /**
     * Buzz only: the role the 39002 gives [pubkey] when it is not a plain member (`guest`, `writer`,
     * `bot`, …), for a roster badge; null for a member, an admin (39001 names those) or a stranger.
     */
    fun buzzMemberRole(pubkey: HexKey): String? =
        when {
            !BuzzRelayDialect.isBuzz(groupId.relayUrl) -> null
            isBuzzWriter(pubkey) -> BUZZ_ROLE_WRITER
            isBuzzGuest(pubkey) -> BUZZ_ROLE_GUEST
            else -> null
        }

    /**
     * Buzz only: a **group**, a named list of people (`t` = `group`, buzz `59af4a0e8`). The relay
     * refuses every post in it (`invalid: a group is a list of people and takes no posts`) and every
     * agent; while [isBuzzAdminAdds] is on, its default, only its owners and admins add people.
     */
    fun isBuzzGroup(): Boolean = event?.isBuzzGroup() ?: false

    /**
     * Buzz only: **admin-only adds** (buzz `d87e13874`): only owners and admins add people or change
     * roles, and nobody joins on their own (kind:9021 is refused). The relay's 39000 says so with a bare
     * `admin_adds` flag. A [isBuzzGroup] has it on by default and, since buzz #10464, can turn it off:
     * then people join it with kind:9021 and members add people, as in any open channel.
     */
    fun isBuzzAdminAdds(): Boolean = BuzzRelayDialect.isBuzz(groupId.relayUrl) && event?.buzzAdminAdds() == true

    /** Buzz only: a group's handle, what people type after `@` to mention it (buzz #10472). */
    fun buzzGroupHandle(): String? = if (BuzzRelayDialect.isBuzz(groupId.relayUrl)) event?.buzzGroupHandle() else null

    /** Buzz only: whether people can mention this group by its [buzzGroupHandle] (buzz #10472). */
    fun isBuzzMentionableGroup(): Boolean = BuzzRelayDialect.isBuzz(groupId.relayUrl) && event?.isBuzzMentionableGroup() == true

    /**
     * Buzz only (NIP-MA): the key that signs this channel's member list in place of the relay, as the
     * relay-signed 39000 names it on a relay that advertises the extension. Null for an ordinary
     * channel. While it is set, joins, leaves, adds and removals are requests the authority decides,
     * and only that key's kind:39002 is the roster. Set by the cache, which knows the relay's NIP-11.
     */
    var buzzMembershipAuthority: HexKey? = null
        private set

    /** Records the channel's [buzzMembershipAuthority]; true when it changed. */
    fun updateMembershipAuthority(authority: HexKey?): Boolean {
        if (authority == buzzMembershipAuthority) return false
        buzzMembershipAuthority = authority
        // A new signer's list replaces the old one whole and starts its own ordering: the relay's list
        // (or the previous authority's) neither stays the roster nor keeps the new one out by being
        // dated later.
        members = emptySet()
        guests = emptySet()
        writers = emptySet()
        membersUpdatedAt = 0
        recomputeAllMembers()
        updateChannelInfo()
        return true
    }

    /**
     * Whether a non-member may join this channel on their own (kind:9021, or a self-add). Buzz refuses
     * it on [isBuzzAdminAdds] channels (groups by default), and on DMs, which grow only through kind:41011.
     * Elsewhere the relay decides (closed NIP-29 groups take an invite code).
     */
    fun canSelfJoin(): Boolean = !BuzzRelayDialect.isBuzz(groupId.relayUrl) || (!isBuzzAdminAdds() && event?.isBuzzDmChannel() != true)

    /**
     * Whether [pubkey] may add people (kind:9000), mirroring the relay so the roster only offers an
     * add that can land:
     * - NIP-29: moderators and admins;
     * - Buzz (buzz `d87e13874`): nobody in a DM (DMs grow through kind:41011) or an archived channel;
     *   only owners and admins under [isBuzzAdminAdds] (groups included); otherwise anyone in the
     *   channel but a guest or writer, in open and private channels alike, and in an open channel
     *   whose `join_role` is `member` a non-member too.
     */
    fun canAddMembers(pubkey: HexKey): Boolean {
        val membership = membershipOf(pubkey)
        if (!BuzzRelayDialect.isBuzz(groupId.relayUrl)) return membership.canModerate()
        if (event?.isBuzzDmChannel() == true || isArchived()) return false
        if (membership.canModerate()) return true
        if (isBuzzAdminAdds()) return false
        if (isBuzzGuest(pubkey) || isBuzzWriter(pubkey)) return false
        if (pubkey in members) return true
        return !isPrivate() && buzzJoinRole() == BUZZ_ROLE_MEMBER
    }

    fun isHidden(): Boolean = event?.isHidden() ?: false

    /** Whether the group supports a LiveKit room. Says nothing about anyone being in it: see [isLive]. */
    fun hasLivekit(): Boolean = event?.hasLivekit() ?: false

    /** Whether somebody is in the group's LiveKit room now, by the relay's latest [liveParticipants]. */
    fun isLive(): Boolean = hasLivekit() && liveParticipants.isNotEmpty()

    /** Subgroups: the id of this group's parent on the same host relay, or null when it's a root. */
    fun parentGroupId(): String? = event?.parent()

    /** Subgroups: the ordered ids of this group's direct children (empty when it has none). */
    fun childGroupIds(): List<String> = event?.children() ?: emptyList()

    /** Whether this group sits under a parent group (i.e. it is a subgroup). */
    fun isSubgroup(): Boolean = event?.isRoot() == false

    fun updateGroupInfo(
        event: GroupMetadataEvent,
        eventNote: Note? = null,
    ) {
        // Only newer metadata supersedes; equal-or-older is dropped, so a duplicate
        // arrival isn't reprocessed (no redundant emit) and first-arrival wins on a
        // createdAt tie. First load passes since real events have createdAt > 0.
        if (event.createdAt <= updatedMetadataAt) return
        this.event = event
        this.metadataNote = eventNote
        this.updatedMetadataAt = event.createdAt
        updateChannelInfo()
    }

    fun updateMembers(event: GroupMembersEvent) {
        if (event.createdAt <= membersUpdatedAt) return
        members = event.members().toSet()
        guests = event.buzzGuests()
        writers = event.buzzWriters()
        membersUpdatedAt = event.createdAt
        recomputeAllMembers()
        updateChannelInfo()
    }

    fun updateAdmins(event: GroupAdminsEvent) {
        if (event.createdAt <= adminsUpdatedAt) return
        admins = event.admins()
        adminsUpdatedAt = event.createdAt
        recomputeAllMembers()
        updateChannelInfo()
    }

    fun updatePinned(event: GroupPinnedEvent) {
        // Only newer lists supersede; equal-or-older is dropped so a duplicate
        // arrival isn't reprocessed (no redundant emit).
        if (event.createdAt <= pinnedUpdatedAt) return
        val newPins = event.pins()
        pins = newPins
        pinnedEventIds = newPins.mapNotNull { (it as? EventPin)?.eventId }
        pinnedAddresses = newPins.mapNotNull { (it as? AddressPin)?.address }
        pinnedUpdatedAt = event.createdAt
        updateChannelInfo()
    }

    /**
     * Buzz NIP-PM pin list (kind 30623): the relay-signed list of this channel's pinned messages,
     * newest pin first. Buzz uses it instead of NIP-29's 39005 (a thread summary there), and only
     * pins messages by id, so it folds into [pins] as [EventPin]s. The caller checks the signer.
     */
    fun updateBuzzPins(event: ChannelPinsEvent) {
        if (event.createdAt <= pinnedUpdatedAt) return
        val ids = event.pinnedMessageIds()
        pins = ids.map(::EventPin)
        pinnedEventIds = ids
        pinnedAddresses = emptyList()
        pinnedUpdatedAt = event.createdAt
        updateChannelInfo()
    }

    /**
     * Whether [pubkey] may pin and unpin messages here. NIP-29 (kind 9010) leaves it to moderators.
     * Buzz (NIP-PM) lets anyone who may post in the channel pin, and nobody in an archived channel:
     * the relay checks the rule for posting, so a guest is refused.
     */
    fun canPin(pubkey: HexKey): Boolean =
        if (BuzzRelayDialect.isBuzz(groupId.relayUrl)) {
            // A writer may post chat messages but not pin (NIP-PM: guests and writers cannot).
            canPost(pubkey) && !isBuzzWriter(pubkey)
        } else {
            membershipOf(pubkey).canModerate()
        }

    fun updateGroupRoles(event: GroupRolesEvent) {
        // Only newer definitions supersede; equal-or-older is dropped (no redundant emit).
        if (event.createdAt <= groupRolesUpdatedAt) return
        groupRoles = event.roles()
        groupRolesUpdatedAt = event.createdAt
        updateChannelInfo()
    }

    fun updateLiveParticipants(event: GroupParticipantsEvent) {
        if (event.createdAt <= liveParticipantsUpdatedAt) return
        liveParticipants = event.participants().toSet()
        liveParticipantsUpdatedAt = event.createdAt
        updateChannelInfo()
    }

    private val _liveGeneration = MutableStateFlow(0L)

    /**
     * Bumps each time the open channel's live subscription has to be asked again, under a new
     * subscription id. A Buzz relay ends a member's live channel subscriptions when they leave or are
     * removed (`CLOSED restricted: channel access revoked`, buzz `evict_conn_channel_subscriptions`),
     * and a closed subscription stays closed: the pool resends a REQ only when its filters change. So
     * after a leave, nothing streamed the 39001/39002 that drop the viewer, and after a re-add nothing
     * streamed the ones that bring them back, until the channel was reopened.
     */
    val liveGeneration: StateFlow<Long> = _liveGeneration

    /** Guards the re-subscription state below, so two relay callbacks can't both bump the generation. */
    private val liveLock = KmpLock()

    private var lastRevocationResubscribe: Long = Long.MIN_VALUE / 2

    /**
     * Whether a revocation may still ask again. One retry per revocation: spent by the retry, and given
     * back only by an answered subscription ([onLiveSubscriptionAnswered]) or a membership notice, so a
     * relay that keeps ending the channel with "access revoked" is asked once, not every 30 seconds.
     */
    @Volatile
    private var revocationRetryArmed = true

    private var newestMembershipNotice: Long = 0

    /** When the current live subscription was asked for: a notice older than that is already in it. */
    private var liveSince: Long = 0

    /**
     * The relay ended this channel's live subscription because the viewer lost access to it. Asks
     * again: an open channel still answers a non-member, and a private one refuses with another reason.
     * Once per revocation (until the relay answers again or a membership notice arrives), and at most
     * once per [RESUBSCRIBE_AFTER_REVOCATION_SECS], so a relay that keeps ending it can't loop.
     */
    fun onLiveSubscriptionRevoked(now: Long) {
        liveLock.withLock {
            if (!revocationRetryArmed) return
            if (now - lastRevocationResubscribe < RESUBSCRIBE_AFTER_REVOCATION_SECS) return
            revocationRetryArmed = false
            lastRevocationResubscribe = now
            _liveGeneration.value += 1
        }
    }

    /** The live subscription answered (an EOSE or a live event): a later revocation may ask again. */
    fun onLiveSubscriptionAnswered() {
        if (revocationRetryArmed) return
        liveLock.withLock { revocationRetryArmed = true }
    }

    /** The open channel asked for its live subscription at [now]. */
    fun onLiveSubscriptionOpened(now: Long) {
        liveLock.withLock { if (now > liveSince) liveSince = now }
    }

    /**
     * A Buzz membership notice (kind 44100 added / 44101 removed) for this channel, addressed to the
     * viewer: the relay says to re-read the roster, and a re-added member has to subscribe again.
     * A notice older than the live subscription (history read at startup) is already reflected in
     * what that subscription streams, so it asks nothing again.
     */
    fun onMembershipNotice(createdAt: Long) {
        liveLock.withLock {
            if (createdAt <= newestMembershipNotice) return
            newestMembershipNotice = createdAt
            if (createdAt < liveSince) return
            revocationRetryArmed = true
            _liveGeneration.value += 1
        }
    }

    /** Whether [ref] — an event id hex or a `kind:pubkey:d` address value — is pinned. */
    fun isPinned(ref: String): Boolean = pins.any { it.ref == ref }

    /** The current pin list with [pin] appended (unchanged if it's already pinned). */
    fun pinsWith(pin: GroupPin): List<GroupPin> = if (isPinned(pin.ref)) pins else pins + pin

    /** The current pin list without the entry for [ref], every other pin kept verbatim. */
    fun pinsWithout(ref: String): List<GroupPin> = pins.filter { it.ref != ref }

    /**
     * NIP-29 timeline references (`previous` tag) for an event about to be sent to this
     * group. Returns the first-8-hex-char id prefixes of the most recent events seen here
     * from the host relay, excluding [selfPubkey]'s own posts.
     *
     * The spec uses these to stop a group's events from being replayed out of context on a
     * forked relay: a relay rejects an event whose `previous` refs it doesn't recognise, so
     * we only draw from events we actually received in this channel (guaranteeing the host
     * relay has them) and cap at the spec's window of the last 50. It recommends including
     * at least 3; [max] bounds how many we attach.
     */
    fun previousEventRefs(
        selfPubkey: HexKey,
        max: Int = 8,
    ): List<String> =
        notes
            .mapNotNull { _, note ->
                val createdAt = note.createdAt()
                val author = note.author
                // Require a resolved author so an unlinked note can't slip past the self-exclusion
                // and make us reference our own event (the very thing `previous` guards against).
                if (createdAt != null && author != null && author.pubkeyHex != selfPubkey) note to createdAt else null
            }.sortedByDescending { it.second }
            .take(max)
            .map { it.first.idHex.take(8) }

    /**
     * The shareable NIP-19 `naddr` coordinate for this group's metadata (kind
     * 39000, authored by the relay's own key, with the host relay as a hint), or
     * null until the relay-signed metadata has loaded (we need its author key).
     */
    fun toNAddr(): String? {
        val relaySelf = event?.pubKey ?: return null
        return NAddress.createOrNull(GroupMetadataEvent.KIND, relaySelf, groupId.id, groupId.relayUrl)
    }

    /** Number of known members (admins are members too). */
    fun memberCount(): Int = allMembers.size

    /** Whether the relay-signed roster (39001/39002) has arrived, so [membershipOf] reflects the relay. */
    fun hasRoster(): Boolean = membersUpdatedAt > 0 || adminsUpdatedAt > 0

    /** Every known member and admin. The set is replaced, never mutated, when the roster changes. */
    fun allMemberKeys(): Set<HexKey> = allMembers

    /**
     * The subset of this group's members/admins that [follows] contains — "people you follow who
     * are in here". Reads the cached [allMembers] set, so it's cheap to call per recomposition.
     */
    fun participatingFollows(follows: Set<HexKey>): List<HexKey> {
        if (follows.isEmpty() || allMembers.isEmpty()) return emptyList()
        return allMembers.filter { it in follows }
    }

    /**
     * The relay's view of [pubkey]'s membership, from the signed admin/member
     * lists. Returns [RelayGroupMembership.NONE] when not in either list (or when
     * the lists haven't loaded yet).
     */
    fun membershipOf(pubkey: HexKey): RelayGroupMembership {
        val admin = admins.firstOrNull { it.pubKey == pubkey }
        if (admin != null) {
            return when {
                admin.roles.any { role -> RelayGroupMembership.ADMIN_ROLES.any { role.equals(it, true) } } -> RelayGroupMembership.ADMIN

                // Presence in the kind-39001 admins list IS the moderation signal;
                // the role labels (moderator, ceo, owner, …) are relay-defined. So
                // anyone in that list who isn't the top-level admin is at least a
                // moderator — never demote them to a plain member just because the
                // role string is unrecognized or absent.
                else -> RelayGroupMembership.MODERATOR
            }
        }
        if (pubkey in members) return RelayGroupMembership.MEMBER
        // Buzz community-level fallback: a member of the relay's NIP-43 community roster (kind 13534 /
        // 8000-8001) may participate in every channel on that relay even without a per-channel 39002
        // entry — so a community member/admin isn't wrongly gated. Mapped to MEMBER only (never channel
        // ADMIN) to avoid over-granting per-channel moderation. Buzz-only: the concept doesn't exist on
        // standard NIP-29 relays.
        if (BuzzRelayDialect.isBuzz(groupId.relayUrl) && BuzzCommunityMembership.isMember(groupId.relayUrl, pubkey)) {
            return RelayGroupMembership.MEMBER
        }
        return RelayGroupMembership.NONE
    }

    /**
     * Whether posting here requires the author to appear in the relay-signed roster (39001/39002).
     *
     * Standard NIP-29 relays require membership to post to every group (an `open` group only means a
     * kind-9021 join is auto-approved — you must still be a member to write). Buzz relaxes this: on a
     * Buzz relay an **open** (non-`private`) channel whose `join_role` is `member` accepts kind-9 from
     * any authenticated relay member with NO per-channel join. A private channel, or an announce
     * channel ([isBuzzAnnounceChannel]), takes posts only from its roster. [isClosed] says nothing
     * about who may post.
     */
    fun requiresMembershipToPost(): Boolean = !BuzzRelayDialect.isBuzz(groupId.relayUrl) || isPrivate() || buzzJoinRole() != BUZZ_ROLE_MEMBER || isBuzzAdminAdds()

    /**
     * Whether [pubkey] may post here, mirroring the relay's write gate so the composer shows exactly
     * where a message would be accepted:
     * - a roster member/mod/admin may, except a Buzz **guest**, whom the relay refuses
     *   (`restricted: only members can post in this channel`);
     * - on an open Buzz channel with `join_role` = `member` any authenticated relay member may, even
     *   without a per-channel join;
     * - on a Buzz announce channel a non-member may not, community member or not: joining would only
     *   make them a guest;
     * - on a Buzz admin-only-adds channel a non-member may not (they could not join it);
     * - in a Buzz group nobody may: a group takes no posts;
     * - in an archived channel nobody may, owners included: the relay refuses every write there
     *   (`invalid: channel is archived`) until it is restored.
     */
    fun canPost(pubkey: HexKey): Boolean {
        if (isArchived()) return false
        if (BuzzRelayDialect.isBuzz(groupId.relayUrl)) {
            if (isBuzzGroup()) return false
            if (isBuzzGuest(pubkey)) return false
            if (isBuzzAnnounceChannel()) return pubkey in members || admins.any { it.pubKey == pubkey }
        }
        return !requiresMembershipToPost() || membershipOf(pubkey).isMember()
    }

    fun anyNameStartsWith(prefix: String): Boolean =
        groupId.id.contains(prefix, true) ||
            event?.name()?.contains(prefix, true) == true ||
            event?.about()?.contains(prefix, true) == true

    // Synthetic note representing this group in list views (the Messages tab) before any message
    // has loaded — so a group the user just joined shows up immediately instead of waiting for its
    // first cached kind-9. Mirrors MarmotGroupChatroom.placeholderNote(): adds this channel as a
    // gatherer so the list row resolves back to it, and is cached with a stable id so equality-based
    // feed diffing treats it as the same row across refreshes.
    private val placeholderLock = KmpLock()
    private var cachedPlaceholder: Note? = null

    fun placeholderNote(): Note =
        placeholderLock.withLock {
            cachedPlaceholder ?: Note(placeholderIdHex(groupId)).apply {
                addGatherer(this@RelayGroupChannel)
                cachedPlaceholder = this
            }
        }

    companion object {
        /** The least time between two re-subscriptions after the relay ended the live one. */
        const val RESUBSCRIBE_AFTER_REVOCATION_SECS = 30L

        /**
         * Whether a CLOSED [message] ends a channel subscription because the viewer lost access to the
         * channel: Buzz's `restricted: channel access revoked` (a leave, a removal, an archive).
         */
        fun isAccessRevocation(message: String): Boolean = message.contains("channel access revoked", ignoreCase = true)

        fun placeholderIdHex(groupId: GroupId): HexKey = "relaygroup-empty-${groupId.toKey()}"
    }
}
