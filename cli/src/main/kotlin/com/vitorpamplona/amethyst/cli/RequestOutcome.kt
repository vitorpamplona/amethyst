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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

/** How a [Context.requestOutcome] round trip ended. */
sealed interface RequestOutcome {
    class Reply(
        val event: Event,
    ) : RequestOutcome

    /** No relay took the request: refused, unreachable or not dialable. [acks] says why, per relay. */
    class NotSent(
        val acks: Map<NormalizedRelayUrl, PublishResult>,
    ) : RequestOutcome

    /** Sent, but nothing answered in time: it may still have been acted on. */
    data object TimedOut : RequestOutcome

    companion object {
        /**
         * Sends the request to each of [relays] with [send] and waits for the [reply]. The first
         * reply ends it, whatever relays are still being waited for; without one, every relay's
         * answer goes to [settle].
         */
        suspend fun exchange(
            relays: Set<NormalizedRelayUrl>,
            reply: Deferred<Event>,
            timeoutMs: Long,
            keep: suspend (Event) -> Boolean,
            send: suspend (NormalizedRelayUrl) -> Map<NormalizedRelayUrl, PublishResult>,
        ): RequestOutcome =
            coroutineScope {
                val sending = async { relays.map { relay -> async { send(relay) } }.awaitAll().fold(emptyMap<NormalizedRelayUrl, PublishResult>()) { all, acks -> all + acks } }
                val acks =
                    select {
                        reply.onAwait { emptyMap() }
                        sending.onAwait { it }
                    }
                sending.cancel()
                settle(acks, reply, timeoutMs, keep)
            }

        /**
         * Sorts a published request's relay answers [acks] and its [reply]. A reply that already
         * arrived wins whatever the acks say. Otherwise, when every relay refused it (an `OK false`)
         * or could not be connected to, nobody holds the request: [NotSent]. A silent relay or a
         * dropped socket may still have passed it on, so any other mix waits [timeoutMs] for the
         * reply, which [keep] (verify and store) must accept, and ends [TimedOut] without one.
         */
        suspend fun settle(
            acks: Map<NormalizedRelayUrl, PublishResult>,
            reply: Deferred<Event>,
            timeoutMs: Long,
            keep: suspend (Event) -> Boolean,
        ): RequestOutcome {
            if (!reply.isCompleted && acks.isNotEmpty() && acks.values.all { it.neverDelivered() }) return NotSent(acks)
            val event = withTimeoutOrNull(timeoutMs) { reply.await() } ?: return TimedOut
            return if (keep(event)) Reply(event) else TimedOut
        }

        /** The relay refused it, or no connection was ever made: it cannot hold the request. */
        internal fun PublishResult.neverDelivered() = !accepted && (!isTransportFailure || message.startsWith(PublishResult.CANNOT_CONNECT_PREFIX))
    }
}
