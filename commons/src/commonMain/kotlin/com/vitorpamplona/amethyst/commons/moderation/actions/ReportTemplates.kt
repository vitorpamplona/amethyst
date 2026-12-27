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
package com.vitorpamplona.amethyst.commons.moderation.actions

import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip32Labeling.LabelEvent
import com.vitorpamplona.quartz.nip32Labeling.tags.LabelTag
import com.vitorpamplona.quartz.nip56Reports.ReportEvent
import com.vitorpamplona.quartz.nip56Reports.ReportType

/**
 * NIP-56 reports (kind 1984) and NIP-32 hashtag labels (kind 1985) as the app (`ReportAction`,
 * `Account.labelHashtag`) and `amy report` / `amy label` build them. Pure: the callers sign and
 * send (a report goes to the reporter's public and private outboxes).
 */
object ReportTemplates {
    fun report(
        event: Event,
        type: ReportType,
        reason: String = "",
    ): EventTemplate<ReportEvent> = ReportEvent.build(event, type, reason.trim())

    fun reportUser(
        user: HexKey,
        type: ReportType,
        reason: String = "",
    ): EventTemplate<ReportEvent> = ReportEvent.build(user, type, reason.trim())

    /** A report type by its NIP-56 code (`spam`, `nudity`, …), in any case. */
    fun parseType(code: String): ReportType? = ReportType.entries.firstOrNull { it.code == code.trim().lowercase() }

    /**
     * The report of [event] (or, without one, of [user] themselves) for [type] already among the
     * reporter's own [reports]: the app does not send a second one.
     */
    fun alreadyReported(
        reports: Collection<ReportEvent>,
        user: HexKey,
        event: Event?,
        type: ReportType,
    ): ReportEvent? {
        val address = (event as? AddressableEvent)?.address()
        return reports.firstOrNull { report ->
            if (event == null) {
                report.reportedPostIds().isEmpty() && report.reportedAddressIds().isEmpty() && report.reportedAuthor().any { it.pubKey == user && it.type == type }
            } else {
                report.reportedPost().any { it.eventId == event.id && it.type == type } ||
                    (address != null && report.reportedAddresses().any { it.address == address && it.type == type })
            }
        }
    }

    /**
     * Several labels on one event. In the hashtag namespace they are lowercased and lose their `#`,
     * as [hashtagLabel] writes them. Null when none is left.
     */
    fun eventLabels(
        event: EventHintBundle<out Event>,
        labels: List<String>,
        namespace: String = LabelEvent.HASHTAG_NAMESPACE,
        comment: String = "",
    ): EventTemplate<LabelEvent>? {
        val tags = labelTags(labels, namespace).ifEmpty { return null }
        return LabelEvent.buildEventLabel(event.event.id, event.relay?.url, event.event.pubKey, tags, comment.trim())
    }

    /** [eventLabels] on a user. */
    fun userLabels(
        user: HexKey,
        relayHint: NormalizedRelayUrl?,
        labels: List<String>,
        namespace: String = LabelEvent.HASHTAG_NAMESPACE,
        comment: String = "",
    ): EventTemplate<LabelEvent>? {
        val tags = labelTags(labels, namespace).ifEmpty { return null }
        return LabelEvent.buildPubKeyLabel(user, relayHint?.url, tags, comment.trim())
    }

    private fun labelTags(
        labels: List<String>,
        namespace: String,
    ): List<LabelTag> =
        labels
            .map { it.trim() }
            .map { if (namespace == LabelEvent.HASHTAG_NAMESPACE) it.removePrefix("#").lowercase() else it }
            .filter { it.isNotEmpty() }
            .distinct()
            .map { LabelTag(it, namespace) }

    /** Null when [hashtag] is blank once its `#` is dropped. */
    fun hashtagLabel(
        event: EventHintBundle<out Event>,
        hashtag: String,
    ): EventTemplate<LabelEvent>? {
        if (hashtag.trim().removePrefix("#").isBlank()) return null
        return LabelEvent.buildHashtagLabel(event, hashtag.trim())
    }
}
