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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.commons.model.cordnGroups.CordnGroupChatroom
import com.vitorpamplona.cordn.appEncryptedMedia.CordnMediaAttachment
import com.vitorpamplona.cordn.appEncryptedMedia.CordnMediaTag
import com.vitorpamplona.cordn.spec02Envelopes.CordnCalendar
import com.vitorpamplona.cordn.spec02Envelopes.CordnCustomEmoji
import com.vitorpamplona.cordn.spec02Envelopes.CordnDeliveredMessage
import com.vitorpamplona.cordn.spec02Envelopes.CordnEnvelope
import com.vitorpamplona.cordn.spec02Envelopes.CordnMessageKinds
import com.vitorpamplona.cordn.spec02Envelopes.CordnMessageReferences
import com.vitorpamplona.cordn.spec02Envelopes.CordnPolls
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * How `amy cordn` prints a message, and a room read back from what this home stored of it.
 *
 * [envelopeFields] is the same on every verb that prints a message, so a script reads a `fetch`
 * and a `messages` alike. [Room] adds what the later messages did to it, folded by the app's own
 * room ([CordnGroupChatroom]): edits applied, reactions counted, votes tallied.
 */
internal object CordnMessageRows {
    /**
     * What an envelope says beyond its text: the raw `tags`, and what they mean. Only the fields
     * that apply are there: `reply_to`/`root_id`, `react_to`, `edits`, `deletes`, `pins`/`unpins`,
     * `votes_on` with `vote`, `rsvp_to` with `rsvp`, and `media`.
     */
    fun envelopeFields(envelope: CordnEnvelope): Map<String, Any?> =
        buildMap {
            val tags = envelope.tags
            put("tags", tags.map { it.toList() })
            if (!CordnMessageKinds.isAnnotation(envelope.kind)) {
                CordnMessageReferences.thread(tags)?.let {
                    put("reply_to", it.parentId)
                    put("root_id", it.rootId)
                }
            }
            CordnMessageReferences.reaction(envelope.kind, envelope.content, tags)?.let { put("react_to", it.targetId) }
            CordnMessageReferences.edit(envelope.kind, envelope.content, tags)?.let { put("edits", it.targetId) }
            CordnMessageReferences.delete(envelope.kind, tags)?.let { put("deletes", it.targetId) }
            CordnMessageReferences.pin(envelope.kind, tags)?.let { put(if (it.op == CordnMessageReferences.PinOp.ADD) "pins" else "unpins", it.targetId) }
            CordnPolls.response(envelope.kind, tags)?.let {
                put("votes_on", it.pollId)
                put("vote", it.optionIds)
            }
            CordnCalendar.rsvp(envelope.kind, tags)?.let {
                put("rsvp_to", it.eventId)
                put("rsvp", it.status.wire)
            }
            attachments(envelope).takeIf { it.isNotEmpty() }?.let { put("media", it.mapIndexed(::media)) }
        }

    /** The files on [envelope], a reaction's own picture included, in the order `media get --index` counts them. */
    fun attachments(envelope: CordnEnvelope): List<CordnMediaAttachment> = CordnMediaTag.parseAll(envelope.tags) + CordnCustomEmoji.fromTags(envelope.tags).values.mapNotNull { it.media }

    private fun media(
        index: Int,
        attachment: CordnMediaAttachment,
    ): Map<String, Any?> =
        mapOf(
            "index" to index,
            "url" to attachment.url,
            "m" to attachment.mimeType,
            "filename" to attachment.filename,
            "sha256" to attachment.plaintextHash,
            "dim" to attachment.dimensions,
            "alt" to attachment.alt,
            "duration_ms" to attachment.durationMs?.toLong(),
        ).filterValues { it != null }

    private val EMPTY_ROW = emptyMap<String, Any?>()

