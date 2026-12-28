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

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.DONE_REASON_EOSE
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.FetchAllResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.collections.immutable.persistentHashSetOf
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * When everything asked of relays inside this coroutine must be over. A [fetchAllBounded] running then
 * gives what it has so far, and a later one asks nothing, so the caller still gets to answer with it.
 */
class FetchDeadline private constructor(
    private val end: TimeMark,
) : AbstractCoroutineContextElement(FetchDeadline) {
    constructor(within: Duration) : this(TimeSource.Monotonic.markNow() + within)

    val left: Duration get() = (-end.elapsedNow()).coerceAtLeast(Duration.ZERO)

    companion object Key : CoroutineContext.Key<FetchDeadline>
}

/** Whether a relay asked for [this] may answer with [event]. A NIP-50 `search` can't be checked here; every other field is. */
fun List<Filter>.asksFor(event: Event): Boolean = any { it.match(event) }

/** How many idle windows a fetch may take altogether. */
const val FETCH_CEILING_WINDOWS = 10

/**
 * [fetchAllWithHooks] for relays that can't be trusted to answer what was asked, or to stop:
 *
 * - An event its relay was not asked for is dropped before [onEvent] sees it: a valid signature says who
 *   wrote an event, not that it is the one that was named. So is a repeat from the same relay.
 * - A relay that sent as many events as its filters' limits allow is done, whether it says so or not.
 * - It ends after [FETCH_CEILING_WINDOWS] times [idleTimeoutMs], or at the [FetchDeadline] around it when
 *   that is sooner, with what arrived; the relays not done by then are in [FetchAllResult.stalled].
 *
 * [onEvent] is not interrupted while it stores an event.
 */
suspend fun INostrClient.fetchAllBounded(
    filters: Map<NormalizedRelayUrl, List<Filter>>,
    idleTimeoutMs: Long,
    pendingOnAuthRequired: Boolean = true,
    onEvent: suspend (relay: NormalizedRelayUrl, event: Event) -> Boolean,
): FetchAllResult {
    val left = currentCoroutineContext()[FetchDeadline]?.left ?: Duration.INFINITE
    val ceiling = minOf(idleTimeoutMs.milliseconds * FETCH_CEILING_WINDOWS, left)
    // Read by the relays' threads, written by this coroutine only.
    val seen = filters.keys.associateWith { MutableStateFlow(persistentHashSetOf<HexKey>()) }
    val client = EndingsClient(this) { relay, event -> filters[relay]?.asksFor(event) == true && event.id !in seen.getValue(relay).value }
    val accepted = mutableListOf<Pair<NormalizedRelayUrl, Event>>()
    val most = filters.mapValues { (_, asked) -> asked.mostEvents() }

    val finished =
        withTimeoutOrNull(ceiling) {
            client.fetchAllWithHooks(filters, idleTimeoutMs, pendingOnAuthRequired = pendingOnAuthRequired) { relay, event ->
                val ids = seen.getValue(relay)
                when {
                    ids.value.size >= (most[relay] ?: Int.MAX_VALUE) || event.id in ids.value -> {
                        false
                    }

                    !withContext(NonCancellable) { onEvent(relay, event) } -> {
                        false
                    }

                    else -> {
                        // Only once accepted: a forged copy must not hide the real event.
                        ids.update { it.adding(event.id) }
                        accepted.add(relay to event)
                        if (ids.value.size == most[relay]) client.end(relay)
                        true
                    }
                }
            }
        }
    if (finished != null) return finished
    val endings = client.endings.value
    return FetchAllResult(accepted.toList(), endings, filters.keys - endings.keys)
}

/** The most events these filters can be answered with, or null when one of them has no limit. */
private fun List<Filter>.mostEvents(): Int? {
    var most = 0L
    for (filter in this) most += filter.limit ?: return null
    return most.takeIf { it in 1..Int.MAX_VALUE }?.toInt()
}

/**
 * Knows how each relay ended the fetch, which [fetchAllWithHooks] only tells when it is not cancelled, and can
 * [end] one early.
 */
private class EndingsClient(
    private val client: INostrClient,
    /** What is passed on. The rest is dropped as it arrives, so that noise does not keep the idle window open. */
    private val wants: (NormalizedRelayUrl, Event) -> Boolean,
) : INostrClient by client {
    val endings = MutableStateFlow<Map<NormalizedRelayUrl, String>>(emptyMap())
    private val listeners = MutableStateFlow<Map<NormalizedRelayUrl, SubscriptionListener>>(emptyMap())

    /** Takes [relay] as done, as if it had said that it has no more. */
    fun end(relay: NormalizedRelayUrl) {
        listeners.value[relay]?.onEose(relay, null)
    }

    override fun subscribe(
        subId: String,
        filters: Map<NormalizedRelayUrl, List<Filter>>,
        listener: SubscriptionListener?,
    ) {
        if (listener == null) return client.subscribe(subId, filters, null)
        val telling = Telling(listener)
        listeners.update { it + filters.keys.associateWith { telling } }
        // A relay asked again, at a lower limit, has not ended yet.
        endings.update { it - filters.keys }
        client.subscribe(subId, filters, telling)
    }

    private inner class Telling(
        private val listener: SubscriptionListener,
    ) : SubscriptionListener by listener {
        override suspend fun onEvent(
            event: Event,
            isLive: Boolean,
            relay: NormalizedRelayUrl,
            forFilters: List<Filter>?,
        ) {
            if (wants(relay, event)) listener.onEvent(event, isLive, relay, forFilters)
        }

        override fun onEose(
            relay: NormalizedRelayUrl,
            forFilters: List<Filter>?,
        ) {
            endings.update { it + (relay to DONE_REASON_EOSE) }
            listener.onEose(relay, forFilters)
        }

        override fun onEose(
            relay: NormalizedRelayUrl,
            forFilters: List<Filter>?,
            hints: List<String>?,
        ) = onEose(relay, forFilters)

        override fun onClosed(
            message: String,
            relay: NormalizedRelayUrl,
            forFilters: List<Filter>?,
        ) {
            // An `auth-required` may still be answered: until the fetch gives up on it, it is no ending.
            if (!message.startsWith("auth-required:")) endings.update { it + (relay to "closed:$message") }
            listener.onClosed(message, relay, forFilters)
        }

        override fun onClosed(
            message: String,
            relay: NormalizedRelayUrl,
            forFilters: List<Filter>?,
            params: String?,
        ) = onClosed(message, relay, forFilters)

        override fun onCannotConnect(
            relay: NormalizedRelayUrl,
            message: String,
            forFilters: List<Filter>?,
        ) {
            endings.update { it + (relay to "cannot:$message") }
            listener.onCannotConnect(relay, message, forFilters)
        }
    }
}
