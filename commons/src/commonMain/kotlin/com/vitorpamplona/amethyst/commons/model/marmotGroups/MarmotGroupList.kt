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
package com.vitorpamplona.amethyst.commons.model.marmotGroups

import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.marmot.foundation.appEvents.MarmotAppEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent
import com.vitorpamplona.quartz.utils.cache.LargeCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onStart
import kotlin.coroutines.CoroutineContext

/** The longest predecessor-to-successor chain [MarmotGroupList.headOf] walks. */
private const val MAX_LINEAGE = 16

/**
 * Tracks all Marmot MLS group chatrooms for an account.
 * Follows the same pattern as [com.vitorpamplona.amethyst.commons.model.privateChats.ChatroomList].
 */
class MarmotGroupList(
    val ownerPubKey: HexKey,
) {
    var rooms = LargeCache<HexKey, MarmotGroupChatroom>()
        private set

    private val noteToGroupIndex = LargeCache<HexKey, HexKey>()

    // Group + message id, for every message a group admin removed (kind 4891). A removal can
    // decrypt before its target: a catch-up returns newest first, and both sit in one epoch.
    // Unlike a kind-5 there is no LocalCache deletion index behind it, so without this record a
    // target arriving second would be added and stay, restarts included. Keyed by both, so an
    // admin of one group can neither remove a message of another nor overwrite its record.
    private val adminRemovedIds = LargeCache<String, Boolean>()

    // Group + report id, for every report a group admin dismissed (kind 1985), for the same
    // reason: the dismissal can decrypt before the report it names.
    private val dismissedReportIds = LargeCache<String, Boolean>()

    private fun moderationKey(
        nostrGroupId: HexKey,
        id: HexKey,
    ) = nostrGroupId + id

    private val _groupListChanges = MutableSharedFlow<HexKey>(0, 20, BufferOverflow.DROP_OLDEST)
    val groupListChanges = _groupListChanges

    /**
     * Groups that are never chats: the account's Marmot device group. They get no room, so no list,
     * feed, unread count or notification ever reaches them; a caller that asks still gets a detached
     * room it can write to harmlessly.
     */
    var isHidden: (HexKey) -> Boolean = { false }

    // Predecessor → successor, for every ReInit this device followed (`protocol-core/reinit.md`).
    private val successors = LargeCache<HexKey, HexKey>()

    /** The group [nostrGroupId] was reinitialized into, if this device follows it. */
    fun successorOf(nostrGroupId: HexKey): HexKey? = successors.get(nostrGroupId)

    /**
     * The rooms a chat list shows: every group but one a ReInit moved on, whose successor carries
     * its messages and stands for it ([linkSuccessor]).
     */
    fun listedRooms(): List<MarmotGroupChatroom> {
        val listed = ArrayList<MarmotGroupChatroom>()
        rooms.forEach { key, chatroom -> if (successors.get(key) == null) listed.add(chatroom) }
        return listed
    }

    /** The newest group of [nostrGroupId]'s lineage: itself unless a ReInit moved it on. */
    fun headOf(nostrGroupId: HexKey): HexKey {
        var current = nostrGroupId
        // Bounded: a lineage is a chain, and a loop in a stored one must not hang the UI.
        repeat(MAX_LINEAGE) { current = successors.get(current) ?: return current }
        return current
    }

    /**
     * [headOf] as it changes: follows the successor of each group down the lineage, so a screen
     * opened on [nostrGroupId] moves on with every ReInit, not only the first.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun headFlowOf(nostrGroupId: HexKey): Flow<HexKey> = headFlowOf(nostrGroupId, 0).distinctUntilChanged()

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun headFlowOf(
        nostrGroupId: HexKey,
        depth: Int,
    ): Flow<HexKey> {
        // Bounded like [headOf]: a loop in a stored lineage must not recurse forever.
        if (depth >= MAX_LINEAGE) return flowOf(nostrGroupId)
        return getOrCreateGroup(nostrGroupId).successorGroupId.flatMapLatest { next ->
            if (next == null) flowOf(nostrGroupId) else headFlowOf(next, depth + 1)
        }
    }

    /**
     * Joins [predecessor] and the [successor] a ReInit moved it to into one conversation: the
     * successor's room carries the predecessor's messages (and any that still arrive there), keeps
     * its Known state, and takes its place in the list. Whether anything changed.
     */
    fun linkSuccessor(
        predecessor: HexKey,
        successor: HexKey,
    ): Boolean {
        if (predecessor == successor || isHidden(predecessor) || isHidden(successor)) return false
        if (successors.get(predecessor) == successor) return false
        successors.put(predecessor, successor)
        val old = getOrCreateGroup(predecessor)
        val new = getOrCreateGroup(successor)
        old.successorGroupId.value = successor
        new.predecessorGroupId.value = predecessor
        if (old.ownerSentMessage) new.ownerSentMessage = true
        val head = getOrCreateGroup(headOf(successor))
        old.messages.forEach { carry(head, it) }
        _groupListChanges.tryEmit(predecessor)
        _groupListChanges.tryEmit(successor)
        return true
    }

    private fun carry(
        head: MarmotGroupChatroom,
        msg: Note,
    ) {
        if (head.addMessageSync(msg) && msg.author?.pubkeyHex == ownerPubKey) head.ownerSentMessage = true
    }

    fun getOrCreateGroup(nostrGroupId: HexKey): MarmotGroupChatroom =
        if (isHidden(nostrGroupId)) {
            MarmotGroupChatroom(nostrGroupId)
        } else {
            rooms.getOrCreate(nostrGroupId) { MarmotGroupChatroom(nostrGroupId) }
        }

    /**
     * Every group, newest activity first, split into Known and New Requests
     * ([MarmotGroupChatroom.isKnown]), recomputed on every group change and every change of
     * [follows]. A reply flips [MarmotGroupChatroom.ownerSentMessage] without changing which
     * rooms exist, so a screen that cached the split on the room list never moved the group out
     * of New Requests. [extraGroupIds] adds groups the MLS state holds but no message reached yet,
     * except hidden ones ([isHidden]: the device group). Computed on [context], off the main thread,
     * and a burst of messages costs one recomputation.
     */
    fun knownSplit(
        follows: Flow<Set<HexKey>>,
        extraGroupIds: () -> Collection<HexKey> = { emptyList() },
        context: CoroutineContext = Dispatchers.Default,
    ): Flow<MarmotGroupSplit> =
        combine(groupListChanges.onStart { emit("") }.conflate(), follows) { _, following ->
            val groups = ArrayList<Pair<HexKey, MarmotGroupChatroom>>()
            val listed = HashSet<HexKey>()
            rooms.forEach { key, chatroom ->
                // A group a ReInit moved on is listed as its successor, which carries its messages.
                listed.add(key)
                if (successors.get(key) == null) groups.add(key to chatroom)
            }
            extraGroupIds().forEach { id -> if (!isHidden(id) && successors.get(id) == null && listed.add(id)) groups.add(id to getOrCreateGroup(id)) }
            groups.sortByDescending { it.second.newestMessage?.createdAt() ?: 0L }
            val (known, requests) = groups.partition { it.second.isKnown(following) }
            MarmotGroupSplit(known, requests)
        }.conflate().flowOn(context)

    fun addMessage(
        nostrGroupId: HexKey,
        msg: Note,
    ) {
        if (isHidden(nostrGroupId)) return
        if (!isDisplayableFeedMessage(msg)) return
        // An admin deletion applies to chat messages only (`features/content-moderation.md`). One
        // whose removal came first lands as its "message deleted" row, as if removed after it.
        if (msg.event?.kind == ChatEvent.KIND && isAdminRemoved(nostrGroupId, msg.idHex)) {
            leaveDeletedPlaceholders(nostrGroupId, listOf(msg))
            return
        }
        val chatroom = getOrCreateGroup(nostrGroupId)
        if (chatroom.addMessageSync(msg)) {
            noteToGroupIndex.getOrCreate(msg.idHex) { nostrGroupId }
            if (msg.author?.pubkeyHex == ownerPubKey) {
                chatroom.ownerSentMessage = true
            }
            // A message of a group a ReInit moved on (one still in flight, or history read back at
            // start) is part of the successor's conversation too.
            if (successors.get(nostrGroupId) != null) {
                val head = headOf(nostrGroupId)
                carry(getOrCreateGroup(head), msg)
                _groupListChanges.tryEmit(head)
            }
            _groupListChanges.tryEmit(nostrGroupId)
        }
    }

    fun groupIdForNote(noteId: HexKey): HexKey? = noteToGroupIndex.get(noteId)

    /**
     * The messages of [nostrGroupId] that [deletion] (a kind:5 inner event) takes down: the ones
     * this group shows and its sender wrote. Read before the deletion is applied, while they are
     * still here; hand the result to [leaveDeletedPlaceholders] afterwards.
     */
    fun messagesDeletedBy(
        nostrGroupId: HexKey,
        deletion: Event,
    ): List<Note> {
        if (deletion.kind != DELETION_KIND) return emptyList()
        val room = rooms.get(nostrGroupId) ?: return emptyList()
        val targets = deletion.tags.mapNotNullTo(HashSet()) { if (it.size > 1 && it[0] == "e") it[1] else null }
        if (targets.isEmpty()) return emptyList()
        return room.messages.filter { it.idHex in targets && it.author?.pubkeyHex == deletion.pubKey && it.event != null }
    }

    /**
     * Puts a [MarmotDeletedMessageNote] where each of [deleted] stood, once the deletion took it
     * out of [nostrGroupId]. One that is still there (the cache refused the deletion) is left alone.
     */
    fun leaveDeletedPlaceholders(
        nostrGroupId: HexKey,
        deleted: List<Note>,
    ) {
        if (deleted.isEmpty()) return
        val room = getOrCreateGroup(nostrGroupId)
        var changed = false
        deleted.forEach { gone ->
            if (gone in room.messages) return@forEach
            // Once per message: a removal replayed after a restart, or a message delivered twice.
            val placeholderId = MarmotDeletedMessageNote.idFor(gone.idHex)
            if (room.hasMessageWithId(placeholderId)) return@forEach
            val createdAt = gone.event?.createdAt ?: gone.createdAt() ?: return@forEach
            if (room.addMessageSync(MarmotDeletedMessageNote(gone.idHex, gone.author, createdAt))) changed = true
        }
        if (changed) _groupListChanges.tryEmit(nostrGroupId)
    }

    /** True when [note] is one of [nostrGroupId]'s messages. */
    fun isInGroup(
        nostrGroupId: HexKey,
        note: Note,
    ): Boolean {
        val room = rooms.get(nostrGroupId) ?: return false
        return note.inGatherers?.any { it === room } == true
    }

    /**
     * Mark a group as "known" by the local user — used right after the user
     * creates a group, so the creator doesn't appear under "New Requests"
     * until they post their first message.
     */
    fun markAsKnown(nostrGroupId: HexKey) {
        val chatroom = getOrCreateGroup(nostrGroupId)
        if (!chatroom.ownerSentMessage) {
            chatroom.ownerSentMessage = true
            _groupListChanges.tryEmit(nostrGroupId)
        }
    }

    /**
     * Notify subscribers that a group's state has changed (e.g., the invitee
     * just joined via a Welcome and metadata was synced into the chatroom).
     * Used when no message addition occurs but the list UI should refresh.
     */
    fun notifyGroupChanged(nostrGroupId: HexKey) {
        _groupListChanges.tryEmit(nostrGroupId)
    }

    /**
     * Whether the local user has ever sent a message in this group (or
     * explicitly created it). Mirrors `ChatroomList.hasSentMessagesTo` for
     * private DMs.
     */
    fun hasSentMessagesTo(nostrGroupId: HexKey): Boolean = rooms.get(nostrGroupId)?.ownerSentMessage == true

    fun removeMessage(
        nostrGroupId: HexKey,
        msg: Note,
    ) {
        val chatroom = getOrCreateGroup(nostrGroupId)
        if (chatroom.removeMessageSync(msg)) {
            _groupListChanges.tryEmit(nostrGroupId)
        }
        // The successor's conversation carried it too.
        if (successors.get(nostrGroupId) != null) {
            val head = headOf(nostrGroupId)
            if (getOrCreateGroup(head).removeMessageSync(msg)) _groupListChanges.tryEmit(head)
        }
    }

    /**
     * Applies an admin removal of [targetId] in [nostrGroupId]: puts a "message deleted" row where
     * [target] stood if it is one of this group's messages, as White Noise shows an admin's
     * deletion, and keeps the removal so the message lands as that row if it arrives later.
     */
    fun applyAdminRemoval(
        nostrGroupId: HexKey,
        targetId: HexKey,
        target: Note?,
    ) {
        adminRemovedIds.put(moderationKey(nostrGroupId, targetId), true)
        if (target != null && target.event?.kind == ChatEvent.KIND && isInGroup(nostrGroupId, target)) {
            removeMessage(nostrGroupId, target)
            leaveDeletedPlaceholders(nostrGroupId, listOf(target))
        }
    }

    /**
     * Records that an admin of [nostrGroupId] dismissed the report [reportId]. Kept because a
     * dismissal can arrive before its report, which must then stay dismissed when it lands.
     */
    fun applyReportDismissal(
        nostrGroupId: HexKey,
        reportId: HexKey,
    ) {
        dismissedReportIds.put(moderationKey(nostrGroupId, reportId), true)
    }

    /** True when an admin of [nostrGroupId] dismissed the report [reportId]. */
    fun isReportDismissed(
        nostrGroupId: HexKey,
        reportId: HexKey,
    ): Boolean = dismissedReportIds.get(moderationKey(nostrGroupId, reportId)) == true

    /** True when an admin of [nostrGroupId] removed the message [noteId]. */
    fun isAdminRemoved(
        nostrGroupId: HexKey,
        noteId: HexKey,
    ): Boolean = adminRemovedIds.get(moderationKey(nostrGroupId, noteId)) == true

    /**
     * Drop a group from the in-memory list. Also clears the chatroom's own
     * message set and the note→group index: LocalCache holds notes weakly, so
     * once these strong references go away the decrypted inner messages
     * become eligible for GC and stop appearing in the Notification feed.
     */
    fun removeGroup(nostrGroupId: HexKey) {
        val chatroom = rooms.remove(nostrGroupId)
        chatroom?.clearAllMessagesSync()?.forEach { noteToGroupIndex.remove(it.idHex) }
        forgetModeration(adminRemovedIds, nostrGroupId)
        forgetModeration(dismissedReportIds, nostrGroupId)
        _groupListChanges.tryEmit(nostrGroupId)
    }

    private fun forgetModeration(
        records: LargeCache<String, Boolean>,
        nostrGroupId: HexKey,
    ) {
        val keys = mutableListOf<String>()
        records.forEach { key, _ -> if (key.startsWith(nostrGroupId)) keys.add(key) }
        keys.forEach { records.remove(it) }
    }

    fun allGroupIds(): List<HexKey> {
        val result = mutableListOf<HexKey>()
        rooms.forEach { key, _ -> result.add(key) }
        return result
    }

    /**
     * True if this inner event should appear as its own row in the group chat
     * feed: Marmot's timeline rule ([MarmotAppEvent.isTimelineRow]), which hides
     * the kinds that change or annotate another message (reactions, deletions,
     * edits, votes, ...) and shows a kind:1210 system row only when this client
     * derived it. Hidden kinds are still consumed into LocalCache, where they
     * drive the target note's reaction row, edit overlay and tally.
     *
     * The check has to live here rather than at ingest because rows reach the
     * feed by two routes — live decryption and the restart re-read of the
     * local log — and the log holds received payloads too.
     */
    private fun isDisplayableFeedMessage(msg: Note): Boolean {
        // Every path here indexes the decrypted inner event onto its note first, so a note
        // without one can't be classified and would only render as a "can't be found" row.
        val event = msg.event ?: return false
        return MarmotAppEvent.isTimelineRow(event.kind, event.pubKey, ownerPubKey)
    }
}

