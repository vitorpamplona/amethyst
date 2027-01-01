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
package com.vitorpamplona.amethyst.commons.model

import com.vitorpamplona.amethyst.commons.actions.notes.AnonymousPosts
import com.vitorpamplona.amethyst.commons.defaults.DefaultNIP65RelaySet
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.model.nip17Dms.Nip17WrapRelaySet
import com.vitorpamplona.amethyst.commons.model.nip17Dms.Nip17WrapRelaySource
import com.vitorpamplona.amethyst.commons.model.nip17Dms.Nip17WrapRelays
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.GroupHostKinds
import com.vitorpamplona.amethyst.commons.nip34Git.repository.repositoryRelays
import com.vitorpamplona.quartz.experimental.trustedLists.users.UserTrustedListEvent
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.fastForEach
import com.vitorpamplona.quartz.nip01Core.core.isReplaceable
import com.vitorpamplona.quartz.nip01Core.hints.AddressHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.EventHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.PubKeyHintProvider
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.people.taggedUserIds
import com.vitorpamplona.quartz.nip17Dm.base.BaseDMGroupEvent
import com.vitorpamplona.quartz.nip29RelayGroups.groupId
import com.vitorpamplona.quartz.nip29RelayGroups.isGroupScoped
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupAdminsEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMembersEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupParticipantsEvent
import com.vitorpamplona.quartz.nip30CustomEmoji.pack.EmojiPackEvent
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip34Git.state.GitRepositoryStateEvent
import com.vitorpamplona.quartz.nip37Drafts.DraftWrapEvent
import com.vitorpamplona.quartz.nip51Lists.appCurationSet.AppCurationSetEvent
import com.vitorpamplona.quartz.nip51Lists.articleCurationSet.ArticleCurationSetEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.BookmarkListEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.OldBookmarkListEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkSet.BookmarkSetEvent
import com.vitorpamplona.quartz.nip51Lists.followSet.FollowSetEvent
import com.vitorpamplona.quartz.nip51Lists.interestSet.InterestSetEvent
import com.vitorpamplona.quartz.nip51Lists.kindMuteSet.KindMuteSetEvent
import com.vitorpamplona.quartz.nip51Lists.mediaStarterPack.MediaStarterPackEvent
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.nip51Lists.pictureCurationSet.PictureCurationSetEvent
import com.vitorpamplona.quartz.nip51Lists.relaySets.RelaySetEvent
import com.vitorpamplona.quartz.nip51Lists.releaseArtifactSet.ReleaseArtifactSetEvent
import com.vitorpamplona.quartz.nip51Lists.starterPack.StarterPackEvent
import com.vitorpamplona.quartz.nip51Lists.videoCurationSet.VideoCurationSetEvent
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.MeetingRoomEvent
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.MeetingSpaceEvent
import com.vitorpamplona.quartz.nip53LiveActivities.streaming.LiveActivitiesEvent
import com.vitorpamplona.quartz.nip58Badges.accepted.AcceptedBadgeSetEvent
import com.vitorpamplona.quartz.nip59Giftwrap.seals.SealEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip64Chess.jester.JesterEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip78AppData.AppSpecificDataEvent
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.UserAssertionEvent
import com.vitorpamplona.quartz.nip88Polls.poll.PollEvent
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.SlashCommandEvent
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.tags.ScopeTag
import com.vitorpamplona.quartz.nipCDSlashCommands.invocation.SlashCommandInvocation

/**
 * The signed-in account's own relay sets, as [BroadcastRelayPlanner] needs them. The app
 * implements it over `Account`'s relay-list flows ([EventBroadcaster]); amy over its
 * `~/.amy` relay lists.
 */
interface BroadcastRelaySource {
    /** The signed-in user, as a [User] of the same cache the planner reads. */
    fun userProfile(): User

    /** Where others reach this user: the NIP-65 inbox plus local relays. */
    fun notificationRelays(): Set<NormalizedRelayUrl>

    /** The user's broadcast-relay list (NIP-51 kind:10088). */
    fun broadcastRelays(): Set<NormalizedRelayUrl>

    /** The NIP-65 outbox plus private and local relays, with the broadcast list mixed in. */
    fun outboxRelays(): Set<NormalizedRelayUrl>

    /** The same outbox without the broadcast list — for personal and channel events. */
    fun personalOutboxRelays(): Set<NormalizedRelayUrl>

    /** Where a profile (kind:0) or relay list (kind:10002) goes: every relay we know of. */
    fun everywhereRelays(): Set<NormalizedRelayUrl>

