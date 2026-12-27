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
import com.vitorpamplona.amethyst.commons.chats.privateDM.history.DmInboxReader
import com.vitorpamplona.amethyst.commons.chats.privateDM.history.visibleDmRumors
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PagedFetchResult
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip04Dm.messages.EncryptedDmEvent
import com.vitorpamplona.quartz.nip17Dm.base.BaseDMGroupEvent
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKey
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.ConcurrentHashMap

/**
 * The direct-message inbox as the `dm` verbs read it: [sync] brings what the inbox relays have and
 * this machine lacks into the store, then [messages] opens the store's wraps, all of them eligible.
 * What was fetched before never limits what is shown.
 */
internal object DmInbox {
    /** What [sync] asked and who answered. [relayOf] names the relay each new wrap came from. */
    class Sync(
        val asked: Set<NormalizedRelayUrl>,
        val answered: Set<NormalizedRelayUrl>,
        val relayOf: Map<HexKey, String>,
        val fresh: List<GiftWrapEvent>,
    ) {
        /** Every relay we could ask stayed silent: what follows is only what was already here. */
        val stale get() = asked.isNotEmpty() && answered.isEmpty()

        fun fields(): Map<String, Any?> =
            mapOf(
                "relays_asked" to asked.map { it.url }.sorted(),
                "relays_answered" to answered.map { it.url }.sorted(),
                "stale" to stale,
            )

        fun warnIfStale() {
            if (stale) System.err.println("[amy] none of your inbox relays answered; showing only what this machine already had")
        }
    }

    suspend fun relays(ctx: Context): Set<NormalizedRelayUrl> =
        ctx
            .inboxRelays()
            .ifEmpty { ctx.outboxRelays() }
            .ifEmpty { ctx.bootstrapRelays() }

    /**
     * Fetches the wraps each of [inbox] got since it last served them all ([com.vitorpamplona.amethyst.cli.RunState.dmSince]),
     * page after page. A relay that failed, or was cut short, is asked for the same span next time.
     */
    suspend fun sync(
        ctx: Context,
        inbox: Set<NormalizedRelayUrl>,
        idleTimeoutMs: Long,
    ): Sync {
        val me = ctx.signer.pubKey
        val now = TimeUtils.now()
        // A sender's clock may run behind ours, and it dates the wrap.
        val startedAt = now - TimeUtils.ONE_HOUR
        // The cursor is only as good as the store: one that holds no wrap (deleted, or another machine's) needs them all.
        val holdsWraps = ctx.store.query<Event>(Filter(kinds = listOf(GiftWrapEvent.KIND), tags = mapOf("p" to listOf(me)), limit = 1)).isNotEmpty()
        val kinds = inbox.map { DmCommands.giftWrapReqs(setOf(it), me, ctx.state.dmSince[it.url]?.takeIf { at -> holdsWraps && at <= now }) }
        val reqs = List(2) { index -> kinds.flatMap { it[index].entries }.associate { it.key to it.value } }
        val ends = List(2) { ConcurrentHashMap<NormalizedRelayUrl, PagedFetchResult.End>() }
        val events =
            coroutineScope {
                reqs
                    .mapIndexed { index, req ->
                        async { ctx.drainAllPages(req, idleTimeoutMs, onRelayResult = { relay, result -> ends[index][relay] = result.end }) }
                    }.awaitAll()
                    .flatten()
            }
        val answered = inbox.filterTo(LinkedHashSet()) { relay -> ends.any { it[relay] == PagedFetchResult.End.DRAINED || it[relay] == PagedFetchResult.End.LIMIT_REACHED } }
        // Only the stored kind (1059) decides: a relay may refuse the ephemeral one, which it keeps nothing of.
        ends[0].forEach { (relay, end) -> if (end == PagedFetchResult.End.DRAINED) ctx.state.dmSince[relay.url] = startedAt }
        return Sync(
            asked = inbox,
            answered = answered,
            relayOf = events.reversed().associate { (relay, event) -> event.id to relay.url },
            fresh = events.map { it.second }.filterIsInstance<GiftWrapEvent>().distinctBy { it.id },
        )
    }

