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

import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.OpenedWraps
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventLocator
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.EventRef
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.LocatedEvent
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotRelayAccess
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.withoutStoredDeletions
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip10Notes.content.findNostrUris
import com.vitorpamplona.quartz.nip19Bech32.entities.NEmbed
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip59Giftwrap.seals.SealEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent

/**
 * The notes that reach this account gift-wrapped (`notes post --private`), and what was done to
 * them. The store keeps only the wraps, and [OpenedWraps] what they hold; the ids of what they hold
 * never go into a request to a relay.
 */
object PrivateNotes {
    /** What the wraps to this account hold, newest first: those in the store, after asking our inbox for more when [fetch]. */
    suspend fun all(
        ctx: Context,
        timeoutMs: Long,
        fetch: Boolean = true,
    ): List<Event> {
        if (ctx.anonymous || !ctx.signer.isWriteable()) return emptyList()
        if (fetch) DmInbox.sync(ctx, DmInbox.relays(ctx), timeoutMs)
        val wraps = DmInbox.storedWraps(ctx)
        ctx.openedWraps.retain(wraps.mapTo(HashSet()) { it.id })
        val opened =
            ctx.openedWraps
                .open(wraps)
                .values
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

    /**
     * Fails with `private_note` when a public event with [tags] and [content] would name something
     * only we and its people hold, as the app refuses (`EventBroadcaster.refuseIfCitesPrivateNote`):
     * a note or message that came gift-wrapped, or the wrap itself. A link in the text counts, since
     * not every event repeats it in a tag.
     */
    suspend fun refuseCitations(
        ctx: Context,
        tags: Array<Array<String>>,
        content: String,
    ) {
        val tagged = tags.mapNotNull { tag -> tag.getOrNull(1)?.takeIf { tag[0] in CITING && it.length == 64 } }
        val linked =
            if (!content.contains("nostr:")) {
                emptyList()
            } else {
                findNostrUris(content).mapNotNull {
                    when (it) {
                        is NNote -> it.hex
                        is NEvent -> it.hex
                        is NEmbed -> it.event.id
                        else -> null
                    }
                }
            }
        if (holdsAny(ctx, (tagged + linked).toSet())) {
            throw CliFailure("private_note", "this would name a private note in public; --private keeps it among its people")
        }
    }

    /** Fails with `private_note` when [id] is a private note's: a verb about public events must not ask relays for it. */
    suspend fun refuseToAsk(
        ctx: Context,
        id: HexKey,
    ) {
        if (holdsAny(ctx, setOf(id))) throw CliFailure("private_note", "$id is a private note")
    }

    /**
     * [EventLocator.locate] for a verb about public events: a private note's id fails with
     * `private_note` before any relay is asked for it.
     */
    suspend fun locatePublic(
        ctx: Context,
        ref: EventRef,
        refresh: Boolean,
        timeoutMs: Long,
        only: Set<NormalizedRelayUrl> = emptySet(),
    ): LocatedEvent? {
        ref.filter.ids?.forEach { refuseToAsk(ctx, it) }
        return EventLocator.locate(NoteSupport.access(ctx), ref, refresh, timeoutMs, only)
    }

    /** The private note [id], from what is stored here; null when it is a public one or not known. */
    suspend fun held(
        ctx: Context,
        id: HexKey,
    ): Event? = if (holdsAny(ctx, setOf(id))) all(ctx, 0, fetch = false).firstOrNull { it.id == id } else null

    /** Whether one of [ids] is known here only privately: a rumor, or a gift wrap or seal that delivered one. */
    private suspend fun holdsAny(
        ctx: Context,
        ids: Set<HexKey>,
    ): Boolean {
        if (ids.isEmpty()) return false
        val stored = ids.chunked(MAX_IDS).flatMap { ctx.store.query<Event>(Filter(ids = it)) }
        if (stored.any { it.sig.isEmpty() || it is GiftWrapEvent || it is SealEvent }) return true
        val unknown = ids - stored.mapTo(HashSet()) { it.id }
        return unknown.isNotEmpty() && all(ctx, 0, fetch = false).any { it.id in unknown }
    }

    private val CITING = setOf("e", "E", "q")
    private const val MAX_IDS = 500

    /**
     * The event [ref] names, public or gift-wrapped to this account. The wraps already here are
     * looked through before any relay is asked, since a request for a private note's id tells who
     * reads it.
     */
    suspend fun locate(
        ctx: Context,
        ref: EventRef,
        refresh: Boolean,
        timeoutMs: Long,
        /** What asks the relays, for a caller with more of them to ask. */
        access: OneShotRelayAccess = NoteSupport.access(ctx),
    ): Found? {
        val byId = !ref.filter.ids.isNullOrEmpty()

        suspend fun held(fetch: Boolean): Found? {
            val held = all(ctx, timeoutMs, fetch)
            val event = held.firstOrNull { ref.filter.match(it) } ?: return null
            return Found(LocatedEvent(event, emptySet(), "private"), access(access, held))
        }

        if (byId && access.query(ref.filter).isEmpty()) held(fetch = false)?.let { return it }
        EventLocator.locate(access, ref, refresh, timeoutMs)?.let { return Found(it, access) }
        return if (byId) held(fetch = true) else null
    }
}
