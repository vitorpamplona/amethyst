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
package com.vitorpamplona.amethyst.commons.goals.actions

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip36SensitiveContent.contentWarning
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nip75ZapGoals.ZapGoalEvent

/**
 * NIP-75 zap goals (kind 9041) as the app's new-goal screen and `amy goal` build them: the target
 * in sats (the event carries millisats), the creator's outbox as the relays that count the zaps.
 * Pure: the callers sign and send.
 */
object ZapGoalTemplates {
    /**
     * Null when [amountSats] is not positive. A non-null [contentWarning] marks it sensitive
     * (NIP-36; blank for no reason) and a non-null [expiration] asks relays to drop it at that unix
     * time (NIP-40), which is not the goal's own deadline ([closedAt]).
     */
    fun goal(
        description: String,
        amountSats: Long,
        relays: Collection<NormalizedRelayUrl>,
        closedAt: Long? = null,
        image: String? = null,
        summary: String? = null,
        websiteUrl: String? = null,
        contentWarning: String? = null,
        expiration: Long? = null,
    ): EventTemplate<ZapGoalEvent>? {
        if (amountSats <= 0) return null
        return ZapGoalEvent.build(
            description = description,
            amount = amountSats * 1000L,
            relays = relays.toList(),
            closedAt = closedAt,
            image = image?.ifBlank { null },
            summary = summary?.ifBlank { null },
            websiteUrl = websiteUrl?.ifBlank { null },
        ) {
            contentWarning?.let { contentWarning(it) }
            expiration?.let { expiration(it) }
        }
    }
}
