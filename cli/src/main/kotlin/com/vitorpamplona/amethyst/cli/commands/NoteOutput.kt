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
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.actions.notes.toNEvent
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress

/** The last step of every verb that posts a note: send it, or with `--dry-run` show what would be sent. */
internal object NoteOutput {
    /**
     * Publishes [signed] to [relays] and prints it with [fields]. A [dryRun] prints the same event with
     * the relays it would go to, and keeps it out of the local store too: a later read must not show a
     * note that was never sent.
     */
    suspend fun send(
        ctx: Context,
        signed: Event,
        relays: Set<NormalizedRelayUrl>,
        dryRun: Boolean,
        fields: Map<String, Any?>,
    ): Int {
        if (dryRun) {
            Output.emit(fields + event(signed, emptyList()) + mapOf("dry_run" to true, "target_relays" to relays.map { it.url }.sorted()))
            return 0
        }
        val ack = ctx.publish(signed, relays)
        RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
        Output.emit(fields + event(signed, ack.filterValues { it.accepted }.keys) + RawEventSupport.ackFields(ack))
        return 0
    }

    /** The whole event, and its code naming up to three of the relays that took it. */
    private fun event(
        signed: Event,
        acceptedBy: Collection<NormalizedRelayUrl>,
    ): Map<String, Any?> {
        val hints = acceptedBy.take(MAX_HINTS)
        return if (signed is AddressableEvent) {
            mapOf("naddr" to NAddress.createOrNull(signed.kind, signed.pubKey, signed.dTag(), hints))
        } else {
            mapOf("nevent" to signed.toNEvent(hints))
        } + mapOf("event" to CliJson.parse(signed.toJson()))
    }

    private const val MAX_HINTS = 3
}