    /** Every wrap to us this machine holds, whenever it came. */
    suspend fun storedWraps(ctx: Context): List<GiftWrapEvent> =
        DmCommands
            .giftWrapReqs(relays(ctx), ctx.signer.pubKey, null)
            .flatMap { it.values.flatten() }
            .distinct()
            .flatMap { ctx.store.query<Event>(it) }
            .filterIsInstance<GiftWrapEvent>()

    /** Which messages to show. [peer] is every conversation with them in it, [room] exactly one. */
    class Selection(
        val peer: HexKey? = null,
        val room: ChatroomKey? = null,
        val since: Long? = null,
        val until: Long? = null,
        val search: String? = null,
        val types: Set<String> = emptySet(),
        val limit: Int = Int.MAX_VALUE,
    ) {
        fun admits(row: DecryptedDm): Boolean =
            (since == null || row.createdAt >= since) &&
                (until == null || row.createdAt <= until) &&
                (search == null || row.searchText.contains(search, ignoreCase = true)) &&
                (types.isEmpty() || row.type in types)

        /** [admits] for a kind:4, whose room is always known. */
        fun takesNip04(row: Nip04Dm): Boolean = admits(row) && (peer == null || peer == row.from || peer in row.to) && (room == null || row.room?.toSet() == room.users)
    }

    /**
     * The rows [selection] takes of the rumors it is shown. A reaction names whom it reacts to, not
     * the room: that is its target's, which [rooms] remembers by the target's id.
     */
    private class Rows(
        private val me: HexKey,
        private val selection: Selection,
        private val relayOf: Map<HexKey, String>,
        private val rooms: MutableMap<HexKey, List<HexKey>>,
    ) {
        /** The row of [rumor], or null when it is no message, or not one [selection] takes. */
        fun of(
            rumor: Event,
            wrapId: HexKey,
        ): DecryptedDm? = row(rumor, wrapId)?.takeIf(::selected)

        private fun row(
            rumor: Event,
            wrapId: HexKey,
        ): DecryptedDm? =
            when (rumor) {
                is BaseDMGroupEvent -> {
                    decryptedRow(rumor, wrapId, relayOf[wrapId].orEmpty(), me)?.also { row -> row.room?.let { rooms[rumor.id] = it } }
                }

                is ReactionEvent -> {
                    val room = rumor.originalPost().lastOrNull()?.let { rooms[it] }
                    ReactionDm(rumor.id, wrapId, rumor.pubKey, rumor.originalAuthor(), rumor.content, rumor.originalPost(), rumor.createdAt, relayOf[wrapId].orEmpty(), room)
                }

                else -> {
                    null
                }
            }

        private fun selected(row: DecryptedDm): Boolean {
            val between = row.room.orEmpty() + row.from + (if (row is ReactionDm) row.to else emptyList())
            return selection.admits(row) &&
                (selection.peer == null || selection.peer in between || (selection.peer == me && row.room == listOf(me))) &&
                (selection.room == null || row.room?.toSet() == selection.room.users)
        }
    }

    /**
     * The newest [Selection.limit] messages of [wraps] that [selection] takes, oldest first: what the
     * app's chat would still show (a gift-wrapped kind:5 removed what its author deleted, expired
     * messages are gone).
     */
    suspend fun messages(
        ctx: Context,
        wraps: Collection<GiftWrapEvent>,
        selection: Selection,
        relayOf: Map<HexKey, String> = emptyMap(),
    ): List<DecryptedDm> {
        val rows = Rows(ctx.signer.pubKey, selection, relayOf, HashMap())
        // Without --room a bound by date is safe; with it, a reaction's room needs its target, however old.
        return DmInboxReader(ctx.signer)
            .newest(wraps, limit = selection.limit, since = selection.since.takeIf { selection.room == null }) { rumor -> rows.of(rumor, "") != null }
            .mapNotNull { rows.of(it.rumor, it.wrap.id) }
    }

