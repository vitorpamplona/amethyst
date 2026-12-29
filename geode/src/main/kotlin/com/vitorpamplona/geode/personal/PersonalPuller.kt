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
package com.vitorpamplona.geode.personal

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PagedFetchResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.streamAllPagesFromPoolWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.subscribeEvents
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.CaughtUpResume
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.isDialableFromOthers
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrlOrNull
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Brings the owner's world here from the relays they used before (their kind 10002 on the inbox):
 * mentions of the owner (`#p`) from their read relays, so people who never write here still
 * reach them, and the owner's own posts from their write relays, which is the import of their
 * history. Every event goes through [admit], the same rule a client's publish meets, so nothing
 * gets in this way that couldn't get in directly.
 *
 * A relay seen for the first time is walked back once: all of the owner's posts, and
 * [backfillDays] of mentions. Then each relay keeps a live subscription that resumes where it
 * was after a reconnect, and after a restart from [stateFile]. The relay list is re-read every
 * [checkEveryMs]; this server's own addresses ([own]) are never pulled from.
 */
class PersonalPuller(
    private val owner: HexKey,
    /** Read on every pass: the owner may give the server a domain while it runs. */
    private val own: () -> Set<NormalizedRelayUrl>,
    private val inbox: IEventStore,
    private val client: INostrClient,
    private val admit: suspend (Event) -> Boolean,
    private val stateFile: File?,
    private val backfillDays: Int = 90,
    private val checkEveryMs: Long = 300_000,
    private val retryMs: Long = 60_000,
    /** How long a relay the walk back couldn't finish waits before it is walked again. */
    private val backfillRetryMs: Long = 10 * 60_000,
    /** Which listed relays this server can reach; never the owner's phone-local ones. */
    private val dialable: (NormalizedRelayUrl) -> Boolean = { it.isDialableFromOthers() },
) {
    /** Per relay, the `created_at` it has been caught up to. */
    private val caughtUp = ConcurrentHashMap<NormalizedRelayUrl, Long>()
    private val resume = CaughtUpResume()

    private class Plan(
        val read: Set<NormalizedRelayUrl>,
        val write: Set<NormalizedRelayUrl>,
    ) {
        val relays get() = read + write

        override fun equals(other: Any?) = other is Plan && other.read == read && other.write == write

        override fun hashCode() = read.hashCode() * 31 + write.hashCode()
    }

    fun start(scope: CoroutineScope): Job =
        scope.launch {
            load()
            var plan: Plan? = null
            var running: Job? = null
            while (true) {
                try {
                    val next = plan()
                    if (next != plan) {
                        running?.cancel()
                        plan = next
                        running = launch { run(next) }
                        Log.d(TAG) { "pulling mentions from ${next.read.size} relays and posts from ${next.write.size}" }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "could not read the owner's relay list", e)
                }
                delay(checkEveryMs)
                save()
            }
        }

    private suspend fun plan(): Plan {
        val list =
            inbox
                .query<AdvertisedRelayListEvent>(Filter(kinds = listOf(AdvertisedRelayListEvent.KIND), authors = listOf(owner), limit = 1))
                .maxByOrNull { it.createdAt }
        return Plan(
            read =
                list
                    ?.allReadRelaysNorm()
                    .orEmpty()
                    .filter(dialable)
                    .toSet() - own(),
            write =
                list
                    ?.allWriteRelaysNorm()
                    .orEmpty()
                    .filter(dialable)
                    .toSet() - own(),
        )
    }

    private fun filters(
        relay: NormalizedRelayUrl,
        plan: Plan,
        mentionsSince: Long?,
        postsSince: Long?,
    ) = buildList {
        if (relay in plan.read) add(Filter(tags = mapOf("p" to listOf(owner)), since = mentionsSince))
        if (relay in plan.write) add(Filter(authors = listOf(owner), since = postsSince))
    }

    private suspend fun run(plan: Plan) {
        var missing = backfill(plan.relays.filter { !caughtUp.containsKey(it) }, plan)
        coroutineScope {
            plan.relays.forEach { relay -> launch { tail(relay, plan) } }
            // A relay that was down, or stopped answering, during its walk back is walked again
            // later: the live subscription only brings what is new.
            launch {
                while (missing.isNotEmpty()) {
                    delay(backfillRetryMs)
                    missing = backfill(missing, plan)
                }
            }
        }
    }

    /**
     * Walks [relays] back once: all of the owner's posts and [backfillDays] of mentions. Only a
     * relay that answered to the end counts as caught up; the rest come back, to try again.
     */
    private suspend fun backfill(
        relays: List<NormalizedRelayUrl>,
        plan: Plan,
    ): List<NormalizedRelayUrl> {
        if (relays.isEmpty()) return emptyList()
        val startedAt = TimeUtils.now()
        val walk = relays.associateWith { filters(it, plan, mentionsSince = startedAt - backfillDays * 86_400L, postsSince = null) }
        val finished = ConcurrentHashMap.newKeySet<NormalizedRelayUrl>()
        try {
            val got =
                client.streamAllPagesFromPoolWithHooks(walk, onRelayResult = { relay, result -> if (result.end in ANSWERED) finished.add(relay) }) { _, event -> admit(event) }
            Log.d(TAG) { "backfill took $got events from ${finished.size} of ${relays.size} relays" }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "backfill failed", e)
        }
        finished.forEach { val _ = caughtUp.putIfAbsent(it, startedAt) }
        save()
        return relays.filter { it !in finished }
    }

    /** One relay's live subscription; one relay closing it doesn't end the others'. */
    private suspend fun tail(
        relay: NormalizedRelayUrl,
        plan: Plan,
    ) {
        while (true) {
            val since = caughtUp[relay] ?: TimeUtils.now()
            try {
                // NIP-59 backdates a gift wrap's created_at up to two days, so mentions look that much
                // further back; what was already here is a duplicate the store drops.
                val mentionsSince = since - WRAP_BACKDATE_SECONDS
                client.subscribeEvents(relay, filters(relay, plan, mentionsSince, since), resume).collect { event ->
                    val _ = admit(event)
                    // A cursor says "walked back to here": not for a relay whose walk back is still owed,
                    // or a restart would skip it.
                    if (caughtUp.containsKey(relay)) resume.caughtUpAt(relay)?.let { at -> caughtUp.merge(relay, at) { a, b -> maxOf(a, b) } }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG) { "${relay.url}: ${e.message}" }
            }
            delay(retryMs)
        }
    }

    private fun load() {
        val file = stateFile ?: return
        if (!file.isFile) return
        file.forEachLine { line ->
            val url = line.substringBefore(' ').normalizeRelayUrlOrNull()
            val at = line.substringAfter(' ', "").toLongOrNull()
            if (url != null && at != null) caughtUp[url] = at
        }
    }

    /** Each relay pulled from, and the time it is caught up to (unix seconds). */
    fun cursors(): Map<String, Long> = caughtUp.entries.associate { it.key.url to it.value }

    /** Writes the cursors so a restart resumes instead of walking back again. */
    fun save() {
        val file = stateFile ?: return
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(caughtUp.entries.joinToString("") { "${it.key.url} ${it.value}\n" })
        if (!tmp.renameTo(file)) Log.w(TAG) { "could not write $file" }
    }

    companion object {
        private const val TAG = "PersonalPuller"
        private const val WRAP_BACKDATE_SECONDS = 2 * 86_400L

        /** Walk endings that mean the relay sent everything asked for. */
        private val ANSWERED = setOf(PagedFetchResult.End.DRAINED, PagedFetchResult.End.LIMIT_REACHED, PagedFetchResult.End.UNPAGEABLE)
    }
}
