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
package com.vitorpamplona.amethyst.commons.model.nip62Vanish

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip62RequestToVanish.RequestToVanishEvent

/**
 * NIP-62 requests to vanish, for the app's Danger zone and `amy vanish`: signing one, and asking a
 * relay whether it did what it was asked.
 */
object VanishActions {
    /**
     * A signed request to forget everything [signer]'s user published up to [until]: on [relays], or on
     * every relay when null (`ALL_RELAYS`). The date is the event's own `created_at`, as NIP-62 has it.
     */
    suspend fun sign(
        signer: NostrSigner,
        relays: List<NormalizedRelayUrl>?,
        reason: String,
        until: Long,
    ): RequestToVanishEvent {
        require(relays == null || relays.isNotEmpty()) { "a request to vanish names at least one relay" }
        val template =
            if (relays == null) {
                RequestToVanishEvent.buildVanishFromEverywhere(reason, until)
            } else {
                RequestToVanishEvent.build(relays, reason, until)
            }
        return signer.sign(template)
    }

    /**
     * Whether [relay] still serves something [author] published before [before]. Earlier requests to
     * vanish don't count: relays keep those. [ComplianceStatus.ERROR] when the relay didn't answer,
     * which says nothing about what it holds. [timeoutMs] is how long a silent relay is waited for.
     */
    suspend fun compliance(
        client: INostrClient,
        author: HexKey,
        before: Long,
        relay: NormalizedRelayUrl,
        timeoutMs: Long = 8_000L,
    ): ComplianceStatus {
        val filter = Filter(authors = listOf(author), until = before - 1, limit = SAMPLE)
        val answer = client.fetchAllWithHooks(filters = mapOf(relay to listOf(filter)), idleTimeoutMs = timeoutMs) { _, event -> event.pubKey == author }
        return when {
            answer.events.any { (_, event) -> event !is RequestToVanishEvent } -> ComplianceStatus.NON_COMPLIANT
            answer.anyRelayServed -> ComplianceStatus.COMPLIANT
            else -> ComplianceStatus.ERROR
        }
    }

    private const val SAMPLE = 20
}