    /**
     * [messages] of wraps that come one at a time. The message a reaction is about is then not among
     * them, so one not in [rooms] yet (kept by the caller between calls) is looked up among the
     * wraps this machine holds.
     */
    suspend fun arrived(
        ctx: Context,
        wrap: GiftWrapEvent,
        selection: Selection,
        relay: String,
        rooms: MutableMap<HexKey, List<HexKey>>,
    ): DecryptedDm? {
        val rumor = DmInboxReader(ctx.signer).newest(listOf(wrap)).firstOrNull()?.rumor ?: return null
        val target = (rumor as? ReactionEvent)?.originalPost()?.lastOrNull()
        if (target != null && target !in rooms) {
            // Puts the target's room in [rooms], if it is found.
            val all = Rows(ctx.signer.pubKey, Selection(), emptyMap(), rooms)
            DmInboxReader(ctx.signer).newest(storedWraps(ctx), limit = 1) { it.id == target }.forEach { all.of(it.rumor, it.wrap.id) }
        }
        return Rows(ctx.signer.pubKey, selection, mapOf(wrap.id to relay), rooms).of(rumor, wrap.id)
    }

    /**
     * Legacy NIP-04 DMs: those sent to us, from our NIP-65 inbox, and ours, from our outbox, read
     * the way the app's NIP-04 chat reads them (each side's own relays), narrowed to [selection].
     */
    suspend fun nip04(
        ctx: Context,
        selection: Selection,
        idleTimeoutMs: Long,
    ): List<DecryptedDm> {
        // A kind:4 has one recipient, so a group room holds none.
        if (selection.room != null && selection.room.users.size > 1) return emptyList()
        val peer = selection.room?.users?.single() ?: selection.peer
        val relayOf = HashMap<HexKey, String>()
        return nip04Events(ctx, peer, selection.since, selection.until, idleTimeoutMs, relayOf)
            .mapNotNull { nip04Row(ctx, it, relayOf[it.id].orEmpty()) }
            .filter(selection::admits)
    }

    suspend fun nip04Row(
        ctx: Context,
        dm: EncryptedDmEvent,
        relay: String,
    ): Nip04Dm? {
        val text = runCatchingCancellable { dm.decryptContent(ctx.signer) }.getOrNull() ?: return null
        return Nip04Dm(dm.id, dm.pubKey, listOfNotNull(dm.recipientPubKey()), text, dm.replyTo(), dm.createdAt, relay, dm.chatroomKey(ctx.signer.pubKey).users.sorted())
    }

    /** The kind:4 events of [nip04], not decrypted; [relayOf] takes the relay each new one came from. */
    suspend fun nip04Events(
        ctx: Context,
        peer: HexKey?,
        since: Long?,
        until: Long?,
        idleTimeoutMs: Long,
        relayOf: MutableMap<HexKey, String> = HashMap(),
    ): List<EncryptedDmEvent> {
        val me = ctx.signer.pubKey
        val toMe = Filter(kinds = listOf(EncryptedDmEvent.KIND), authors = peer?.let { listOf(it) }, tags = mapOf("p" to listOf(me)), since = since, until = until)
        val fromMe = Filter(kinds = listOf(EncryptedDmEvent.KIND), authors = listOf(me), tags = peer?.let { mapOf("p" to listOf(it)) }, since = since, until = until)
        val requests =
            ctx.nip65ReadRelays().associateWith { listOf(toMe) }.toMutableMap().also { all ->
                ctx.outboxRelays().forEach { all[it] = all[it].orEmpty() + fromMe }
            }
        ctx.drain(requests.mapValues { (_, filters) -> filters.map { it.copy(limit = NIP04_LIMIT) } }, idleTimeoutMs = idleTimeoutMs).forEach { (relay, event) -> relayOf.putIfAbsent(event.id, relay.url) }
        val events = (ctx.store.query<Event>(toMe) + ctx.store.query<Event>(fromMe)).filterIsInstance<EncryptedDmEvent>().distinctBy { it.id }
        return visibleDmRumors(events).filterIsInstance<EncryptedDmEvent>()
    }

    private const val NIP04_LIMIT = 500
}
