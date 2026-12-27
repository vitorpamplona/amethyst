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

import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventRef
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.LocatedEvent
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotRelayAccess
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.withoutStoredDeletions
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent

/**
 * The notes that reach this account gift-wrapped (`notes post --private`), and what was done to
 * them. The store keeps only the wraps, so every read opens them again; what they hold is only in
 * memory and its ids never go into a request to a relay.
 */
object PrivateNotes {
    /** What the wraps to this account hold, newest first: those in the store, after asking our inbox for more when [fetch]. */
    suspend fun all(
        ctx: Context,
        timeoutMs: Long,
        fetch: Boolean = true,
    ): List<Event> {
        if (ctx.anonymous || !ctx.signer.isWriteable()) return emptyList()
        val inbox = ctx.inboxRelays().ifEmpty { ctx.outboxRelays() }
        val requests = DmCommands.giftWrapReqs(inbox, ctx.signer.pubKey, null)
        if (fetch) requests.forEach { ctx.drain(it, timeoutMs) }
        val opened =
            requests
                .flatMap { it.values.flatten() }
                .distinct()
                .flatMap { ctx.store.query<Event>(it) }
                .filterIsInstance<GiftWrapEvent>()
                .distinctBy { it.id }
                .mapNotNull { it.unwrapAndUnsealOrNull(ctx.signer) }
                .distinctBy { it.id }
        return access(NoteSupport.access(ctx), opened).withoutStoredDeletions(opened).sortedByDescending { it.createdAt }
    }

    /** [base] that also finds [held], and asks no relay about any of them. */
    fun access(
        base: OneShotRelayAccess,
        held: List<Event>,
    ): OneShotRelayAccess {
        val ids = held.mapTo(HashSet()) { it.id }
        return object : OneShotRelayAccess by base {
            override suspend fun query(filter: Filter): List<Event> {
                val matches = (base.query(filter) + held.filter { filter.match(it) }).distinctBy { it.id }.sortedByDescending { it.createdAt }
                return filter.limit?.let { matches.take(it) } ?: matches
            }

            override suspend fun fetch(
                filters: Map<NormalizedRelayUrl, List<Filter>>,
                timeoutMs: Long,
            ): List<Pair<NormalizedRelayUrl, Event>> {
                val public = filters.mapValues { (_, list) -> list.mapNotNull { withoutIds(it, ids) } }.filterValues { it.isNotEmpty() }
                return if (public.isEmpty()) emptyList() else base.fetch(public, timeoutMs)
            }
        }
    }

    /** [filter] without [ids], or null when nothing else was asked for. */
    fun withoutIds(
        filter: Filter,
        ids: Set<HexKey>,
    ): Filter? {
        val names = filter.ids?.filter { it !in ids }
        val tags = filter.tags?.mapValues { (_, values) -> values.filter { it !in ids } }
        if (names?.isEmpty() == true && !filter.ids.isNullOrEmpty()) return null
        if (tags != null && tags.any { (name, values) -> values.isEmpty() && !filter.tags?.get(name).isNullOrEmpty() }) return null
        return filter.copy(ids = names, tags = tags)
    }

    class Found(
        val event: LocatedEvent,
        /** To read more about it with: for a private note, one that knows the other private notes. */
        val access: OneShotRelayAccess,
    )

    /** The event [ref] names, public or gift-wrapped to this account. */
    suspend fun locate(
        ctx: Context,
        ref: EventRef,
        refresh: Boolean,
        timeoutMs: Long,
    ): Found? {
        val access = NoteSupport.access(ctx)
        EventLocator.locate(access, ref, refresh, timeoutMs)?.let { return Found(it, access) }
        if (ref.filter.ids.isNullOrEmpty()) return null
        val held = all(ctx, timeoutMs)
        val event = held.firstOrNull { ref.filter.match(it) } ?: return null
        return Found(LocatedEvent(event, emptySet(), "private"), access(access, held))
    }
}
