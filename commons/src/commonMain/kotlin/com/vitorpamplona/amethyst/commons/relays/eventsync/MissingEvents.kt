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
package com.vitorpamplona.amethyst.commons.relays.eventsync

import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.DownloadPace
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.NegentropySyncException
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchByIds
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.negentropySync
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.store.IdAndTime
import com.vitorpamplona.quartz.utils.concurrent.PlatformLock
import com.vitorpamplona.quartz.utils.concurrent.withLock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Downloads what several relays have of a filter and we don't, each event from one relay only.
 *
 * The relays are compared with the local set over NIP-77 side by side, and the first to name an id
 * claims it: the others don't send it again. What a relay claimed and did not deliver (it hung up, or
 * sent something that isn't the event) is asked of the next relay that named it.
 */
class MissingEvents(
    private val client: INostrClient,
    /** How long a relay may be silent. */
    private val idleTimeoutMs: Long,
    private val relaysAtOnce: Int = 8,
) {
    /** What came from one relay, and why it stopped before the end, if it did. */
    class Outcome(
        val delivered: Int,
        val failure: NegentropySyncException?,
    )

    /**
     * Calls [onEvent] once for each event that matches [filter], is not in [local] and passes [accept].
     * The calls come one at a time, on [writer], where they may block: a slow one holds the downloads
     * back and never keeps a relay's timeout from being served.
     */
    suspend fun download(
        relays: Set<NormalizedRelayUrl>,
        filter: Filter,
        local: List<IdAndTime>,
        accept: (NormalizedRelayUrl, Event) -> Boolean,
        writer: CoroutineDispatcher = Dispatchers.IO,
        onEvent: (NormalizedRelayUrl, Event) -> Unit,
    ): Map<NormalizedRelayUrl, Outcome> =
        coroutineScope {
            val claims = Claims(local)
            val arrived = Channel<Pair<NormalizedRelayUrl, Event>>(ARRIVED)
            val writing = launch(writer) { for ((relay, event) in arrived) onEvent(relay, event) }

            /** Whether [event] was the first good copy. */
            suspend fun take(
                relay: NormalizedRelayUrl,
                event: Event,
            ): Boolean {
                if (!accept(relay, event) || !claims.deliver(event.id)) return false
                arrived.send(relay to event)
                return true
            }

            val first =
                eachOf(relays) { relay ->
                    var delivered = 0
                    val failure =
                        try {
                            client.negentropySync(
                                relay = relay,
                                filter = filter,
                                idleTimeoutMs = idleTimeoutMs,
                                localEntries = local,
                                wantId = { claims.claim(it, relay) },
                            ) { if (take(relay, it)) delivered++ }
                            null
                        } catch (e: NegentropySyncException) {
                            e
                        }
                    Outcome(delivered, failure)
                }

            val more = HashMap<NormalizedRelayUrl, Int>()
            val failed = first.filterValues { it.failure != null }.keys
            while (true) {
                val left = claims.passOn(except = failed)
                if (left.isEmpty()) break
                eachOf(left.keys) { relay ->
                    val pace = DownloadPace()
                    var delivered = 0
                    for (batch in left.getValue(relay).chunked(ID_BATCH)) {
                        if (pace.gaveUp) break
                        client.fetchByIds(relay, batch, idleTimeoutMs, reconciledFrom = filter, pace = pace).forEach { if (take(relay, it)) delivered++ }
                    }
                    delivered
                }.forEach { (relay, delivered) -> more[relay] = (more[relay] ?: 0) + delivered }
            }

            arrived.close()
            writing.join()
            first.mapValues { (relay, outcome) -> Outcome(outcome.delivered + (more[relay] ?: 0), outcome.failure) }
        }

    private suspend fun <T> eachOf(
        relays: Set<NormalizedRelayUrl>,
        work: suspend (NormalizedRelayUrl) -> T,
    ): Map<NormalizedRelayUrl, T> =
        coroutineScope {
            val slots = Semaphore(relaysAtOnce)
            relays.map { relay -> async(Dispatchers.Default) { relay to slots.withPermit { work(relay) } } }.awaitAll().toMap()
        }

    /** Which relay is to deliver each id, and which others named it. The relays' reconciles ask from several threads. */
    private class Claims(
        local: List<IdAndTime>,
    ) {
        private class Claim(
            var owner: NormalizedRelayUrl?,
        ) {
            var delivered = false
            var others: Holder? = null
        }

        /** A list by hand: most ids are named by a relay or two, and there can be millions. */
        private class Holder(
            val relay: NormalizedRelayUrl,
            val next: Holder?,
        )

        /**
         * What we have. A sync also asks whether we want an event it looks at to see if the relay named
         * all of its own; claimed, one of ours would be downloaded from the next relay that asks.
         */
        private val ours = CompactIdSet().also { ids -> local.forEach { ids.add(it.id) } }
        private val lock = PlatformLock()
        private val claims = HashMap<HexKey, Claim>()

        /** True when [relay] is the one to download [id] from. */
        fun claim(
            id: HexKey,
            relay: NormalizedRelayUrl,
        ): Boolean {
            if (id in ours) return true
            return lock.withLock {
                val claim = claims[id]
                when {
                    claim == null -> {
                        claims[id] = Claim(relay)
                        true
                    }

                    claim.delivered -> {
                        false
                    }

                    // Named again, by a later pass over the same relay.
                    claim.owner == relay -> {
                        true
                    }

                    else -> {
                        if (generateSequence(claim.others) { it.next }.none { it.relay == relay }) claim.others = Holder(relay, claim.others)
                        false
                    }
                }
            }
        }

        /** False when [id] was delivered before. */
        fun deliver(id: HexKey): Boolean =
            lock.withLock {
                val claim = claims.getOrPut(id) { Claim(null) }
                if (claim.delivered) return@withLock false
                claim.delivered = true
                claim.others = null
                true
            }

        /** Gives every id its owner did not deliver to the next relay that named it, and returns them by that relay. */
        fun passOn(except: Set<NormalizedRelayUrl>): Map<NormalizedRelayUrl, List<HexKey>> =
            lock.withLock {
                val by = HashMap<NormalizedRelayUrl, MutableList<HexKey>>()
                claims.forEach { (id, claim) ->
                    if (claim.delivered) return@forEach
                    var next = claim.others
                    while (next != null && next.relay in except) next = next.next
                    claim.owner = next?.relay
                    claim.others = next?.next
                    if (next != null) by.getOrPut(next.relay) { ArrayList() }.add(id)
                }
                by
            }
    }

    private companion object {
        /** Events between the downloads and the writer. */
        const val ARRIVED = 256

        const val ID_BATCH = 500
    }
}
