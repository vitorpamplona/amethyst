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

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.firstTagValue
import com.vitorpamplona.quartz.nip01Core.core.isAddressable
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent

/** The shareable code of an event, with the relays it can be read from as hints. */
object EventReferences {
    /**
     * An `naddr` for an addressable kind (30000-39999) whose `d` tag an naddr can hold, else an
     * `nevent`; [neventAlways] asks for this very version. By the kind alone, so an app's own kind that
     * quartz has no class for gets the right one.
     *
     * Quartz 2.41.0's `Event.toNIP19` takes one hint and decides by class. Its next release has one
     * that takes the relays: use it here then.
     */
    fun code(
        event: Event,
        relays: Collection<NormalizedRelayUrl>,
        neventAlways: Boolean = false,
    ): String {
        val dTag = if (event.kind.isAddressable() && !neventAlways) event.tags.firstTagValue("d")?.ifEmpty { null } else null
        return dTag?.let { NAddress.createOrNull(event.kind, event.pubKey, it, relays.toList()) }
            ?: NEvent.create(event.id, event.pubKey, event.kind, relays.toList())
    }

    /** `nevent` or `naddr`, for the result of a publish: the hints are the relays that took the event. */
    fun field(
        event: Event,
        ack: Map<NormalizedRelayUrl, PublishResult>,
    ): Map<String, String> = field(event, ack.filterValues { it.accepted }.keys)

    fun field(
        event: Event,
        relays: Collection<NormalizedRelayUrl>,
    ): Map<String, String> = code(event, relays).let { mapOf((if (it.startsWith("naddr")) "naddr" else "nevent") to it) }
}
