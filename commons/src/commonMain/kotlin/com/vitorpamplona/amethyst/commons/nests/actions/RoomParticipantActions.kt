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
package com.vitorpamplona.amethyst.commons.nests.actions

import com.vitorpamplona.quartz.experimental.nests.admin.AdminCommandEvent
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.update
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.MeetingSpaceEvent
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.status
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.tags.StatusTag
import com.vitorpamplona.quartz.nip53LiveActivities.streaming.tags.ParticipantTag
import com.vitorpamplona.quartz.nip53LiveActivities.streaming.tags.ROLE
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * Pure builders for participant-list mutations on a kind-30312
 * audio room. All three return a republish template with the SAME
 * `d`-tag — the relay treats it as a replacement of [original].
 *
 * Extracted out of the screen Composable so they can be unit-tested
 * without an AccountViewModel / signer (the sign+broadcast path is
 * the only side effect, mirroring
 * [NestTemplates.edit]).
 *
 * Risk-mitigation: each builder reads ALL participants from
 * [original] and writes the list back with one row changed; never
 * passes a smaller list. A future "remove ghost participants"
 * refactor needs to live elsewhere — these builders never
 * silently drop anyone.
 */
object RoomParticipantActions {
    /**
     * Promote [targetPubkey] to [newRole]. If they were already a
     * participant on the event, their existing tag is replaced; if
     * not (e.g. an audience member raising their hand), a new
     * `p`-tag is added at the bottom of the list.
     *
     * Refuses to demote the host — there's exactly one host per
     * NIP-53 audio room and the host's pubkey IS the event author,
     * so demoting them produces a corrupt event. Returns null in
     * that case.
     */
    fun setRole(
        original: MeetingSpaceEvent,
        targetPubkey: String,
        newRole: ROLE,
    ): EventTemplate<MeetingSpaceEvent>? {
        val all = original.participants()
        val targetExisting = all.firstOrNull { it.pubKey == targetPubkey }
        if (targetExisting?.role.equals(ROLE.HOST.code, ignoreCase = true) && newRole != ROLE.HOST) {
            return null
        }

        return republish(original) { rows ->
            if (targetExisting != null) {
                rows.map { if (it.getOrNull(1) == targetPubkey) withRole(targetExisting, newRole) else it }
            } else {
                rows.plusElement(ParticipantTag.assemble(targetPubkey, null, newRole.code, null))
            }
        }
    }

    /**
     * Demote a speaker / moderator back to listener. Same guarantees
     * as [setRole] — host can't be demoted.
     *
     * If the target isn't currently in the participant list at all,
     * returns null — they're already a pure-audience listener and
     * re-publishing the kind-30312 to add them back as PARTICIPANT
     * would silently pin them to the room's participant tags forever
     * (the "promote on demote" bug, audit #1).
     */
    fun demoteToListener(
        original: MeetingSpaceEvent,
        targetPubkey: String,
    ): EventTemplate<MeetingSpaceEvent>? {
        val existing = original.participants().firstOrNull { it.pubKey == targetPubkey } ?: return null
        if (existing.role.equals(ROLE.PARTICIPANT.code, ignoreCase = true)) return null
        return setRole(original, targetPubkey, ROLE.PARTICIPANT)
    }

    /**
     * Drop [targetPubkey]'s p-tag from the room event entirely.
     * Mirrors nostrnests' kick follow-up (`updateRoomParticipant(_,
     * null)` after `kickUser` in `ProfileCard.tsx`): the kind-4312
     * boots them off the audio plane, this re-published kind-30312
     * keeps them out of the participant grid.
     *
     * Refuses to drop the host — same reasoning as [setRole]. Returns
     * null if the target isn't currently in the participant list (a
     * pure-audience kick has no list-mutation to do).
     */
    fun removeParticipant(
        original: MeetingSpaceEvent,
        targetPubkey: String,
    ): EventTemplate<MeetingSpaceEvent>? {
        val all = original.participants()
        val target = all.firstOrNull { it.pubKey == targetPubkey } ?: return null
        if (target.role.equals(ROLE.HOST.code, ignoreCase = true)) return null
        return republish(original) { rows -> rows.filterNot { it.getOrNull(1) == targetPubkey } }
    }

    private fun withRole(
        row: ParticipantTag,
        role: ROLE,
    ) = ParticipantTag.assemble(row.pubKey, row.relayHint?.url, role.code, row.proof)

    /**
     * [original] with its `p` rows changed by [mutate] and every other tag as it was. That includes
     * its `relays`: without them the new version goes only to the host's outbox, and a listener on
     * the room's own relays never sees their role grant.
     */
    private fun republish(
        original: MeetingSpaceEvent,
        mutate: (List<Array<String>>) -> List<Array<String>>,
    ): EventTemplate<MeetingSpaceEvent> {
        // Creating a room then immediately promoting in the same wall-clock
        // second produced the dreaded silent-no-op: both versions carried the
        // same createdAt and the tie-break picked one at random.
        //
        // The out-stamping form rather than awaitCreatedAtToSupersede: this is
        // reached from non-suspending Compose click handlers, and the stamp is
        // derived from the one event being acted on, so it runs at most a second
        // ahead of the clock and cannot drift the way a repeated republish does.
        val nextCreatedAt = TimeUtils.nextCreatedAt(original.createdAt, TimeUtils.now())
        val rows = mutate(original.tags.filter { it.isNotEmpty() && it[0] == ParticipantTag.TAG_NAME })
        val hasHost = original.participants().any { it.role.equals(ROLE.HOST.code, ignoreCase = true) }

        return original.update(nextCreatedAt) {
            status(original.status() ?: StatusTag.STATUS.LIVE)
            remove(ParticipantTag.TAG_NAME)
            if (!hasHost) add(ParticipantTag.assemble(original.pubKey, null, ROLE.HOST.code, null))
            addAll(if (hasHost) rows else rows.filterNot { it.getOrNull(1) == original.pubKey })
        }
    }

    /**
     * The host's order that [targetPubkey] leave the audio (kind 4312). A participant also has to
     * come off the room event: [removeParticipant].
     */
    fun kick(
        room: MeetingSpaceEvent,
        targetPubkey: String,
    ): EventTemplate<AdminCommandEvent> = AdminCommandEvent.kick(ATag(room.address()), targetPubkey)

    /** The host's order that [targetPubkey]'s client mute itself (kind 4312). */
    fun forceMute(
        room: MeetingSpaceEvent,
        targetPubkey: String,
    ): EventTemplate<AdminCommandEvent> = AdminCommandEvent.forceMute(ATag(room.address()), targetPubkey)
}
