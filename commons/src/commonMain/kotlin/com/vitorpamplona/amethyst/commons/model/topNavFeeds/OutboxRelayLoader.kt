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
package com.vitorpamplona.amethyst.commons.model.topNavFeeds

import com.vitorpamplona.amethyst.commons.defaults.Constants
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.NoteState
import com.vitorpamplona.amethyst.commons.model.cache.ICacheProvider
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.isDialableFromOthers
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.mapOfSet
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class OutboxRelayLoader(
    val rawOutboxRelays: Boolean = false,
    /** Where to look for an author with no relay list and no hints. amy passes its bootstrap set. */
    val fallbackRelays: Set<NormalizedRelayUrl> = Constants.eventFinderRelays,
) {
    fun authorsPerRelay(
        outboxRelayNotes: Array<NoteState>,
        cache: ICacheProvider,
    ): Map<NormalizedRelayUrl, Set<HexKey>> = authorsPerRelay(outboxRelayNotes, cache, null)

    /**
     * [memo], when given, remembers each position's relay list by event identity, so a rebuild
     * after one list arrived parses only that list and not the other N - 1 again, and the hints of
     * the authors without one for a moment ([HINTS_MS]).
     */
    private fun authorsPerRelay(
        outboxRelayNotes: Array<NoteState>,
        cache: ICacheProvider,
        memo: DeclaredRelaysMemo?,
    ): Map<NormalizedRelayUrl, Set<HexKey>> =
        mapOfSet {
            // A few hundred relays carry thousands of authors: each is judged once, not per author.
            val dialable = HashMap<NormalizedRelayUrl, Boolean>()
            val useful = HashMap<NormalizedRelayUrl, Boolean>()
            memo?.expireHints()

            outboxRelayNotes.forEachIndexed { index, outboxNote ->
                val note = outboxNote.note

                val authorHex =
                    if (note is AddressableNote) {
                        note.address.pubKeyHex
                    } else {
                        note.author?.pubkeyHex
                    }

                if (authorHex != null) {
                    val event = note.event as? AdvertisedRelayListEvent
                    val declared =
                        when {
                            event == null -> null
                            memo != null -> memo.declared(index, event, dialable)
                            else -> event.dialableWriteRelays(dialable)
                        }

                    val relays =
                        if (rawOutboxRelays) {
                            declared ?: emptyList()
                        } else {
                            declared
                                ?: (memo?.hints(index, authorHex, cache) ?: cache.relayHints.hintsForKey(authorHex)).ifEmpty { null }
                                ?: fallbackRelays
                        }

                    relays.forEach {
                        if (useful.getOrPut(it) { !isExcluded(it) }) add(it, authorHex)
                    }
                }
            }
        }

    fun <T> authorsPerRelaySnapshot(
        authors: Set<HexKey>,
        cache: ICacheProvider,
        transformation: (Map<NormalizedRelayUrl, Set<HexKey>>) -> T,
    ): T {
        val noteMetadata =
            authors
                .map { pubkeyHex ->
                    cache
                        .getOrCreateAddressableNote(AdvertisedRelayListEvent.createAddress(pubkeyHex))
                        .flow()
                        .metadata.stateFlow.value
                }.toTypedArray()
        return transformation(authorsPerRelay(noteMetadata, cache))
    }

    /**
     * The relays of each of [authors], updated as their relay lists arrive.
     *
     * The account keeps several of these over the same follows (the follow outboxes, the declared
     * ones, every feed on All Follows), so one computation per distinct (cache, settings, authors)
     * is shared by all of them ([SharedAuthorsPerRelay]). While relay lists arrive in a burst, as at
     * a cold start, the map is rebuilt at most once per [THROTTLE_MS] instead of once per list, and
     * an equal map is not emitted again.
     */
    fun <T> toAuthorsPerRelayFlow(
        authors: Set<HexKey>,
        cache: ICacheProvider,
        transformation: (Map<NormalizedRelayUrl, Set<HexKey>>) -> T,
    ): Flow<T> {
        if (authors.isEmpty()) return MutableStateFlow(transformation(emptyMap()))

        return SharedAuthorsPerRelay
            .flow(SharedAuthorsPerRelay.Key(cache, rawOutboxRelays, fallbackRelays, authors)) { authorsPerRelayUpdates(authors, cache) }
            .map { transformation(it) }
    }

    /** The unshared computation behind [toAuthorsPerRelayFlow]. */
    @OptIn(ExperimentalCoroutinesApi::class)
    internal fun authorsPerRelayUpdates(
        authors: Set<HexKey>,
        cache: ICacheProvider,
    ): Flow<Map<NormalizedRelayUrl, Set<HexKey>>> =
        flow {
            val noteMetadataFlows =
                authors.map { pubkeyHex ->
                    cache
                        .getOrCreateAddressableNote(AdvertisedRelayListEvent.createAddress(pubkeyHex))
                        .flow()
                        .metadata.stateFlow
                }
            val memo = DeclaredRelaysMemo(noteMetadataFlows.size)

            emitAll(
                combine(noteMetadataFlows) { it }
                    .conflate()
                    .transform { outboxRelays ->
                        val map = authorsPerRelay(outboxRelays, cache, memo)
                        emit(Rebuild(outboxRelays, map, memo.hasReusedHints))
                        // The lists that arrive meanwhile are conflated into the next rebuild.
                        delay(THROTTLE_MS)
                    }.transformLatest { rebuild ->
                        emit(rebuild.map)
                        // The last rebuild of a burst may have used hints a moment old: once the
                        // lists stop, build again with the hints of now. Without the memo, which
                        // belongs to the transform above.
                        if (rebuild.reusedHints) {
                            delay(HINTS_MS)
                            emit(authorsPerRelay(rebuild.outboxRelays, cache))
                        }
                    },
            )
        }.distinctUntilChanged()

    /** A map, the relay lists it was built from and whether some of its hints were a moment old. */
    private class Rebuild(
        val outboxRelays: Array<NoteState>,
        val map: Map<NormalizedRelayUrl, Set<HexKey>>,
        val reusedHints: Boolean,
    )

    /**
     * The dialable write relays of the relay list at each position, by event identity, and the hints
     * of the positions without one. Finding an author's hints tests every relay ever seen, so the
     * follows with no list cost more than all the others together, on every rebuild of a burst that
     * changed none of them: their hints are kept for [HINTS_MS]. Only one coroutine at a time uses
     * it: the transform of [authorsPerRelayUpdates].
     */
    private class DeclaredRelaysMemo(
        size: Int,
    ) {
        private val events = arrayOfNulls<AdvertisedRelayListEvent>(size)
        private val relays = arrayOfNulls<List<NormalizedRelayUrl>>(size)

        fun declared(
            index: Int,
            event: AdvertisedRelayListEvent,
            dialable: HashMap<NormalizedRelayUrl, Boolean>,
        ): List<NormalizedRelayUrl>? {
            if (events[index] === event) return relays[index]
            val result = event.dialableWriteRelays(dialable)
            events[index] = event
            relays[index] = result
            return result
        }

        private val hints = arrayOfNulls<List<NormalizedRelayUrl>>(size)
        private var hintsSince = 0L

        /** Whether the last rebuild used hints found by an earlier one. */
        var hasReusedHints = false
            private set

        /** Called once per rebuild, before any [hints]. */
        fun expireHints() {
            hasReusedHints = false
            val now = TimeUtils.nowMillis()
            // Also when the clock went back.
            if (now - hintsSince !in 0 until HINTS_MS) {
                hints.fill(null)
                hintsSince = now
            }
        }

        fun hints(
            index: Int,
            author: HexKey,
            cache: ICacheProvider,
        ): List<NormalizedRelayUrl> {
            hints[index]?.let {
                hasReusedHints = true
                return it
            }
            return cache.relayHints.hintsForKey(author).also { hints[index] = it }
        }
    }

    companion object {
        /** At most one rebuild of a map per this long while relay lists keep arriving. */
        const val THROTTLE_MS = 250L

        /** How long a burst of rebuilds may reuse the relay hints it found for an author with no relay list. */
        const val HINTS_MS = 1_000L

        private fun AdvertisedRelayListEvent.dialableWriteRelays(dialable: HashMap<NormalizedRelayUrl, Boolean>): List<NormalizedRelayUrl>? =
            allWriteRelaysNorm()
                ?.filter { relay -> dialable.getOrPut(relay) { relay.isDialableFromOthers() } }
                ?.ifEmpty { null }

        private fun isExcluded(relay: NormalizedRelayUrl): Boolean {
            val url = relay.url
            return url.startsWith("wss://feeds.nostr.band") ||
                url.startsWith("wss://filter.nostr.wine") ||
                url.startsWith("wss://nwc.primal.net") ||
                url.startsWith("wss://relay.getalby.com")
        }
    }
}

