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
package com.vitorpamplona.amethyst.commons.model.buzz

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * One row of a Buzz workspace's moderation queue: a NIP-56 report (kind 1984) the relay took in,
 * as `GET /moderation/reports` serves it (owners and admins only, NIP-98). Reports are queue rows,
 * not public events (`buzz-relay/src/api/bridge.rs`, `report_json`).
 */
data class BuzzReport(
    /** The queue row's id. */
    val id: String,
    /** The kind-1984 report event a 9044 resolves (its `report` tag). */
    val reportEventId: HexKey,
    val reporter: HexKey,
    /** [TARGET_EVENT], [TARGET_PUBKEY] or [TARGET_BLOB]. */
    val targetKind: String,
    /** The reported event id, pubkey or blob hash. */
    val target: String,
    /** The channel the reported message is in, when there is one. */
    val channelId: String?,
    /** NIP-56 type: spam, nudity, illegal, … */
    val reportType: String?,
    val note: String?,
    /** [STATUS_OPEN], [STATUS_RESOLVED], [STATUS_DISMISSED] (or a newer one). */
    val status: String,
    val resolvedBy: HexKey?,
    val createdAt: Long?,
) {
    val isOpen get() = status == STATUS_OPEN

    companion object {
        const val TARGET_EVENT = "event"
        const val TARGET_PUBKEY = "pubkey"
        const val TARGET_BLOB = "blob"
        const val STATUS_OPEN = "open"
        const val STATUS_RESOLVED = "resolved"
        const val STATUS_DISMISSED = "dismissed"

        /** The queue path (on the relay's own http(s) host). */
        const val PATH = "/moderation/reports"

        private val json = Json { ignoreUnknownKeys = true }

        /** Parses the queue's JSON array; rows without a report id or target are skipped. */
        fun parseList(body: String): List<BuzzReport> {
            val array = runCatching { json.parseToJsonElement(body) as? JsonArray }.getOrNull() ?: return emptyList()
            return array.mapNotNull { (it as? JsonObject)?.let(::parse) }
        }

        fun parse(row: JsonObject): BuzzReport? {
            val reportEventId = row.str("report_event_id") ?: return null
            val target = row.str("target") ?: return null
            return BuzzReport(
                id = row.str("id") ?: reportEventId,
                reportEventId = reportEventId,
                reporter = row.str("reporter_pubkey").orEmpty(),
                targetKind = row.str("target_kind") ?: TARGET_EVENT,
                target = target,
                channelId = row.str("channel_id"),
                reportType = row.str("report_type"),
                note = row.str("note")?.ifBlank { null },
                status = row.str("status") ?: STATUS_OPEN,
                resolvedBy = row.str("resolved_by"),
                createdAt = row.long("created_at"),
            )
        }

        private fun JsonObject.str(name: String): String? = (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content

        private fun JsonObject.long(name: String): Long? {
            val value: JsonElement = this[name] ?: return null
            return (value as? JsonPrimitive)?.longOrNull
        }
    }
}

/** What a moderator does with a report: the 9044 `action` tag (`build_moderation_resolve_report`). */
enum class BuzzReportAction(
    val code: String,
) {
    /** Remove the reported message (a 9005 in its channel, then the 9044). */
    DELETE("delete"),

    /** Close the report with no action. The only action a `dismissed` resolution takes. */
    DISMISS("dismiss"),

    /** Hand it up to the relay operator. */
    ESCALATE("escalate"),
    ;

    companion object {
        fun of(code: String): BuzzReportAction? = entries.firstOrNull { it.code == code }
    }
}
