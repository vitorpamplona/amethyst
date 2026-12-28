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
package com.vitorpamplona.amethyst.commons.model.nip03Timestamp

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip03Timestamp.OtsEvent
import com.vitorpamplona.quartz.nip03Timestamp.OtsResolver
import kotlin.io.encoding.Base64

/**
 * NIP-03 attestations, in the two steps OpenTimestamps takes: [stamp] asks the calendars to
 * commit an event's id, and hours later, once a Bitcoin block holds it, [attest] turns that
 * pending proof into the kind 1040. The caller keeps the pending proof in between and publishes.
 */
object OtsActions {
    /** The pending proof for [eventId], Base64. Its id goes to public calendars: never a private event's. */
    suspend fun stamp(
        eventId: HexKey,
        resolver: OtsResolver,
    ): String = Base64.encode(OtsEvent.stamp(eventId, resolver))

    /**
     * The attestation of [eventId] from its [pending] proof, or null while no block holds it.
     * [target] is the event itself when known, for its kind and relay hint.
     */
    suspend fun attest(
        eventId: HexKey,
        pending: String,
        target: EventHintBundle<Event>?,
        signer: NostrSigner,
        resolver: OtsResolver,
    ): OtsEvent? {
        val proof = OtsEvent.upgrade(lenientBase64.decode(pending), eventId, resolver) ?: return null
        return signer.sign(if (target != null) OtsEvent.build(target, proof) else OtsEvent.build(eventId, proof))
    }
}

/**
 * Decodes with or without padding, as `java.util.Base64.getDecoder()` did before this moved to
 * commonMain; kotlin's `Base64.Default` requires it. Encoding still pads.
 */
private val lenientBase64 = Base64.Default.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL)