/**
 * One authors-per-relay computation per distinct [Key], shared by every collector of it. It runs
 * while someone collects it and [IDLE_MS] after the last one leaves, so a feed that switches away
 * and back within that time finds it still warm.
 */
internal object SharedAuthorsPerRelay {
    private const val IDLE_MS = 5_000L

    // The computations outlive any one collector, as LocalCache's notes do.
    private val rootJob = SupervisorJob()
    private val context =
        rootJob +
            Dispatchers.IO +
            CoroutineExceptionHandler { _, e -> Log.e("SharedAuthorsPerRelay", "Outbox map failed", e) }

    class Key(
        val cache: ICacheProvider,
        val rawOutboxRelays: Boolean,
        val fallbackRelays: Set<NormalizedRelayUrl>,
        val authors: Set<HexKey>,
    ) {
        // Hashing a follow list walks all of it: once per key.
        private val hash = (authors.hashCode() * 31 + fallbackRelays.hashCode()) * 31 + rawOutboxRelays.hashCode()

        override fun hashCode() = hash

        override fun equals(other: Any?): Boolean =
            other is Key &&
                other.hash == hash &&
                other.cache === cache &&
                other.rawOutboxRelays == rawOutboxRelays &&
                other.fallbackRelays == fallbackRelays &&
                other.authors == authors
    }