private const val DELETION_KIND = 5

/**
 * The room that stands for this note's Marmot chat in [groups]: the newest group of the lineage of
 * the group it was sent in ([MarmotGroupList.headOf]). A message a ReInit carried to a successor
 * keeps its predecessor as its first gatherer, so a chat row, its read marker, pin and settings
 * menu built on that gatherer would act on a group the list no longer shows. Null outside every
 * Marmot group. Prefers a gatherer of [groups] itself over another account's room.
 */
fun Note.marmotChatroomIn(groups: MarmotGroupList): MarmotGroupChatroom? {
    val sentIn = marmotSentIn(groups) ?: return null
    return groups.headRoomOf(sentIn, groups.headOf(sentIn.nostrGroupId))
}

/**
 * The room of the Marmot group this note was sent in, before any ReInit: a screen that stays on
 * it watches [MarmotGroupList.headFlowOf] its id, so a ReInit while the row is shown moves it on.
 * Prefers a gatherer of [groups] itself over another account's room.
 */
fun Note.marmotSentIn(groups: MarmotGroupList): MarmotGroupChatroom? {
    val gatherers = inGatherers ?: return null
    return gatherers.firstNotNullOfOrNull { gatherer -> (gatherer as? MarmotGroupChatroom)?.takeIf { groups.rooms.get(it.nostrGroupId) === it } }
        ?: gatherers.firstNotNullOfOrNull { it as? MarmotGroupChatroom }
}

/** The room that stands for [sentIn]'s chat once its lineage reaches [head]. */
fun MarmotGroupList.headRoomOf(
    sentIn: MarmotGroupChatroom,
    head: HexKey,
): MarmotGroupChatroom = if (head == sentIn.nostrGroupId) sentIn else getOrCreateGroup(head)

/** [MarmotGroupList.knownSplit]: the groups under Known and under New Requests, newest first. */
data class MarmotGroupSplit(
    val known: List<Pair<HexKey, MarmotGroupChatroom>>,
    val requests: List<Pair<HexKey, MarmotGroupChatroom>>,
)
