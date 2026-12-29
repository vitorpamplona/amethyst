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
package com.vitorpamplona.amethyst.commons.model.cordnGroups

import androidx.compose.runtime.Stable
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.NotesGatherer
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.cordn.appEncryptedMedia.CordnMediaAttachment
import com.vitorpamplona.cordn.groups.CordnCredential
import com.vitorpamplona.cordn.spec01GroupMetadata.CordnGroupMetadata
import com.vitorpamplona.cordn.spec02Envelopes.CordnAnnotationIndex
import com.vitorpamplona.cordn.spec02Envelopes.CordnCalendar
import com.vitorpamplona.cordn.spec02Envelopes.CordnCustomEmoji
import com.vitorpamplona.cordn.spec02Envelopes.CordnDeliveredMessage
import com.vitorpamplona.cordn.spec02Envelopes.CordnMessageKinds
import com.vitorpamplona.cordn.spec02Envelopes.CordnStreamRows
import com.vitorpamplona.mls.group.MlsGroup
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.concurrent.Volatile

/**
 * One cordn group, as a screen sees it.
 *
 * ## Keyed by envelope id, never by cursor
 *
 * `spec/02.md` §7 is explicit that the envelope id is the message identity and
 * the cursor is a delivery primitive. They are easy to confuse because both are
 * unique within a group and both arrive together, and confusing them is not a
 * cosmetic bug: a cursor is coordinator-local, so the same message re-delivered
 * after a re-sync carries a different one. Keying on it would duplicate every
 * message the client ever re-fetches, and dedupe would silently stop working
 * exactly when a group is recovering.
 *
 * ## Ordered by the cursor, not by the sender's clock
 *
 * `created_at` is a claim the sender makes about their own device. Sorting on
 * it is the classic Nostr failure: one wrong clock scatters that member's
 * messages through the room, and a sender who wants to can pin a message to
 * the top of the history permanently by backdating it. The cursor has neither
 * problem — the coordinator assigns it, so it is the one order every member
 * already agrees on, and no sender can choose their own.
 *
 * This does trust the coordinator to order the stream, which it is trusted for
 * anyway: `spec/00.md` §4 makes it the sole authority for a group's stream. It
 * is **not** trusted for content, and is not being trusted for any more here —
 * MLS authenticates what a message says and who sent it, the coordinator says
 * only when it arrived. `created_at` is still shown; it is just not what the
 * list is built from.
 *
 * ## Not a Marmot room with the names changed
 *
 * `MarmotGroupChatroom` holds `Note`s, carries Marmot's GroupContext state
 * (lifecycle, outbound gates, legacy-profile flags, encrypted-media policy) and
 * is fed from `LocalCache`. None of that exists here: cordn has no lifecycle
 * extension, no outbound gate, no profile split, and its messages arrive as
 * envelopes from a coordinator rather than events from a relay. The two look
 * alike only in that both are group chats — see §3.1 of
 * `amethyst/plans/2026-09-19-cordn-ui.md`, which the isolation guards enforce.
 */
