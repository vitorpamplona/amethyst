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

import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.marmot.appComponents.EncryptedMediaV2
import com.vitorpamplona.marmot.foundation.appEvents.MarmotAgentItem
import com.vitorpamplona.marmot.foundation.appEvents.MarmotAgentRequest
import com.vitorpamplona.marmot.foundation.appEvents.MarmotAgentVersions
import com.vitorpamplona.marmot.foundation.appEvents.MarmotAppEvent
import com.vitorpamplona.marmot.foundation.appEvents.MarmotCustomEmoji
import com.vitorpamplona.marmot.foundation.appEvents.MarmotMessageEdit
import com.vitorpamplona.marmot.foundation.appEvents.MarmotMessageReferences
import com.vitorpamplona.marmot.foundation.appEvents.MarmotPolls
import com.vitorpamplona.marmot.foundation.appEvents.MarmotReport
import com.vitorpamplona.marmot.foundation.appEvents.MarmotReportDismissal
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * The stored events of one Marmot chat as the rows `marmot message list|show|watch` and
 * `marmot await message` print, with edits, deletions, expiries and agent versions applied.
 */
class MarmotMessageRows private constructor(
    /** The stored lines, in the order they were written. */
    private val raw: List<String>,
    val events: List<Event>,
    private val overlays: Map<String, String>,
    val deleted: Set<String>,
    private val expiries: Map<String, Long>,
    private val agentVersions: Map<String, Event>,
) {
    private val byId = events.associateBy { it.id }

    fun event(id: String): Event? = byId[id]

    /** The text [event] shows now: empty once retracted, its current version or edit when it has one. */
    fun content(event: Event): String = if (event.id in deleted) "" else agentVersions[event.id]?.content ?: overlays[event.id] ?: event.content

    /** Every stored line as a row; one that can't be read stays as `raw`. */
    fun all(): List<Map<String, Any?>> =
        raw.map { line ->
            try {
                @Suppress("UNCHECKED_CAST")
                row(CliJson.toPlain(CliJson.parse(line)) as Map<*, *>)
            } catch (_: Exception) {
                mapOf("raw" to line)
            }
        }

    fun row(event: Event): Map<String, Any?> = row(mapOf("id" to event.id, "pubkey" to event.pubKey, "kind" to event.kind, "content" to event.content, "created_at" to event.createdAt))

    private fun row(obj: Map<*, *>): Map<String, Any?> {
        val id = obj["id"] as? String
        val edited = overlays[id]
        val retracted = id != null && id in deleted
        val event = byId[id]
        val agentVersion = agentVersions[id]
        val agentItem =
            event?.let { first ->
                if (agentVersion != null) MarmotAgentVersions.versionItem(agentVersion) else MarmotAgentItem.fromFirstEvent(first)
            }
        return mapOf(
            "event_id" to obj["id"],
            "author" to obj["pubkey"],
            "kind" to obj["kind"],
            "content" to if (retracted) "" else (agentVersion?.content ?: edited ?: obj["content"]),
            "edited" to (edited != null && !retracted),
            "deleted" to retracted,
            "expires_at" to expiries[id],
            "created_at" to obj["created_at"],
        ) +
            listOfNotNull(
                event?.let(MarmotMessageReferences::replyTarget)?.let { "reply_to" to it },
                event?.let(MarmotMessageReferences::reactionTarget)?.let { "reaction_to" to it },
                // A NIP-22 thread message (kind 1111): the thread it answers in, and the message it answers.
                event?.let(MarmotMessageReferences::threadRoot)?.let { "thread_root" to it },
                event?.let(MarmotMessageReferences::threadParent)?.let { "thread_parent" to it },
                event?.let { MarmotPolls.parsePoll(it) }?.let { "poll" to pollFields(it) + tallyFields(event, it) },
                event?.takeIf { it.kind == MarmotAppEvent.KIND_POLL_RESPONSE }?.let { MarmotPolls.parseResponse(it) }?.let { (poll, options) ->
                    "vote" to mapOf("poll_id" to poll, "options" to options)
                },
                event?.let(::editTarget)?.let { "edit_of" to it },
                event?.let(::deletionTargets)?.let { "deletes" to it },
                event?.let(MarmotReport::referenceOf)?.let {
                    "report" to mapOf("target" to it.target, "target_author" to it.author, "reason" to it.reason.code)
                },
                event?.let(MarmotReportDismissal::reportIdsOf)?.let { "dismisses" to it },
                agentItem?.let { "agent_item" to agentItemFields(it, agentVersion?.id) },
                event?.let(MarmotAgentRequest::fromEvent)?.let {
                    "agent_request" to
                        mapOf(
                            "agent" to it.agent,
                            "item" to it.item,
                            "action" to it.action,
                            "details" to it.detailsJson,
                            "settled" to MarmotAgentVersions.isSettled(event, events),
                        )
                },
                event
                    ?.takeIf { !retracted }
                    ?.let(::attachments)
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { "attachments" to it },
            )
    }

    /** The poll's tally in a row, as MDK's own listing gives it: open or not, voters, votes per option and per voter. */
    private fun tallyFields(
        poll: Event,
        definition: MarmotPolls.Definition,
    ): Map<String, Any?> {
        val tally = tally(poll, definition)
        val counts = tally.counts()
        return mapOf(
            "open" to definition.isOpen(TimeUtils.now()),
            "voters" to tally.voters,
            "tally" to definition.options.associate { it.id to (counts[it.id] ?: 0) },
            "votes" to tally.votes.mapValues { it.value.optionIds.toList() },
        )
    }

    /** The votes [poll] has, counted as MDK and the app count them; retracted ones are left out. */
    fun tally(
        poll: Event,
        definition: MarmotPolls.Definition,
    ): MarmotPolls.Tally = MarmotPolls.tally(poll.id, definition, events.filter { it.id !in deleted })

    companion object {
        suspend fun load(
            ctx: Context,
            gid: String,
            stored: List<String>? = null,
        ): MarmotMessageRows {
            val raw = stored ?: ctx.marmot.loadStoredMessages(gid)
            val parsed = raw.mapNotNull { Event.fromJsonOrNull(it) }.distinctBy { it.id }
            return MarmotMessageRows(
                raw = raw,
                events = parsed,
                // An edit replaces its target's text in place. Resolving the overlay here rather
                // than in the renderer is what keeps every front end from re-deriving the
                // authorship and tie-break rules, and getting one of them subtly different.
                overlays = ctx.marmot.editOverlays(parsed),
                // The retracted body is blanked rather than the row dropped, so a harness (or a
                // reader paging back) can tell "retracted" from "never arrived". Admin deletions
                // count when their author was an admin in the epoch they were sent in, not by
                // today's admin list.
                deleted = ctx.marmot.deletedIds(gid, parsed),
                // Pinned at persist time from the retention of the epoch that DELIVERED each
                // message, so it is the message's own expiry and not a recomputation against
                // whatever the group's setting is now.
                expiries = ctx.marmot.messageExpiries(gid),
                // An agent item shows its current version in its first event's place: the
                // version's content and tags replace the item's, and it is not an edit.
                agentVersions = ctx.marmot.agentItemVersions(parsed),
            )
        }

        /** The message a kind 1009 replaces the text of, or null for anything else. */
        fun editTarget(event: Event): String? = if (event.kind == MarmotAppEvent.KIND_EDIT) MarmotMessageEdit.fromAppEvent(MarmotAppEvent.fromEvent(event))?.targetId else null

        /** What a retraction (kind 5) or an admin's removal (kind 4891) names, or null for anything else. */
        fun deletionTargets(event: Event): List<String>? =
            if (event.kind == DeletionRequestEvent.KIND || event.kind == MarmotAppEvent.KIND_REMOVE) {
                event.tags.mapNotNull { tag -> tag.getOrNull(1)?.takeIf { tag[0] == "e" } }
            } else {
                null
            }

        /**
         * Every `imeta` of [event], in tag order: `index` is what `marmot media get --index` takes.
         * One this client can't read is listed with its `error`, since it still takes an index.
         */
        private fun attachments(event: Event): List<Map<String, Any?>> {
            val emojiByUrl = event.tags.filter { it.size > 2 && it[0] == MarmotCustomEmoji.TAG_EMOJI }.associate { it[2] to it[1] }
            return event.tags.filter { it.isNotEmpty() && it[0] == "imeta" }.mapIndexed { index, tag ->
                try {
                    val reference = EncryptedMediaV2.parseImetaTag(tag)
                    mapOf(
                        "index" to index,
                        "m" to reference.mediaType,
                        "filename" to reference.filename,
                        "dim" to reference.dim,
                        "thumbhash" to reference.thumbhash,
                        "locators" to reference.locators.map { it.value },
                        // The picture of a custom emoji in the text, not a file someone attached.
                        "emoji" to MarmotCustomEmoji.firstLocator(reference)?.let { emojiByUrl[it] },
                    )
                } catch (e: IllegalArgumentException) {
                    mapOf("index" to index, "error" to e.message)
                }
            }
        }

        fun pollFields(poll: MarmotPolls.Definition): Map<String, Any?> =
            mapOf(
                "question" to poll.question,
                "type" to poll.type.nip88,
                "ends_at" to poll.endsAt,
                "options" to poll.options.map { mapOf("id" to it.id, "label" to it.label) },
            )

        private fun agentItemFields(
            item: MarmotAgentItem,
            currentVersionId: String?,
        ): Map<String, Any?> =
            mapOf(
                "v" to item.version,
                "state" to item.state.code,
                "title" to item.title,
                "type" to item.itemType,
                "harness" to item.harness,
                "item_id" to item.itemId,
                "seq" to item.seq,
                "session" to item.session,
                "turn" to item.turn,
                "started_by" to item.startedBy,
                "settles" to item.settles,
                "alerts" to item.alerts(),
                "current_version" to currentVersionId,
            )
    }
}