    /** The installed slash commands (NIP-CD) that [event] invokes. */
    fun invokedSlashCommands(event: Event): List<SlashCommandEvent> = emptyList()

    /**
     * The host relays the user's own joined-groups list (NIP-51 kind:10009) names for the NIP-29
     * group [groupId]: where a group's content goes when this cache has no channel for it yet.
     */
    fun joinedGroupHosts(groupId: String): Set<NormalizedRelayUrl> = emptySet()
}

/** How far up a reply chain the repository of a git event is looked for. */
private const val MAX_GIT_PARENT_DEPTH = 4

private const val REPOSITORY_PREFIX = "${GitRepositoryEvent.KIND}:"

/** NIP-34 kinds: announcement, state, patch, PR, PR update, issue, reply, cover note, statuses, review. */
private val GIT_KINDS =
    setOf(
        GitRepositoryEvent.KIND,
        GitRepositoryStateEvent.KIND,
        1617,
        1618,
        1619,
        1621,
        1622,
        1624,
        1630,
        1631,
        1632,
        1633,
        7321,
    )

/** Kinds that act on another event: a NIP-22 comment, reaction, repost, label and deletion. */
private val ACTING_KINDS = setOf(1111, 7, 6, 16, 1985, 5)

/** Kinds that only act on another event (reaction, repost, label, deletion): they live where their target lives. */
private val COMPANION_KINDS = setOf(7, 6, 16, 1985, 5)

/**
 * Where an event the user publishes should go: the NIP-65 outbox model plus relay hints,
 * the inboxes of everyone the event tags or answers, channel and NIP-29 group home relays,
 * the broadcast list, and DM inboxes for gift wraps. Pure routing policy over an
 * [EventCache] and the account's own relay sets ([BroadcastRelaySource]) — no publishing.
 *
 * Extracted from `EventBroadcaster` so the app and amy route every event identically:
 * [EventBroadcaster] delegates here with the app's `LocalCache`; amy builds an
 * [EventCache] from its local store and calls the same methods.
 */