@Stable
class CordnGroupChatroom(
    val gid: String,
    val coordinatorPubKey: HexKey,
    /** Whose room this is, so [unreadCount] can tell news from an echo. */
    val accountPubKey: HexKey = "",
    /**
     * Told when [newest] becomes a different message, and only then.
     *
     * The inbox sorts rooms on this room's newest message, so it has to rebuild
     * when that changes -- and the change can come from anywhere: a delivery
     * filed through [CordnGroupList], an optimistic send that calls [add] on
     * this room directly, or a restore. Hanging the signal off
     * `CordnGroupList.add` caught only the first of those, which left the
     * commonest case -- you send a message -- not re-sorting at all.
     *
     * Not called for a reaction, an edit or a re-delivered echo: those leave the
     * newest message as it was, and rebuilding the whole inbox for one would be
     * a rebuild per annotation for no visible change.
     */
    private val onNewestChanged: () -> Unit = {},
) : NotesGatherer {
    /**
     * Guards [byId] and every derived flow it feeds. A catch-up files its messages in batches
     * ([com.vitorpamplona.amethyst.commons.model.cordn.CordnDeliveryBatcher]) and the last batch
     * lands after the group's lock in cordn-kmp is released, so the room cannot lean on the caller
     * to serialize its writes.
     */
    private val lock = KmpLock()
    private val byId = LinkedHashMap<HexKey, CordnDeliveredMessage>()

    private val _messages = MutableStateFlow<List<CordnDeliveredMessage>>(emptyList())

    /** Renderable messages, oldest first, annotations already removed. */
    val messages: StateFlow<List<CordnDeliveredMessage>> = _messages.asStateFlow()

    private val _annotations = MutableStateFlow(CordnAnnotationIndex.of(emptyList()))

    /** Reactions, edits, deletions and pins folded onto their targets. */
    val annotations: StateFlow<CordnAnnotationIndex> = _annotations.asStateFlow()

    private val _calendar = MutableStateFlow(CordnCalendar.fold(emptyList()))

    /** Each group-encrypted custom-emoji picture, by the first reaction that carried it. Rebuilt in [recompute]. */
    @Volatile
    private var reactionMediaCarriers: Map<CordnMediaAttachment, CordnDeliveredMessage> = emptyMap()

    /**
     * The first reaction in the room whose `emoji-media` tag carried [media]: its epoch's key opens
     * the picture. Built once per update, not searched per row: a chip asking for every picture of
     * every visible card made a history load quadratic.
     */
    fun reactionCarrierOf(media: CordnMediaAttachment): CordnDeliveredMessage? = reactionMediaCarriers[media]

    /**
     * The group's calendar, folded (`calendar-events.md` §5-§7): who answered each event's
     * current revision, in [CordnCalendar.Fold.attendees]. A calendar card reads its RSVPs here.
     */
    val calendar: StateFlow<CordnCalendar.Fold> = _calendar.asStateFlow()

    private val _name = MutableStateFlow<String?>(null)
    private val _description = MutableStateFlow<String?>(null)
    private val _adminPubkeys = MutableStateFlow<List<HexKey>>(emptyList())
    private val _members = MutableStateFlow<List<HexKey>>(emptyList())
    private val _epoch = MutableStateFlow(0L)

    val name: StateFlow<String?> = _name.asStateFlow()
    val description: StateFlow<String?> = _description.asStateFlow()

    private val _icon = MutableStateFlow<String?>(null)

    /** The group's emoji or short glyph (`spec/01.md` metadata `icon`), null when it has none. */
    val icon: StateFlow<String?> = _icon.asStateFlow()

    private val _imageUrl = MutableStateFlow<String?>(null)

    /**
     * The group's advisory image URL (metadata `image_url`), null when it has none. Shown only
     * through the app's ordinary image loading, so it obeys the same picture setting and network
     * rules as any profile picture.
     */
    val imageUrl: StateFlow<String?> = _imageUrl.asStateFlow()

    /** Admins, or empty for egalitarian (`spec/01.md` §5.3): then any member administers, and may name admins. */
    val adminPubkeys: StateFlow<List<HexKey>> = _adminPubkeys.asStateFlow()

    /** Member account pubkeys, from each leaf's cordn credential (`spec/01.md`). */
    val members: StateFlow<List<HexKey>> = _members.asStateFlow()
    val epoch: StateFlow<Long> = _epoch.asStateFlow()

    private val _systemEvents = MutableStateFlow<List<CordnSystemEvent>>(emptyList())

    /**
     * Membership and name changes seen while the app runs, oldest first, for the timeline's
     * system rows. Each is the difference between two [refreshFrom] reads; the first read of a
     * room records nothing, since there is nothing to compare it with.
     */
    val systemEvents: StateFlow<List<CordnSystemEvent>> = _systemEvents.asStateFlow()

    /**
     * Re-reads the room's group state off [group].
     *
     * Everything above is derived, never stored: the group's name, its admins
     * and its membership live in MLS state — the metadata extension
     * (`spec/01.md`) and the ratchet tree — and the only honest way to show
     * them is to read them back out after every change. A Commit can rename a
     * group or remove a member, so a cached copy is a copy that goes stale in
     * exactly the cases that matter.
     *
     * Deliberately not `MlsGroup.memberIdentityHex`: that hex-encodes the
     * credential bytes, and a cordn credential already IS hex, so it would
     * report 128 characters of hex-of-hex. [CordnCredential.memberIdentities]
     * is the cordn-aware reader.
     *
     * Metadata this build cannot decode (a version it does not know, a member's faulty client) is
     * not an error here, or one such group would stop every group of its coordinator from syncing:
     * the room keeps the name it has, and no admins, which is how `CordnGroupPolicy` reads it.
     *
     * [committer] is who made the change being read (see [CordnSystemEvent.by]). Returns the
     * system events this read recorded, for the runtime to keep on disk.
     */
    fun refreshFrom(
        group: MlsGroup,
        atCursor: Long? = null,
        committer: HexKey? = null,
    ): List<CordnSystemEvent> {
        var readable = true
        val metadata =
            try {
                CordnGroupMetadata.fromExtensions(group.extensions)
            } catch (e: Exception) {
                Log.w(TAG, "the metadata of $gid cannot be read", e)
                readable = false
                null
            }
        // Leaf order, which is stable across reads, so a member list does not
        // reshuffle itself under the user on an unrelated delivery.
        val members = CordnCredential.memberIdentities(group).toList()

        // Compared and published under the lock: the sync loop and a call of ours (invite, remove,
        // rename) refresh concurrently, and two reads of one change both diffing against the old
        // members recorded "X is now in the group" twice.
        return lock.withLock {
            var recorded = emptyList<CordnSystemEvent>()
            if (refreshed) {
                // A change with no cursor of its own (our own invite, removal or rename, made
                // through a call rather than read off the stream) is the newest thing in the room.
                val cursor = atCursor ?: ((byId.values.maxOfOrNull { it.cursor } ?: 0L) + 1)
                val events =
                    CordnSystemEvent.between(
                        before = CordnSystemEvent.Snapshot(_name.value, _members.value, _adminPubkeys.value),
                        after = CordnSystemEvent.Snapshot(metadata?.name, members, if (readable) metadata?.adminPubkeys.orEmpty() else null),
                        cursor = cursor,
                        by = committer,
                    )
                if (events.isNotEmpty()) {
                    _systemEvents.update { it + events }
                    recorded = events
                }
            }

            refreshed = true
            if (readable) {
                _name.value = metadata?.name
                _description.value = metadata?.description
                _icon.value = metadata?.icon?.trim()?.ifEmpty { null }
                _imageUrl.value = metadata?.imageUrl?.trim()?.ifEmpty { null }
            }
            _adminPubkeys.value = metadata?.adminPubkeys.orEmpty()
            _members.value = members
            _epoch.value = group.epoch
            recorded
        }
    }

    @Volatile
    private var refreshed = false

    /**
     * Puts back the system rows kept on disk from earlier runs. Merged with the rows this run
     * already recorded, once each, in cursor order (stable, so rows of one Commit keep theirs).
     */
    fun restoreSystemEvents(saved: List<CordnSystemEvent>) {
        if (saved.isEmpty()) return
        _systemEvents.update { (saved + it).distinct().sortedBy { e -> e.cursor } }
    }

    /**
     * Whether [refreshFrom] would read anything new off [group]: it never ran, or [group] moved
     * epochs since. Everything it reads (the metadata extension, the ratchet tree) changes only in a
     * Commit, and every Commit advances the epoch, so an application message at the same epoch
     * needs no re-read.
     */
    fun isStale(group: MlsGroup): Boolean = !refreshed || group.epoch != _epoch.value

    /** Whether [refreshFrom] has read a group into this room yet. Until then it records no rows. */
    val hasRead: Boolean get() = refreshed

    /**
     * The newest message, for an inbox row.
     *
     * Annotations are excluded, so a room whose last traffic was a reaction
     * still previews the message that was reacted to rather than a "+" nobody
     * can read.
     */
    private val _newest = MutableStateFlow<CordnDeliveredMessage?>(null)
    val newest: StateFlow<CordnDeliveredMessage?> = _newest.asStateFlow()

    /** Text typed here and not sent. Restored from the store when the room opens. */
    val draft = MutableStateFlow("")

    /**
     * Whether [restoreState] has run. The stored draft is read once per run: after that the
     * in-memory [draft] is newer than the file (it is only written when a room is left), so a
     * second read could only bring back text that was since sent or deleted.
     */
    private var draftRestored = false

    private val _historyLoaded = MutableStateFlow(false)

    /**
     * Whether the stored conversation has been read into this room
     * (`CordnRuntime.restoreRoomState`). Until it has, an empty room is a room still loading,
     * not one where nothing was said, and the screen must not say "No messages yet".
     */
    val historyLoaded: StateFlow<Boolean> = _historyLoaded.asStateFlow()

    /** Called once the stored history is in (or could not be read). See [historyLoaded]. */
    fun markHistoryLoaded() {
        _historyLoaded.value = true
    }

    private val _lastReadCursor = MutableStateFlow(0L)

    /** The newest cursor this account has seen. See [unreadCount]. */
    val lastReadCursor: StateFlow<Long> = _lastReadCursor.asStateFlow()

    private val _unreadCount = MutableStateFlow(0)

    /**
     * How many messages have arrived past [lastReadCursor].
     *
     * Counted on the cursor rather than on `created_at` for the reason the
     * room is ordered on it: a sender's clock is a claim, and one wrong clock
     * would otherwise make a room permanently unread or silently swallow new
     * messages. Annotations are excluded — a reaction to something already
     * read is not an unread message — and so is this account's own traffic,
     * because arriving back as an echo does not make it news.
     */
    val unreadCount: StateFlow<Int> = _unreadCount.asStateFlow()

    /** Marks everything currently in the room as read. */
    fun markRead() =
        lock.withLock {
            _lastReadCursor.value = maxOf(_lastReadCursor.value, byId.values.maxOfOrNull { it.cursor } ?: 0L)
            recountUnread()
        }

    /**
     * Seeds the inbox's preview line without loading the conversation.
     *
     * The inbox needs a last message for every room before any room is opened,
     * and reading every group's whole history at login to get one would be
     * paying for the rooms nobody visits. The store keeps a one-entry summary
     * for exactly this.
     *
     * Ignored once the room holds anything, so a summary read cannot overwrite
     * a newer message that live delivery already put here.
     */
    fun restorePreview(newest: CordnDeliveredMessage) =
        lock.withLock {
            // The summary is the newest entry the store appended, which can be a
            // reaction or a poll vote: never a row, so never the preview either.
            // So can an unknown kind with nothing to show (CordnStreamRows.isNeverARow).
            if (byId.isEmpty() && !CordnStreamRows.isNeverARow(newest.envelope)) setNewest(newest)
        }

    /**
     * Restores what the store remembered for this room.
     *
     * The stored draft is taken only the first time, and never over text already typed: the
     * room can be opened, and typed into, before the restore that opening starts has finished,
     * and writing the stored (usually empty) draft then wiped what the user had just typed.
     */
    fun restoreState(
        draft: String,
        lastReadCursor: Long,
    ) = lock.withLock {
        if (!draftRestored) {
            draftRestored = true
            if (this.draft.value.isEmpty()) this.draft.value = draft
        }
        _lastReadCursor.value = lastReadCursor
        recountUnread()
    }

    private fun recountUnread() {
        val read = _lastReadCursor.value
        _unreadCount.value =
            byId.values.count { message ->
                message.cursor > read &&
                    message.envelope.pubKey != accountPubKey &&
                    message.envelope.kind in CONVERSATIONAL_KINDS
            }
    }

    /**
     * Adds [delivered], returning false when this room already had it.
     *
     * Idempotent because a re-sync re-delivers: `catch_up` after a restart
     * walks the stream from a persisted cursor and hands back messages the
     * room may already hold.
     */
    fun add(delivered: CordnDeliveredMessage): Boolean =
        lock.withLock {
            if (byId.containsKey(delivered.envelope.id)) return@withLock false
            byId[delivered.envelope.id] = delivered
            recompute()
            true
        }

    /**
     * Adds several, recomputing once. Returns how many were new.
     *
     * The way to file more than one: [recompute] rebuilds the annotation index and re-sorts the
     * whole room, so filing a catch-up one [add] at a time cost O(N^2 log N).
     */
    fun addAll(delivered: Collection<CordnDeliveredMessage>): Int =
        lock.withLock {
            val added = delivered.count { byId.putIfAbsentCompat(it.envelope.id, it) }
            if (added > 0) recompute()
            added
        }

    /** Every message this room holds, annotations included. For the fold. */
    fun all(): List<CordnDeliveredMessage> = lock.withLock { byId.values.toList() }

    /** Rebuilds every derived flow from [byId]. Under [lock]. */
    private fun recompute() {
        recountUnread()

        val everything = byId.values.toList()
        val index = CordnAnnotationIndex.of(everything)
        // Before the index is published, so a row redrawn for it finds its carriers.
        reactionMediaCarriers = reactionMediaCarriersOf(everything)
        _annotations.value = index
        _calendar.value = CordnCalendar.fold(everything)

        // Not only annotations: poll votes and RSVPs are their poll's and
        // event's aggregate, and a calendar revision replaces the one before
        // it in place (CordnAnnotationIndex.isHidden). A call's revisions, and
        // any other addressable kind's, collapse the same way, and a kind this
        // client does not draw with nothing to show is no row at all
        // (CordnStreamRows): each used to be an empty bubble, and the last one
        // the room's preview.
        val alsoHidden = CordnStreamRows.hidden(everything)
        val visible =
            everything
                .filterNot { index.isHidden(it.envelope.id) || it.envelope.id in alsoHidden }
                .sortedWith(ORDER)

        _messages.value = visible
        setNewest(visible.lastOrNull())
    }

    private fun reactionMediaCarriersOf(everything: List<CordnDeliveredMessage>): Map<CordnMediaAttachment, CordnDeliveredMessage> {
        val out = HashMap<CordnMediaAttachment, CordnDeliveredMessage>()
        everything.forEach { message ->
            if (message.envelope.kind != CordnMessageKinds.REACTION) return@forEach
            val media = CordnCustomEmoji.ofReaction(message.envelope.content, message.envelope.tags)?.media ?: return@forEach
            if (media !in out) out[media] = message
        }
        return out
    }

    /**
     * Publishes a new preview, and says so exactly once per real change.
     *
     * Keyed on the envelope id rather than the message: [recompute] runs for
     * every arrival, annotations included, and re-publishing an identical
     * newest would tell the inbox to re-sort over and over for nothing.
     */
    private fun setNewest(value: CordnDeliveredMessage?) {
        if (_newest.value?.envelope?.id == value?.envelope?.id) return

        _newest.value = value
        onNewestChanged()
    }

    private var cachedRow: Note? = null

    /**
     * The `Note` that carries this room into the unified Messages inbox.
     *
     * The inbox is a list of `Note`s and cordn messages are not Notes — they
     * are MLS envelopes, and the whole point of `spec/02.md` is that they never
     * touch a relay. So rather than fabricate a Note per message and keep two
     * copies of every conversation, one Note stands for the whole room: the
     * inbox finds the room through [Note.inGatherers] and reads the name and
     * preview from the room itself, which is the live data.
     *
     * Marmot uses the same trick, but only for a group with no messages yet
     * (`MarmotGroupChatroom.placeholderNote`). For cordn it is the permanent
     * mechanism, because there is no second representation to fall back to —
     * and that is the point: nothing here puts a cordn message into
     * `LocalCache`, where it would become searchable, notifiable, and
     * indistinguishable from an event that was actually published somewhere.
     */
    fun inboxRow(): Note =
        cachedRow ?: CordnInboxRowNote(this).also {
            it.addGatherer(this)
            cachedRow = it
        }

    /**
     * Nothing to do: the inbox row is not one of this room's messages, and
     * this room's messages are not Notes. Present because the inbox reaches a
     * room through [NotesGatherer].
     */
    override fun removeNote(note: Note) = Unit

    companion object {
        private const val TAG = "CordnGroupChatroom"

        /** Distinct per (coordinator, gid), because a `gid` alone is not unique (§4). */
        fun rowIdHex(
            coordinatorPubKey: HexKey,
            gid: String,
        ): String = "cordn-$coordinatorPubKey-$gid"

        /**
         * What counts as an unread message.
         *
         * Only what someone said. A reaction, an edit, a deletion or a pin
         * landing on something already read is not a new message, and badging
         * the room for one would train people to ignore the badge.
         */
        val CONVERSATIONAL_KINDS = setOf(CordnMessageKinds.TEXT, CordnMessageKinds.THREAD_REPLY)

        /**
         * The coordinator's order, with the sender's clock only as a tiebreak.
         *
         * See the class KDoc. The tiebreak should never fire — a coordinator
         * assigns each message its own cursor — but leaving the comparator
         * total costs nothing and keeps two clients from disagreeing if one
         * ever does.
         */
        val ORDER: Comparator<CordnDeliveredMessage> =
            compareBy<CordnDeliveredMessage> { it.cursor }.thenBy { it.envelope.createdAt }
    }
}

/** `putIfAbsent` returning whether it inserted, on every KMP target. */
private fun <K, V> MutableMap<K, V>.putIfAbsentCompat(
    key: K,
    value: V,
): Boolean {
    if (containsKey(key)) return false
    put(key, value)
    return true
}
