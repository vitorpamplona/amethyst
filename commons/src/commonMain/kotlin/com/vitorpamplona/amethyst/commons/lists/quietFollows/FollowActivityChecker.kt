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
package com.vitorpamplona.amethyst.commons.lists.quietFollows

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

/** What the relays said about one author's most recent event. */
sealed interface FollowActivity {
    /** The newest event any relay returned, at [lastEventAt] (seconds). */
    data class Seen(
        val lastEventAt: Long,
    ) : FollowActivity

    /** At least one relay answered and none held an event by this author. */
    data object NothingFound : FollowActivity

    /** No relay we asked answered, so we know nothing. Never treated as "quiet". */
    data object Unreachable : FollowActivity
}

/**
 * Finds when each author last signed anything, with one `limit:1` filter per author.
 *
 * A filter with many authors and `limit:1` returns one event in total, not one per author, so every
 * author gets their own filter; a relay gets them in batches of [filtersPerReq], one batch at a time
 * (relays cap filters and subscriptions per connection), and up to [parallelRelays] relays are read
 * at once. Each author is asked at their outbox relays and at [fallbackRelays] (the index and search
 * relays, whose replaceable kind 0/3/10002 copies are activity too). An author counts as checked only
 * when a relay answered with EOSE: a relay that timed out or refused says nothing about them.
 *
 * Most follows are active, so an author with an event newer than [activeSince] is settled at once
 * and dropped from every batch not yet sent: the slow walk over the fallback relays only carries
 * the few who might be quiet.
 */
