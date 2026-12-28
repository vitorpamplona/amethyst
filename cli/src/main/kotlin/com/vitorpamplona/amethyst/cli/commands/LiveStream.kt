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

import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.UnaskedEvents
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.AuthOutcome
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.authSuccessMark
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.awaitAuthOutcome
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The listener of `amy subscribe`: prints each verified event once, warns about each relay that
 * refuses or can't be reached, and knows when none is left ([over]). A refusal ends a relay's
 * part; a failed connection does not, because the client keeps retrying it. A relay that comes back is
 * asked for what it received meanwhile ([StreamResume]).
 */
internal class LiveStream(
    private val client: INostrClient,
    private val relays: Set<NormalizedRelayUrl>,
    filters: List<Filter>,
    private val scope: CoroutineScope,
    /** `--no-verify`: print an event whose id or signature is wrong too, and say so. */
    private val unverified: Boolean = false,
    /** `--new`: leave out what the relays had stored when the stream began. */
    private val onlyNew: Boolean = false,
    /** `--limit-events`: the stream is over once it printed this many. */
    private val stopAfter: Long? = null,
    private val resume: StreamResume = StreamResume(),
    private val print: (NormalizedRelayUrl, Event) -> Unit = { _, event -> Output.streamed(event) },
) : SubscriptionListener {
    private val lock = Any()
    private val unasked = UnaskedEvents(filters, live = true)
    private val printed = RecentIds(REMEMBERED)
    private var printedCount = 0L
    private val served = mutableSetOf<NormalizedRelayUrl>()
    private val refused = mutableSetOf<NormalizedRelayUrl>()
    private val errors = mutableMapOf<NormalizedRelayUrl, RelayError>()
    private val authMarks = relays.associateWithTo(mutableMapOf()) { client.authSuccessMark(it) }

    /** Completes once nothing more is to come: every relay has turned the subscription down for good, or [stopAfter] events were printed. */
    val over = CompletableDeferred<Unit>()

    /** Whether some relay has answered: sent an event, or said it has no more stored ones. */
    val anyServed: Boolean get() = synchronized(lock) { served.isNotEmpty() }

    /** Whether every relay has failed and none has answered. */
    val allFailed: Boolean get() = synchronized(lock) { served.isEmpty() && errors.keys.containsAll(relays) }

    /** Why each relay did not serve; one that never said a word is a timeout. */
    fun failures(): Map<NormalizedRelayUrl, RelayError> = synchronized(lock) { (relays - served).associateWith { errors[it] ?: RelayError(TIMEOUT, "no answer within --timeout") } }

    override suspend fun onEvent(
        event: Event,
        isLive: Boolean,
        relay: NormalizedRelayUrl,
        forFilters: List<Filter>?,
    ) {
        // A signature says who wrote an event, not that it is what was asked for.
        if (!unasked.asked(relay, event)) return
        answered(relay)
        resume.onEvent(relay, event, isLive)
        if (onlyNew && !resume.isNew(relay, event, isLive)) return
        if (synchronized(lock) { event.id in printed }) return
        // Remembered only once verified: a forged copy must not hide the real event.
        val valid = event.verify()
        if (!valid && !unverified) return
        val last =
            synchronized(lock) {
                if (stopAfter != null && printedCount >= stopAfter) return
                if (!printed.add(event.id)) return
                ++printedCount == stopAfter
            }
        if (!valid) Output.warn("${event.id} from ${relay.url} has a wrong id or signature")
        print(relay, event)
        if (last) over.complete(Unit)
    }

    override fun filtersForSync(
        relay: NormalizedRelayUrl,
        filters: List<Filter>,
    ): List<Filter>? = resume.filtersFor(relay, filters)

    override fun onEose(
        relay: NormalizedRelayUrl,
        forFilters: List<Filter>?,
    ) {
        answered(relay)
        resume.onEose(relay, forFilters)
    }

    private fun answered(relay: NormalizedRelayUrl) =
        synchronized(lock) {
            served += relay
            refused -= relay
            // Said again if it goes away again.
            errors -= relay
        }

    override fun onClosed(
        message: String,
        relay: NormalizedRelayUrl,
        forFilters: List<Filter>?,
    ) {
        when {
            // The relay may open once the client has answered its challenge, which can wait on a person.
            message.startsWith("auth-required:") -> {
                scope.launch {
                    val since = synchronized(lock) { authMarks[relay] ?: 0 }
                    if (client.awaitAuthOutcome(relay, since) == AuthOutcome.AUTHENTICATED) {
                        synchronized(lock) { authMarks[relay] = client.authSuccessMark(relay) }
                    } else {
                        failed(relay, RelayError(AUTH_REQUIRED, message.substringAfter(':').trim()), forGood = true)
                    }
                }
            }

            message.startsWith("rate-limited:") -> {
                failed(relay, RelayError(CLOSED, message), forGood = false)
            }

            else -> {
                failed(relay, RelayError(CLOSED, message), forGood = true)
            }
        }
    }

    override fun onCannotConnect(
        relay: NormalizedRelayUrl,
        message: String,
        forFilters: List<Filter>?,
    ) = failed(relay, RelayError(UNREACHABLE, message), forGood = false)

    private fun failed(
        relay: NormalizedRelayUrl,
        error: RelayError,
        forGood: Boolean,
    ) {
        if (relay !in relays) return
        val (news, noneLeft) =
            synchronized(lock) {
                if (forGood) refused += relay
                (errors.put(relay, error)?.reason != error.reason) to refused.containsAll(relays)
            }
        if (news) Output.warn("${relay.url} ${error.describe()}")
        if (noneLeft) over.complete(Unit)
    }

    private companion object {
        /** Copies of an event reach us within moments of each other, so the last few thousand are enough. */
        const val REMEMBERED = 20_000
    }
}

/** The last [capacity] ids added. */
internal class RecentIds(
    private val capacity: Int,
) {
    private val ids = LinkedHashSet<HexKey>()

    operator fun contains(id: HexKey) = id in ids

    /** False when [id] was already there. */
    fun add(id: HexKey): Boolean {
        if (!ids.add(id)) return false
        if (ids.size > capacity) ids.remove(ids.first())
        return true
    }
}