    // Each entry shares in its own job: WhileSubscribed keeps its sharing coroutine alive until
    // that job is cancelled, upstream closure and author set included, so dropping the entry
    // must cancel it.
    private class Entry(
        val job: Job,
        val flow: SharedFlow<Map<NormalizedRelayUrl, Set<HexKey>>>,
    ) {
        var users = 0
        var idleSince = 0L
    }

    private val mutex = Mutex()
    private val entries = HashMap<Key, Entry>()

    fun flow(
        key: Key,
        upstream: () -> Flow<Map<NormalizedRelayUrl, Set<HexKey>>>,
    ): Flow<Map<NormalizedRelayUrl, Set<HexKey>>> =
        flow {
            val entry =
                mutex.withLock {
                    dropIdle()
                    entries
                        .getOrPut(key) {
                            val job = SupervisorJob(rootJob)
                            val scope = CoroutineScope(context + job)
                            Entry(job, upstream().shareIn(scope, SharingStarted.WhileSubscribed(IDLE_MS, 0), replay = 1))
                        }.also { it.users++ }
                }
            try {
                emitAll(entry.flow)
            } finally {
                withContext(NonCancellable) {
                    mutex.withLock {
                        entry.users--
                        if (entry.users == 0) entry.idleSince = TimeUtils.nowMillis()
                    }
                }
            }
        }

    /** How many computations are kept, running or idle. For tests. */
    suspend fun size() = mutex.withLock { entries.size }

    /** How many entries still share. For tests: it must not outgrow [size]. */
    fun sharingCount() = rootJob.children.count { it.isActive }

    // Called under [mutex]. An entry idle past IDLE_MS has stopped computing already; this lets
    // go of its key.
    private fun dropIdle() {
        if (entries.isEmpty()) return
        val now = TimeUtils.nowMillis()
        val iterator = entries.values.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.users == 0 && now - entry.idleSince > IDLE_MS) {
                entry.job.cancel()
                iterator.remove()
            }
        }
    }
}