class BroadcastRelayPlanner(
    private val cache: EventCache,
    private val source: BroadcastRelaySource,
) {
    private fun computeRelayListForLinkedUser(user: User): Set<NormalizedRelayUrl> =
        if (user == source.userProfile()) {
            source.notificationRelays()
        } else {
            user.inboxRelays()?.ifEmpty { null }?.toSet()
                ?: (
                    cache.relayHints
                        .hintsForKey(user.pubkeyHex)
                        .toSet() + user.allUsedRelays()
                )
        }

    private fun computeRelayListForLinkedUser(pubkey: HexKey): Set<NormalizedRelayUrl> =
        if (pubkey == source.userProfile().pubkeyHex) {
            source.notificationRelays()
        } else {
            cache
                .getUserIfExists(pubkey)
                ?.inboxRelays()
                ?.ifEmpty { null }
                ?.toSet()
                ?: cache.relayHints
                    .hintsForKey(pubkey)
                    .toSet()
        }

    /**
     * The host relays of the NIP-29 group [event] is scoped to: the cached group channels first,
     * then the user's own joined-groups list. Empty when [event] is not group-scoped or neither
     * knows the group.
     */
    private fun groupHostsOf(event: Event): Set<NormalizedRelayUrl> {
        val groupId = event.groupId() ?: return emptySet()
        return cache.relayGroupHostsFor(groupId).ifEmpty { source.joinedGroupHosts(groupId) }
    }

    /**
     * Where the group-scoped companion [event] (a reaction, repost, label or deletion) goes when its
     * group's host is unknown: the relays the group notes it acts on were seen on, which for a NIP-29
     * room is its host. Never the outbox: an empty set means no relay can take it.
     */
    private fun seenOnRelaysOfCitedGroupNotes(event: Event): Set<NormalizedRelayUrl> {
        val groupId = event.groupId() ?: return emptySet()
        val relays = HashSet<NormalizedRelayUrl>()
        event.tags.fastForEach { tag ->
            if (tag.size < 2) return@fastForEach
            val cited =
                when (tag[0]) {
                    "e", "E", "q" -> cache.getNoteIfExists(tag[1])
                    "a", "A" -> Address.parse(tag[1])?.let { cache.getAddressableNoteIfExists(it) }
                    else -> null
                }
            if (cited?.event?.groupId() == groupId) relays.addAll(cited.relays)
        }
        return relays
    }

    private fun computeRelaysForChannels(event: Event): Set<NormalizedRelayUrl> = cache.getAnyChannel(event)?.relays() ?: emptySet()

    // Personal events the user stores just for themselves — drafts, app settings, bookmark
    // lists — and channel/community events that already declare their own home relays
    // should not be replicated to the user's broadcasting relays. Channel/community events
    // that don't define any home relays fall through to broadcast, since there's nowhere
    // else for them to land.
    private fun wantsBroadcastRelays(event: Event): Boolean {
        if (event is DraftWrapEvent ||
            event is AppSpecificDataEvent ||
            event is BookmarkListEvent ||
            event is OldBookmarkListEvent ||
            event is BookmarkSetEvent
        ) {
            return false
        }
        if (event is PollEvent && event.relays().isNotEmpty()) return false
        if (event is MeetingSpaceEvent && event.allRelayUrls().isNotEmpty()) return false
        if (event is MeetingRoomEvent && event.allRelayUrls().isNotEmpty()) return false
        if (event is LiveActivitiesEvent && event.allRelayUrls().isNotEmpty()) return false

        val channelRelays = cache.getAnyChannel(event)?.relays()
        if (channelRelays != null && channelRelays.isNotEmpty()) return false

        // A group-scoped event whose room this cache doesn't know yet: it still must not go to the
        // broadcast list. Its `h` tag names a room only its host can serve, so broadcasting it says
        // "I am in this group" to relays that can do nothing with the content.
        if (event.isGroupScoped()) return false

        return true
    }

    fun computeRelayListToBroadcast(event: Event): Set<NormalizedRelayUrl> = privateGitRelays(event) ?: computeRelayListToBroadcast(event, mutableSetOf())

    /** Where the deletion of [notes] goes; a private repository's events' deletions stay on its relays. */
    private fun privateDeletionRelays(notes: List<Note>): Set<NormalizedRelayUrl>? {
        val private = notes.mapNotNull { note -> note.event?.let { privateGitRelays(it) } }
        if (private.isEmpty()) return null
        return private.flatMapTo(HashSet()) { it } + notes.flatMap { it.relays }
    }

    /**
     * GRASP-08: an event of a private repository (its announcement, or anything filed under it or
     * acting on something filed under it) goes only to that repository's relays, never to the
     * user's or anyone's outbox. Null when the event belongs to no private repository.
     *
     * A repository whose announcement the cache lacks may be private: until it loads, the event
     * goes only where the items it acts on were seen (or, with none seen, to the relay hints that
     * name the repository), not to the outbox.
     *
     * Only git events and what acts on them count (see [actsOnRepository]): an ordinary note that
     * merely names a repository in an `a` tag routes as usual, so no note can steer the replies and
     * reactions to it onto a relay its author picked.
     */
    private fun privateGitRelays(event: Event): Set<NormalizedRelayUrl>? {
        // Gift wraps, seals, rumors and NIP-29 group content have their own routing rules.
        if (event is GiftWrapEvent || event is SealEvent || event is BaseDMGroupEvent || event.sig.isEmpty()) return null
        if (event is GitRepositoryEvent) return if (event.isPrivate()) event.repositoryRelays() else null
        if (groupHostsOf(event).isNotEmpty()) return null
        val walk = gitWalk(event)
        if (walk.repositories.isEmpty()) return null
        val announcements = walk.repositories.map { cache.getAddressableNoteIfExists(it)?.event as? GitRepositoryEvent }
        val private = announcements.filterNotNull().filter { it.isPrivate() }
        if (private.isNotEmpty()) return private.flatMapTo(HashSet()) { it.repositoryRelays() }
        if (announcements.all { it != null }) return null
        // Unknown: where its items were seen, rather than a hint someone else wrote; nowhere known,
        // the usual routing is all there is.
        return walk.seenOn.ifEmpty { walk.hints }.ifEmpty { null }
    }

    /** What [gitWalk] found: the repositories an event belongs to, where its items were seen, and the hints naming them. */
    private class GitWalk(
        val repositories: List<Address>,
        val seenOn: Set<NormalizedRelayUrl>,
        val hints: Set<NormalizedRelayUrl>,
    )

    /**
     * The repositories [event] belongs to, breadth first up to [MAX_GIT_PARENT_DEPTH] levels: the
     * ones it names when it is a git event or acts on one, else those of what it points at (e/E/q
     * and a/A). Breadth first, so a short path to a private item is never hidden by a long one
     * that reached the same event at the depth limit.
     */
    private fun gitWalk(event: Event): GitWalk {
        val repositories = LinkedHashSet<Address>()
        val seenOn = HashSet<NormalizedRelayUrl>()
        val hints = HashSet<NormalizedRelayUrl>()
        val visited = HashSet<HexKey>()
        var level = listOf(event)
        var depth = 0
        while (level.isNotEmpty() && depth <= MAX_GIT_PARENT_DEPTH) {
            val next = ArrayList<Event>()
            for (current in level) {
                if (!visited.add(current.id)) continue
                // The items acted on were seen somewhere; the event being published was not.
                if (depth > 0) cache.getNoteIfExists(current.id)?.relays?.let { seenOn.addAll(it) }
                val own = if (actsOnRepository(current)) gitRepositoryAddresses(current, hints) else emptyList()
                if (own.isNotEmpty()) {
                    repositories.addAll(own)
                    continue
                }
                if (depth == MAX_GIT_PARENT_DEPTH) continue
                current.tags.fastForEach { tag ->
                    if (tag.size < 2) return@fastForEach
                    val parent =
                        when (tag[0]) {
                            "e", "E", "q" -> cache.getNoteIfExists(tag[1])?.event
                            "a", "A" -> Address.parse(tag[1])?.let { cache.getAddressableNoteIfExists(it)?.event }
                            else -> null
                        }
                    if (parent != null) next.add(parent)
                }
            }
            level = next
            depth++
        }
        return GitWalk(repositories.toList(), seenOn, hints)
    }

    /** Git events, and the kinds that act on them (comments, reactions, reposts, labels, deletions). */
    private fun actsOnRepository(event: Event): Boolean = event.kind in GIT_KINDS || event.kind in ACTING_KINDS

    /** The repositories [event] names (adding the hints of those tags to [hints]); a repository's own address for an announcement or its signed state. */
    private fun gitRepositoryAddresses(
        event: Event,
        hints: MutableSet<NormalizedRelayUrl>,
    ): List<Address> {
        if (event is GitRepositoryEvent) return listOf(Address(GitRepositoryEvent.KIND, event.pubKey, event.dTag()))
        if (event is GitRepositoryStateEvent) return listOf(Address(GitRepositoryEvent.KIND, event.pubKey, event.dTag()))
        val found = ArrayList<Address>()
        event.tags.fastForEach { tag ->
            if (tag.size > 1 && (tag[0] == "a" || tag[0] == "A") && tag[1].startsWith(REPOSITORY_PREFIX)) {
                Address.parse(tag[1])?.let { found.add(it) }
                tag.getOrNull(2)?.let { RelayUrlNormalizer.normalizeOrNull(it) }?.let { hints.add(it) }
            }
        }
        return found
    }

    private fun computeRelayListToBroadcast(
        event: Event,
        visited: MutableSet<HexKey>,
    ): Set<NormalizedRelayUrl> {
        // a-tagged events can form cycles; without this the two recursive descents stack-overflow.
        if (!visited.add(event.id)) return emptySet()

        if (event is GiftWrapEvent) return computeGiftWrapRelays(event).relays
        // Seals, inner DM messages, and unsigned rumors never get broadcast
        // relays: they only travel inside gift wraps.
        if (event is SealEvent || event is BaseDMGroupEvent || event.sig.isEmpty()) {
            return emptySet()
        }

        // NIP-29 group content, and everything that refers to it — a kind-9 message, a kind-1111 comment,
        // a like, a zap request — exists in a room on a host relay and nowhere else. The room's members
        // read it there; the author's outbox and the broadcast list can neither serve it to them nor do
        // anything else useful with it, and for a private or closed group publishing it there advertises
        // who is in which room. So the host wins outright rather than being one more relay in the union.
        // Same rule the group reply composer already applies (CommentPostViewModel), applied to every
        // group-scoped event instead of just that one path.
        val groupHosts = groupHostsOf(event)
        if (groupHosts.isNotEmpty()) return groupHosts
        // A reaction, repost, label or deletion scoped to a group this device knows no host for goes
        // only where the room's notes it acts on were seen, or nowhere (the caller refuses it), never
        // to the outbox: its `h` tag would tell public relays who is in which room.
        if (event.kind in COMPANION_KINDS && event.isGroupScoped()) return seenOnRelaysOfCitedGroupNotes(event)

        val includeBroadcast = wantsBroadcastRelays(event)
        val broadcastRelays = if (includeBroadcast) source.broadcastRelays() else emptySet()

        if (event is MetadataEvent || event is AdvertisedRelayListEvent) {
            // everywhere
            return source.everywhereRelays() + broadcastRelays
        }

        val relayList = mutableSetOf<NormalizedRelayUrl>()
        relayList.addAll(broadcastRelays)

        val author = cache.getUserIfExists(event.pubKey)

        if (author != null) {
            if (author == source.userProfile()) {
                if (includeBroadcast) {
                    relayList.addAll(source.outboxRelays())
                } else {
                    // outboxRelays() mixes in the broadcast list; for personal/channel events
                    // we want the user's NIP-65 / private / local outbox without it.
                    relayList.addAll(source.personalOutboxRelays())
                }
            } else {
                val relays =
                    author.outboxRelays()?.ifEmpty { null }
                        ?: author.allUsedRelaysOrNull()
                        ?: cache.relayHints.hintsForKey(author.pubkeyHex)

                relayList.addAll(relays)
            }
        } else {
            relayList.addAll(cache.relayHints.hintsForKey(event.pubKey))
        }

        if (event is PubKeyHintProvider) {
            event.pubKeyHints().forEach {
                relayList.add(it.relay)
            }
            event.linkedPubKeys().forEach { pubkey ->
                relayList.addAll(computeRelayListForLinkedUser(pubkey))
            }
        }

        if (event is EventHintProvider) {
            event.eventHints().forEach {
                relayList.add(it.relay)
            }
            event.linkedEventIds().forEach { eventId ->
                cache.getNoteIfExists(eventId)?.let { linkedNote ->
                    val linkedNoteAuthor = linkedNote.author

                    if (linkedNoteAuthor != null) {
                        relayList.addAll(computeRelayListForLinkedUser(linkedNoteAuthor))
                    } else {
                        relayList.addAll(linkedNote.relays.toSet())
                    }

                    linkedNote.event?.let { linkedEvent ->
                        relayList.addAll(computeRelayListToBroadcast(linkedEvent, visited))
                    }
                }
            }
        }

        if (event is AddressHintProvider) {
            event.addressHints().forEach {
                relayList.add(it.relay)
            }

            // An `a` coordinate names its own author, so the addressed user's inbox is reachable
            // straight from the tag. Everything in the loop below is nested inside a cache
            // lookup, so without this an event aimed at an addressable this device never cached
            // - an RSVP to a calendar appointment that arrived as a bare reference, say - went
            // only to the sender's own outbox and never to the author it was answering.
            addressedAuthors(event).forEach { authorPubKey ->
                relayList.addAll(computeRelayListForLinkedUser(authorPubKey))
            }

            event.linkedAddressIds().forEach { addressId ->
                cache.getAddressableNoteIfExists(addressId)?.let { linkedNote ->
                    val linkedNoteAuthor = linkedNote.author

                    if (linkedNoteAuthor != null) {
                        relayList.addAll(computeRelayListForLinkedUser(linkedNoteAuthor))
                    } else {
                        relayList.addAll(linkedNote.relays.toSet())
                    }

                    linkedNote.event?.let { linkedEvent ->
                        relayList.addAll(computeRelayListToBroadcast(linkedEvent, visited))
                    }
                }
            }
        }

        // NIP-34: the repository's own relays are where its patches and issues are read, and a
        // GRASP server only hosts a repository whose announcement it holds. Issues, patches and
        // PRs reach this through their `a` tag, which recurses into the cached announcement.
        if (event is GitRepositoryEvent) {
            relayList.addAll(event.relaysNorm())
        }

        if (event is PollEvent) {
            relayList.addAll(event.relays())
        }

        // Only for the event being published: one it links to was sent when it was written.
        // A group's event stays on its host relay, even while that isn't known.
        if (visited.size == 1 && !event.isGroupScoped()) relayList.addAll(slashCommandRelays(event))

        // A chess game is played on the relays it was found on: an opponent on jesterui, say,
        // listens only to its own relay set, so its moves have to reach those relays too.
        if (event is JesterEvent) {
            event.startEventId()?.let { gameId -> cache.getNoteIfExists(gameId)?.relays?.let(relayList::addAll) }
        }

        if (event is MeetingSpaceEvent) {
            relayList.addAll(event.allRelayUrls())
        }

        if (event is MeetingRoomEvent) {
            relayList.addAll(event.allRelayUrls())
        }

        if (event is LiveActivitiesEvent) {
            relayList.addAll(event.allRelayUrls())
        }

        relayList.addAll(computeRelaysForChannels(event))

        return relayList
    }

    /**
     * NIP-CD: an invocation carries no tags, so its executors are reached through what its text
     * names. It goes to the inbox of the one it targets and of the author of each installed command
     * it invokes, and to the relays those commands say they listen on.
     */
    private fun slashCommandRelays(event: Event): Set<NormalizedRelayUrl> {
        if (event.pubKey != source.userProfile().pubkeyHex) return emptySet()
        val invocation = SlashCommandInvocation.parse(event.content) ?: return emptySet()
        val commands = source.invokedSlashCommands(event)
        val executors = commands.mapTo(HashSet()) { it.pubKey }
        invocation.executor?.let(executors::add)
        return executors.flatMapTo(HashSet()) { computeRelayListForLinkedUser(it) } +
            commands.flatMap { it.scopes() }.filterIsInstance<ScopeTag.OnRelay>().map { it.relay }
    }

    /**
     * Where a gift wrap goes, and which source of [Nip17WrapRelays] the relays came from: the
     * recipient's kind:10050, then (for our own copy) our notification relays, their NIP-65 inbox
     * and the relays they were seen on.
     */
    fun computeGiftWrapRelays(wrap: GiftWrapEvent): Nip17WrapRelaySet {
        val receiver = wrap.recipientPubKey() ?: return Nip17WrapRelaySet(emptySet(), Nip17WrapRelaySource.NONE)
        return computeGiftWrapRelays(receiver)
    }

    /** Where a gift wrap to [receiver] goes: known before there is a wrap, so a file for them is not uploaded in vain. */
    fun computeGiftWrapRelays(receiver: HexKey): Nip17WrapRelaySet =
        Nip17WrapRelays.resolve(
            cache,
            receiver,
            source.userProfile().pubkeyHex,
            myRelays = ::myGiftWrapRelays,
            notificationRelays = source::notificationRelays,
        )

    private fun myGiftWrapRelays() = source.notificationRelays() + source.outboxRelays()

    /**
     * The relays of ours that [computeGiftWrapRelays] also dials in a peer's kind:10050, so a check
     * of whether a peer can be reached agrees with where the wraps go.
     */
    fun myRelaysForPeersDmInbox(): Set<NormalizedRelayUrl> = Nip17WrapRelays.mine(cache, source.userProfile().pubkeyHex, myGiftWrapRelays())

    /**
     * Where the user's own lists and settings go (kind:3, kind:0 edits aside): their full outbox,
     * NIP-65 plus private storage, local and broadcast relays. `EventBroadcaster.sendMyPublicAndPrivateOutbox`
     * and amy's follow/unfollow both publish there.
     */
    fun computeMyListRelays(): Set<NormalizedRelayUrl> = source.outboxRelays()

    /**
     * Every relay the user is known on, for the profile edit's kind:0 and kind:10011.
     * `EventBroadcaster.sendLiterallyEverywhere` and `amy profile edit` both publish there.
     */
    fun computeEverywhereRelays(): Set<NormalizedRelayUrl> = source.everywhereRelays()

    /**
     * Where something about [note] goes when either it or [event] (the reaction, repost or deletion
     * acting on it) belongs to a NIP-29 group: the group's host relays (from the cached channels or
     * the user's joined-groups list), or with the group unknown to both, the relays the note was seen
     * on. Null when neither is group-scoped; empty when no relay is known, which callers must refuse
     * (see [isUnroutableGroupEvent]) rather than publish nowhere.
     */
    private fun groupRelaysOf(
        event: Event,
        note: Note?,
    ): Set<NormalizedRelayUrl>? {
        val target = note?.event
        val eventGroup = event.groupId()
        val targetGroup = target?.groupId()
        if (eventGroup == null && targetGroup == null) return null
        val hosts = groupHostsOf(event)
        val allHosts = if (target != null && targetGroup != eventGroup) hosts + groupHostsOf(target) else hosts
        if (allHosts.isNotEmpty()) return allHosts
        return note?.relays?.toSet() ?: emptySet()
    }

    /**
     * True when [event], or the [targets] it acts on, belongs to a NIP-29 group and [relays] (what
     * this planner chose for it) is empty: no host is known, so it can go nowhere. Callers refuse
     * such an action instead of applying it locally and publishing to no relay.
     */
    fun isUnroutableGroupEvent(
        relays: Set<NormalizedRelayUrl>,
        event: Event?,
        targets: List<Note> = emptyList(),
    ): Boolean = relays.isEmpty() && (event?.isGroupScoped() == true || targets.any { it.event?.isGroupScoped() == true })

    /**
     * True when [event] is NIP-29 group content and a relay in [relays] (what this planner chose for
     * it) is a host known to refuse its kind ([GroupHostKinds]): the group's own host would refuse
     * it. Callers refuse such an action instead of applying it locally.
     */
    fun isRefusedByGroupHost(
        relays: Set<NormalizedRelayUrl>,
        event: Event?,
    ): Boolean = event != null && event.isGroupScoped() && GroupHostKinds.anyRefuses(relays, event.kind)

    /**
     * Whether a repost of [note] can be sent: always for a note outside any NIP-29 group; for a
     * group's note, only when a host of the group is known (the relays [computeMyReactionToNote]
     * would pick) and none of them refuses the repost's kind.
     */
    fun canRepost(note: Note): Boolean {
        val target = note.event ?: return true
        if (target.groupId() == null) return true
        val hosts = groupHostsOf(target).ifEmpty { note.relays.toSet() }
        return hosts.isNotEmpty() && !GroupHostKinds.anyRefuses(hosts, GroupHostKinds.repostKindFor(target.kind))
    }

    fun computeRelayListToBroadcast(note: Note): Set<NormalizedRelayUrl> {
        val noteEvent = note.event
        return if (noteEvent != null) {
            computeRelayListToBroadcast(noteEvent)
        } else {
            note.relays.toSet()
        }
    }

    fun computeMyReactionToNote(
        note: Note,
        reaction: Event,
    ): Set<NormalizedRelayUrl> {
        // A reaction or repost of a NIP-29 group's message stays in the room: on the group's host relay.
        groupRelaysOf(reaction, note)?.let { return it }
        // A reaction or repost of a private repository's event stays on that repository's relays.
        privateGitRelays(reaction)?.let { return it }
        val relaysItCameFrom = note.relays

        val inboxRelaysOfTheAuthorOfTheOriginalNote =
            note.author?.inboxRelays() ?: note.author?.pubkeyHex?.let {
                cache.relayHints.hintsForKey(it)
            } ?: emptyList()

        val reactionOutBoxRelays = source.outboxRelays()

        val taggedUsers = reaction.taggedUserIds() + (note.event?.taggedUserIds() ?: emptyList())

        val taggedUserInboxRelays =
            taggedUsers.flatMapTo(mutableSetOf()) { pubkey ->
                if (pubkey == source.userProfile().pubkeyHex) {
                    source.notificationRelays()
                } else {
                    cache
                        .getUserIfExists(pubkey)
                        ?.inboxRelays()
                        ?.ifEmpty { null }
                        ?.toSet()
                        ?: cache.relayHints.hintsForKey(pubkey).toSet()
                }
            }

        val channelRelays = cache.getAnyChannel(note)?.relays() ?: emptySet()

        val replyRelays =
            note.replyTo?.flatMapTo(mutableSetOf()) {
                val existingRelays = it.relays.toSet()

                val replyToAuthor = it.author

                val replyAuthorRelays =
                    if (replyToAuthor != null) {
                        if (replyToAuthor == source.userProfile()) {
                            source.outboxRelays()
                        } else {
                            replyToAuthor.inboxRelays()?.ifEmpty { null }?.toSet()
                                ?: replyToAuthor.allUsedRelaysOrNull()
                                ?: cache.relayHints
                                    .hintsForKey(replyToAuthor.pubkeyHex)
                                    .ifEmpty { null }
                                    ?.toSet()
                                ?: emptySet()
                        }
                    } else {
                        emptySet()
                    }

                existingRelays + replyAuthorRelays
            } ?: emptySet()

        return reactionOutBoxRelays +
            inboxRelaysOfTheAuthorOfTheOriginalNote +
            taggedUserInboxRelays +
            channelRelays +
            replyRelays +
            relaysItCameFrom
    }

    /**
     * Where a NIP-09 deletion of [notes] goes: wherever the targets are. A relay can only honour
     * a deletion it receives (NIP-09: "broadcast deletion request events to other relays which
     * don't have it"), so that is our outbox, every relay a target was seen on, and every relay
     * a target was routed to when it was published: a reply or a reaction also went to the
     * inboxes of the people it notified. A list of people (a kind:3, a follow set) was not sent
     * to them ([isListOfPeople]).
     *
     * NIP-29 group content lives only on its group's host relay: its deletion goes there and
     * nowhere else (the kind:5 carries the group's `h`, see `DeletionActions`), even when the
     * host is unknown, rather than telling public relays what the group held. Batch group
     * content per group (`DeletionActions.batches`).
     */
    fun computeDeletionRelays(notes: List<Note>): Set<NormalizedRelayUrl> {
        // A kind 5 names the deleted event's id and kind: for a private repository's event, that
        // must not reach the outbox either.
        privateDeletionRelays(notes)?.let { return it }
        val events = notes.mapNotNull { it.event }
        if (events.any { it.isGroupScoped() }) {
            val hosts = events.flatMapTo(mutableSetOf()) { groupHostsOf(it) }
            return hosts.ifEmpty { notes.flatMapTo(mutableSetOf()) { it.relays } }
        }
        val myRelayList = source.outboxRelays().toMutableSet()
        notes.forEach { note ->
            myRelayList.addAll(note.relays)
            val event = note.event
            if (event != null && addressedPeople(event).size > 1) {
                myRelayList.addAll(computeRelayListToBroadcast(event))
            }
        }
        return myRelayList
    }

    /**
     * [template] with nothing in it that points at the account, to be signed by a throwaway key
     * ([AnonymousPosts]). A poll's answers are read from [pollRelays], where new accounts start.
     */
    fun <T : Event> anonymous(
        template: EventTemplate<T>,
        pollRelays: Set<NormalizedRelayUrl> = DefaultNIP65RelaySet,
    ): EventTemplate<T> =
        AnonymousPosts(
            cache = cache,
            me = source.userProfile().pubkeyHex,
            ourRelays = source.outboxRelays() + source.notificationRelays() + source.broadcastRelays(),
            pollRelays = pollRelays,
        ).scrub(template)

    companion object {
        /** More tagged people than this and an event is a list (a kind:3 tags every follow), not addressed to them. */
        const val MAX_ADDRESSED_PEOPLE = 50

        /** Whom [event] is addressed to: its author and the people it tags, unless it is a list of them. */
        fun addressedPeople(event: Event): List<HexKey> = if (isListOfPeople(event)) listOf(event.pubKey) else listOf(event.pubKey) + event.taggedUserIds()

        /**
         * Whether the people [event] tags are what it lists, rather than whom it is for. Following,
         * muting or badging someone is not writing to them, so such an event stays in its author's
         * outbox, however short the list is: a mute list of one must not land in that one's inbox.
         */
        fun isListOfPeople(event: Event): Boolean = isListKind(event.kind) || event.tags.count { it.size > 1 && (it[0] == "p" || it[0] == "P") } > MAX_ADDRESSED_PEOPLE

        /**
         * - NIP-02's follow list (3), and every other replaceable kind: NIP-51's standard lists (10000 mute,
         *   10001 pin, 10017 and 10101 authors, 10020 media follows…), NIP-85's providers (10040) and the rest
         *   of that range are the author's own state; none is a message to someone.
         * - Of the addressable kinds only the sets. An article, a calendar event or an audio room tags the
         *   people it mentions or invites, so those are addressed.
         */
        private fun isListKind(kind: Int): Boolean = kind.isReplaceable() || kind in SET_KINDS

        private val SET_KINDS =
            setOf(
                // NIP-51 sets: 30000 follow, 30001 the old bookmarks, 30002 relay, 30003 bookmark, 30004-30006 curation, 30007 kind mutes, 30015 interest.
                FollowSetEvent.KIND,
                OldBookmarkListEvent.KIND,
                RelaySetEvent.KIND,
                BookmarkSetEvent.KIND,
                ArticleCurationSetEvent.KIND,
                VideoCurationSetEvent.KIND,
                PictureCurationSetEvent.KIND,
                KindMuteSetEvent.KIND,
                InterestSetEvent.KIND,
                // 30029 mute sets, 30063 releases, 30267 app curation, 39089 and 39092 starter packs.
                MuteSetEvent.KIND,
                ReleaseArtifactSetEvent.KIND,
                AppCurationSetEvent.KIND,
                StarterPackEvent.KIND,
                MediaStarterPackEvent.KIND,
                // NIP-58's accepted badges (30008), NIP-30's emoji packs (30030).
                AcceptedBadgeSetEvent.KIND,
                EmojiPackEvent.KIND,
                // NIP-85: 30382 is a score or a private note about a person, 30392 a computed list of people.
                UserAssertionEvent.KIND,
                UserTrustedListEvent.KIND,
                // NIP-29: 39001, 39002 and 39004 are a group's admins, members and participants, kept by its relay.
                GroupAdminsEvent.KIND,
                GroupMembersEvent.KIND,
                GroupParticipantsEvent.KIND,
            )
    }
}
