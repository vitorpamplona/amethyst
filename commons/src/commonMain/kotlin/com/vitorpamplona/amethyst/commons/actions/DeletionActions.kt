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
package com.vitorpamplona.amethyst.commons.actions

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip29RelayGroups.groupId
import com.vitorpamplona.quartz.nip29RelayGroups.hTag

/**
 * NIP-09 deletion requests for the user's own public events. Builds and signs; the
 * caller publishes each one to `BroadcastRelayPlanner.computeDeletionRelays` of its own
 * targets ([batches] keeps a batch's targets routable together). `Account.delete` and
 * amy's `delete` both do.
 *
 * NIP-29 group content is deleted per group: its kind:5 carries the group's `h` tag (a
 * group relay takes only events naming the group, NIP-29 "MUST have an `h` tag") and goes
 * only to the group's host, so it never says in public what the group held.
 *
 * Private rumors (empty signature — NIP-17 DMs, Marmot / Concord messages) are
 * refused: a public kind:5 would put their ids on public relays. Those are
 * retracted inside their own conversation (`Account.deletePrivately`).
 */
object DeletionActions {
    /** Targets per kind:5, keeping each deletion well under the relays' ~65 KB event limit. */
    const val MAX_TARGETS_PER_EVENT = 200

    /**
     * [items] split into the batches one kind:5 each covers: one group of public events and one
     * per NIP-29 group (by its `h`), each chunked to [MAX_TARGETS_PER_EVENT]. Public first.
     */
    fun <T> batches(
        items: List<T>,
        event: (T) -> Event,
    ): List<List<T>> =
        items
            .groupBy { event(it).groupId() }
            .entries
            .sortedBy { it.key != null }
            .flatMap { (_, group) -> group.chunked(MAX_TARGETS_PER_EVENT) }

    /** The kind:5 template for one [batch]: the group's `h` when its events are NIP-29 group content. */
    fun template(batch: List<Event>): EventTemplate<DeletionRequestEvent> {
        val groupId = batch.firstOrNull()?.groupId()
        return DeletionRequestEvent.build(batch) { groupId?.let { hTag(it) } }
    }

    suspend fun delete(
        events: List<Event>,
        signer: NostrSigner,
    ): List<DeletionRequestEvent> {
        check(signer.isWriteable()) { "Cannot delete: signer is not writeable" }
        val notMine = events.filter { it.pubKey != signer.pubKey }
        require(notMine.isEmpty()) { "Cannot delete events signed by someone else: ${notMine.joinToString { it.id }}" }
        val rumors = events.filter { it.sig.isEmpty() }
        require(rumors.isEmpty()) { "Cannot publicly delete private rumors: ${rumors.joinToString { it.id }}" }

        return batches(events.distinctBy { it.id }) { it }.map { signer.sign(template(it)) }
    }
}