    /** One group as this home stored it. */
    class Room(
        val room: CordnGroupChatroom,
    ) {
        private val annotations get() = room.annotations.value

        /** The messages a chat screen shows, in the coordinator's order. Deleted ones stay, marked. */
        val messages: List<CordnDeliveredMessage> get() = room.messages.value

        /** Everything stored, reactions, edits and votes included, in the coordinator's order. */
        fun everything(): List<CordnDeliveredMessage> = room.all().sortedBy { it.cursor }

        fun find(id: String): CordnDeliveredMessage? = annotations.byId[id]

        /** The message as sent, and who sent it. */
        fun rawRow(message: CordnDeliveredMessage): Map<String, Any?> =
            mapOf(
                "gid" to room.gid,
                "cursor" to message.cursor,
                "id" to message.envelope.id,
                // Held to the sender's MLS credential when it was opened, and stored after.
                "sender" to message.envelope.pubKey,
                "kind" to message.envelope.kind,
                "created_at" to message.envelope.createdAt,
                "received_at" to message.receivedAtSeconds,
                "content" to message.envelope.content,
            ) + envelopeFields(message.envelope)

        /** The message as the room shows it now: its current text, and what others did to it. */
        fun row(message: CordnDeliveredMessage): Map<String, Any?> {
            val id = message.envelope.id
            val deleted = annotations.isDeleted(id)
            val base = rawRow(message)
            // A deleted message keeps its place and nothing else, as in the app.
            val shown = if (deleted) base - listOf("tags", "media") + mapOf("content" to "") else base + mapOf("content" to annotations.contentOf(id))
            return shown +
                mapOf(
                    "mine" to (message.envelope.pubKey == room.accountPubKey),
                    "read" to (message.cursor <= room.lastReadCursor.value || message.envelope.pubKey == room.accountPubKey),
                    "edited" to annotations.isEdited(id),
                    "deleted" to deleted,
                    "pinned" to annotations.isPinned(id),
                    "reactions" to annotations.reactionsOf(id).mapValues { (_, who) -> who.sorted() },
                ) + pollFields(message, deleted) + eventFields(message, deleted)
        }

        private fun pollFields(
            message: CordnDeliveredMessage,
            deleted: Boolean,
        ) = if (deleted || message.envelope.kind != CordnMessageKinds.POLL) EMPTY_ROW else mapOf("poll" to tally(message.envelope.id))

        private fun eventFields(
            message: CordnDeliveredMessage,
            deleted: Boolean,
        ) = if (deleted || !CordnMessageKinds.isCalendarEvent(message.envelope.kind)) EMPTY_ROW else mapOf("event" to event(message))

        /** A poll's options and votes, or null when [pollId] is not a poll every client accepts. */
        fun tally(pollId: String): Map<String, Any?>? {
            val tally = annotations.tallyOf(pollId, room.accountPubKey, TimeUtils.now()) ?: return null
            return mapOf(
                "question" to annotations.contentOf(pollId),
                "type" to tally.definition.type.wire,
                "ends_at" to tally.definition.endsAt,
                "open" to tally.isOpen,
                "participants" to tally.participants,
                "options" to tally.options.map { mapOf("id" to it.id, "label" to it.label, "votes" to it.votes) },
                "your_vote" to tally.selection,
            )
        }

        /** A calendar event's fields and who answered it. */
        fun event(message: CordnDeliveredMessage): Map<String, Any?> {
            val envelope = message.envelope
            val calendar = room.calendar.value
            val attendees = calendar.attendees[envelope.id]

            fun tag(name: String) = envelope.tags.firstOrNull { it.size > 1 && it[0] == name }?.get(1)
            return mapOf(
                "title" to CordnCalendar.titleOf(envelope),
                "start" to tag("start"),
                "end" to tag("end"),
                "timezone" to tag("start_tzid"),
                "location" to tag("location"),
                "coordinate" to CordnCalendar.coordinateOf(message),
                "cancelled" to (envelope.id in calendar.cancelled),
                "revised" to (envelope.id in calendar.revised),
                "going" to attendees?.going.orEmpty(),
                "maybe" to attendees?.maybe.orEmpty(),
                "declined" to attendees?.declined.orEmpty(),
                "your_rsvp" to
                    when (room.accountPubKey) {
                        in attendees?.going.orEmpty() -> CordnCalendar.RsvpStatus.ACCEPTED.wire
                        in attendees?.maybe.orEmpty() -> CordnCalendar.RsvpStatus.TENTATIVE.wire
                        in attendees?.declined.orEmpty() -> CordnCalendar.RsvpStatus.DECLINED.wire
                        else -> null
                    },
            )
        }
    }

    /** Reads [gid] off this home's store. Asks nobody: `fetch` is what brings it up to date. */
    suspend fun load(
        scope: CordnRun.CordnSessionScope,
        gid: String,
    ): Room {
        val room = CordnGroupChatroom(gid, scope.config.pubKey, scope.manager.accountPubKey)
        val state = scope.manager.roomState(gid)
        room.addAll(scope.manager.storedMessages(gid))
        room.restoreState(state.draft, state.lastReadCursor)
        return Room(room)
    }
}
