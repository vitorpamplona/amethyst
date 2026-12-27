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
package com.vitorpamplona.amethyst.commons.scheduledposts

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** A post to send later, as the note composer and `amy notes post --at` park it in a [ScheduledPostStore]. */
object ScheduledPostTemplates {
    /**
     * [template] dated [publishAtSec], so that once published it shows at its scheduled moment
     * and not as old as when it was written. Mine it after this: the date is part of the hashed id.
     */
    fun restamp(
        template: EventTemplate<out Event>,
        publishAtSec: Long,
    ): EventTemplate<Event> =
        EventTemplate(
            createdAt = publishAtSec,
            kind = template.kind,
            tags = template.tags,
            content = template.content,
        )

    /** The row for [event], signed and routed now, sent as it is at [publishAtSec]. */
    @OptIn(ExperimentalUuidApi::class)
    fun post(
        event: Event,
        relays: Collection<NormalizedRelayUrl>,
        extras: List<Event>,
        publishAtSec: Long,
    ): ScheduledPost =
        ScheduledPost(
            id = Uuid.random().toString(),
            accountPubkey = event.pubKey,
            signedEventJson = event.toJson(),
            relayUrls = relays.map { it.url },
            extraEventsJson = extras.map { it.toJson() },
            publishAtSec = publishAtSec,
            createdAtSec = TimeUtils.now(),
        )
}
