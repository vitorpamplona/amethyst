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
package com.vitorpamplona.amethyst.commons.relayClient.oneshot

import com.vitorpamplona.amethyst.commons.service.zaps.ZapReceiptCheck
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip18Reposts.GenericRepostEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip61Nutzaps.nutzap.NutzapEvent

/** Who reacted to, reposted, zapped, answered and quoted one event: the app's reactions row, as a read. */
class NoteInteractions(
    val reactions: List<ReactionEvent>,
    val reposts: List<Event>,
    /** Each receipt, and whether the recipient's Lightning provider vouches for it. Forged ones are left out. */
    val zaps: List<Pair<ZapReceiptEvent, Boolean>>,
    val nutzaps: List<NutzapEvent>,
    /** Answers to the event itself, not to one of its answers. */
    val replies: List<Event>,
    val quotes: List<Event>,
)

object InteractionsLoader {
    /** The newest [limit] of each kind of interaction with [target], from the store plus [relays]. */
    suspend fun load(
        access: OneShotRelayAccess,
        target: Event,
        relays: Set<NormalizedRelayUrl>,
        limit: Int,
        timeoutMs: Long,
        receiptCheck: suspend (ZapReceiptEvent) -> ZapReceiptCheck.Verdict,
    ): NoteInteractions {
        val address = (target as? AddressableEvent)?.addressTag()
        val names = listOfNotNull(target.id, address)
        // Each arm its own filter: a note with a thousand likes still shows its zaps.
        val arms = listOf(listOf(ReactionEvent.KIND), listOf(RepostEvent.KIND, GenericRepostEvent.KIND), listOf(ZapReceiptEvent.KIND), listOf(NutzapEvent.KIND), listOf(TextNoteEvent.KIND, CommentEvent.KIND))
        val filters =
            arms.flatMap { kinds ->
                listOfNotNull(
                    Filter(kinds = kinds, tags = mapOf("e" to listOf(target.id)), limit = limit),
                    address?.let { Filter(kinds = kinds, tags = mapOf("a" to listOf(it)), limit = limit) },
                )
            } + Filter(kinds = listOf(TextNoteEvent.KIND), tags = mapOf("q" to names), limit = limit)
        val fetched = if (relays.isEmpty()) emptyList() else access.fetch(relays.associateWith { filters }, timeoutMs).map { it.second }
        val stored = filters.flatMap { access.query(it) }
        val events =
            access
                .withoutDeletions((stored + fetched).distinctBy { it.id }, relays, timeoutMs)
                .filter { event -> filters.any { it.match(event) } }
                .sortedByDescending { it.createdAt }

        val quotes = events.filter { event -> event.kind == TextNoteEvent.KIND && event.tags.any { it.size > 1 && it[0] == "q" && it[1] in names } }
        val replies =
            events.filter { event ->
                when (event) {
                    is TextNoteEvent -> event.replyingTo() == target.id
                    is CommentEvent -> event.replyingTo() == target.id || (address != null && event.replyingToAddressId() == address)
                    else -> false
                }
            }
        val zaps =
            events.filterIsInstance<ZapReceiptEvent>().take(limit).mapNotNull { receipt ->
                when (receiptCheck(receipt)) {
                    is ZapReceiptCheck.Verdict.Forged -> null
                    is ZapReceiptCheck.Verdict.Valid -> receipt to true
                    is ZapReceiptCheck.Verdict.Unverifiable -> receipt to false
                }
            }
        return NoteInteractions(
            reactions = events.filterIsInstance<ReactionEvent>().take(limit),
            reposts = events.filter { it.kind == RepostEvent.KIND || it.kind == GenericRepostEvent.KIND }.take(limit),
            zaps = zaps,
            nutzaps = events.filterIsInstance<NutzapEvent>().take(limit),
            replies = replies.take(limit),
            quotes = quotes.take(limit),
        )
    }
}