class FollowActivityChecker(
    private val client: INostrClient,
    private val filtersPerReq: Int = 20,
    private val parallelRelays: Int = 16,
    private val idleTimeoutMs: Long = 5_000,
    private val batchCeilingMs: Long = 20_000,
    private val budgetMs: Long = 60_000,
) {
    private companion object {
        const val TAG = "FollowActivityChecker"
    }

    /**
     * Checks [authors] and calls [onResolved] once for each, as soon as their answer is known, so a
     * screen can fill in while the slow relays are still being read.
     *
     * @param relaysPerAuthor the outbox relays to ask for each author (may be missing or empty).
     * @param fallbackRelays relays asked about every author.
     * @param activeSince an event at or after this time (seconds) settles the author as active.
     */
    suspend fun check(
        authors: Set<HexKey>,
        relaysPerAuthor: Map<HexKey, Set<NormalizedRelayUrl>>,
        fallbackRelays: Set<NormalizedRelayUrl>,
        activeSince: Long,
        onResolved: suspend (HexKey, FollowActivity) -> Unit,
    ) {
        if (authors.isEmpty()) return

        val authorsPerRelay = HashMap<NormalizedRelayUrl, MutableList<HexKey>>()
        val pending = HashMap<HexKey, Int>()
        for (author in authors) {
            val relays = (relaysPerAuthor[author].orEmpty() + fallbackRelays)
            relays.forEach { authorsPerRelay.getOrPut(it) { mutableListOf() }.add(author) }
            pending[author] = relays.size
        }

        val newest = HashMap<HexKey, Long>()
        // Authors some relay answered for; [answeredOwn] only counts the author's own outbox relays.
        val answered = HashSet<HexKey>()
        val answeredOwn = HashSet<HexKey>()
        val settled = HashSet<HexKey>()
        val lock = Mutex()
        val now = TimeUtils.now()

        // Authors no relay can be asked about are unreachable from the start.
        pending.filterValues { it == 0 }.keys.forEach {
            settled.add(it)
            onResolved(it, FollowActivity.Unreachable)
        }

        /**
         * What is known of [author] once nothing more will come. An index relay's copy of an old
         * profile, or its silence, cannot stand in for the author's own relays: when those exist
         * and none of them answered, the author is unreachable rather than quiet.
         */
        fun verdict(author: HexKey): FollowActivity {
            val own = relaysPerAuthor[author].orEmpty()
            val trusted = if (own.isEmpty()) author in answered else author in answeredOwn
            val at = newest[author]
            return when {
                !trusted -> FollowActivity.Unreachable
                at != null -> FollowActivity.Seen(at)
                else -> FollowActivity.NothingFound
            }
        }

        suspend fun finished(
            relay: NormalizedRelayUrl,
            batch: List<HexKey>,
            relayAnswered: Boolean,
        ) {
            val resolved = mutableListOf<Pair<HexKey, FollowActivity>>()
            lock.withLock {
                for (author in batch) {
                    if (relayAnswered) {
                        answered.add(author)
                        if (relay in relaysPerAuthor[author].orEmpty()) answeredOwn.add(author)
                    }
                    val left = (pending[author] ?: continue) - 1
                    pending[author] = left
                    if (left == 0 && settled.add(author)) resolved += author to verdict(author)
                }
            }
            resolved.forEach { (author, activity) -> onResolved(author, activity) }
        }

        /** The next [size] authors of [queue] still unsettled; settled ones are skipped for good. */
        suspend fun nextBatch(
            queue: ArrayDeque<HexKey>,
            size: Int,
        ): List<HexKey> =
            lock.withLock {
                val batch = ArrayList<HexKey>(size)
                while (batch.size < size && queue.isNotEmpty()) {
                    val author = queue.removeFirst()
                    if (author !in settled) batch.add(author)
                }
                batch
            }

        /**
         * One REQ to [relay] with one `limit:1` filter per author of [batch]; returns how the relay
         * ended it (`eose`, `closed:…`, …), or null when it never did within [batchCeilingMs].
         */
        suspend fun ask(
            relay: NormalizedRelayUrl,
            batch: List<HexKey>,
        ): String? =
            try {
                val asked = batch.toHashSet()
                withTimeoutOrNull(batchCeilingMs) {
                    client
                        .fetchAllWithHooks(
                            filters = mapOf(relay to batch.map { Filter(authors = listOf(it), limit = 1) }),
                            idleTimeoutMs = idleTimeoutMs,
                        ) { _, event ->
                            // A clock set in the future must not make anyone look active forever.
                            if (event.pubKey in asked && event.createdAt <= now + 3600) {
                                val settle =
                                    lock.withLock {
                                        val before = newest[event.pubKey]
                                        if (before == null || event.createdAt > before) newest[event.pubKey] = event.createdAt
                                        event.createdAt >= activeSince && settled.add(event.pubKey)
                                    }
                                if (settle) onResolved(event.pubKey, FollowActivity.Seen(event.createdAt))
                            }
                            false
                        }.doneReasons[relay]
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed to check activity on $relay", e)
                null
            }

        // The index and search relays know about nearly everyone, so they go first and settle most
        // authors before the long tail of personal relays (some of them dead) gets its turn.
        val order =
            authorsPerRelay.entries.sortedWith(
                compareByDescending<Map.Entry<NormalizedRelayUrl, MutableList<HexKey>>> { it.key in fallbackRelays }
                    .thenByDescending { it.value.size },
            )
        val permits = Semaphore(parallelRelays)
        // The long tail is personal relays that are slow or behind Tor; past the budget, whoever
        // is left is judged on what the relays already said instead of keeping the screen waiting.
        withTimeoutOrNull(budgetMs) {
            coroutineScope {
                order.forEach { (relay, relayAuthors) ->
                    launch {
                        permits.withPermit {
                            val queue = ArrayDeque(relayAuthors)
                            var retried = false
                            while (true) {
                                // A relay that takes fewer filters per REQ drops the rest silently, and
                                // its EOSE would then vouch for authors it was never asked about.
                                val size = minOf(filtersPerReq, client.maxFilters(relay) ?: filtersPerReq).coerceAtLeast(1)
                                val batch = nextBatch(queue, size)
                                if (batch.isEmpty()) break
                                val reason = ask(relay, batch)
                                // Refused for carrying too many filters: the cap is known now, so ask again once.
                                val cap = client.maxFilters(relay)
                                if (reason != null && reason != "eose" && !retried && cap != null && cap < batch.size) {
                                    retried = true
                                    lock.withLock { batch.asReversed().forEach { queue.addFirst(it) } }
                                    continue
                                }
                                finished(relay, batch, reason == "eose")
                                // A relay that is down, timed out or refuses us will do the same for the
                                // next batch: give up on it rather than wait out every batch in turn.
                                if (reason != "eose") {
                                    val rest = lock.withLock { queue.filter { it !in settled }.also { queue.clear() } }
                                    finished(relay, rest, relayAnswered = false)
                                    break
                                }
                            }
                        }
                    }
                }
            }
        }
        val leftover =
            lock.withLock {
                pending.keys.filter { settled.add(it) }.map { author -> author to verdict(author) }
            }
        leftover.forEach { (author, activity) -> onResolved(author, activity) }
    }
}
