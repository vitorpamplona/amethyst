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
package com.vitorpamplona.amethyst.commons.geocaches.actions

import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip36SensitiveContent.contentWarning
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nipCCGeocaching.comment.GeocacheLogComment
import com.vitorpamplona.quartz.nipCCGeocaching.firstToFind.FirstToFindResolver
import com.vitorpamplona.quartz.nipCCGeocaching.foundLog.GeocacheFoundLogEvent
import com.vitorpamplona.quartz.nipCCGeocaching.listing.GeocacheListingEvent
import com.vitorpamplona.quartz.nipCCGeocaching.listing.GeocacheListingRevision
import com.vitorpamplona.quartz.nipCCGeocaching.verification.GeocacheVerificationEvent

/**
 * The geocache found logs, log comments and owner revisions the app's log and cache screens and
 * `amy geocache` publish. Pure: the caller signs and sends.
 */
object GeocacheTemplates {
    /**
     * A found log (kind 7516) on [cache]. The Key Quest [missionAnswer] is appended to the body
     * rather than given a tag of its own: NIP-CC defines `mission` on the listing but nothing for
     * the response, so the only interoperable place for it is the text every client renders. A
     * non-null [contentWarning] marks it sensitive (NIP-36; blank for no reason) and a non-null
     * [expiration] asks relays to drop it at that unix time (NIP-40).
     */
    fun foundLog(
        message: String,
        cache: Address,
        relayHint: NormalizedRelayUrl? = null,
        missionAnswer: String? = null,
        verification: GeocacheVerificationEvent? = null,
        images: List<String> = emptyList(),
        contentWarning: String? = null,
        expiration: Long? = null,
    ): EventTemplate<GeocacheFoundLogEvent> {
        val body =
            buildString {
                append(message.trim())
                val answer = missionAnswer?.trim().orEmpty()
                if (answer.isNotEmpty()) {
                    if (isNotEmpty()) append("\n\n")
                    append(answer)
                }
            }
        return GeocacheFoundLogEvent.build(
            message = body,
            cache = cache,
            relayHint = relayHint,
            verification = verification,
            images = images.ifEmpty { null },
        ) {
            contentWarning?.let { contentWarning(it) }
            expiration?.let { expiration(it) }
        }
    }

    /** A log comment that is not a find. */
    enum class LogType { DNF, NOTE, MAINTENANCE }

    /** [type] on [listing], with the cache's preferred log relay as the hint so readers elsewhere find the thread. */
    fun log(
        type: LogType,
        message: String,
        listing: GeocacheListingEvent,
    ): EventTemplate<CommentEvent> {
        val bundle = EventHintBundle(listing, listing.logRelays().firstOrNull())
        return when (type) {
            LogType.DNF -> GeocacheLogComment.didNotFind(message.trim(), bundle)
            LogType.NOTE -> GeocacheLogComment.note(message.trim(), bundle)
            LogType.MAINTENANCE -> GeocacheLogComment.needsMaintenance(message.trim(), bundle)
        }
    }

    /** `dnf`, `note` or `maintenance`, in any case. */
    fun parseLogType(raw: String): LogType? = LogType.entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }

    /** The owner archives [listing]: a new revision tagged `archived`, not a delete. Null when it already is. */
    fun archive(listing: GeocacheListingEvent): EventTemplate<GeocacheListingEvent>? = if (listing.isArchived()) null else GeocacheListingRevision.archived(listing)

    /**
     * The owner locks in [listing]'s first finder from [finds]: the provisional winner by the
     * first-to-find rules. Null when it is no first-to-find cache, is already locked, or nobody found it.
     */
    fun lockFirstToFind(
        listing: GeocacheListingEvent,
        finds: List<GeocacheFoundLogEvent>,
    ): EventTemplate<GeocacheListingEvent>? {
        if (!listing.isFirstToFind() || FirstToFindResolver.isLockedIn(listing)) return null
        val winner = FirstToFindResolver.provisionalWinningLog(listing, finds)?.pubKey ?: return null
        return GeocacheListingRevision.withFirstToFindWinner(listing, winner)
    }
}
