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
package com.vitorpamplona.amethyst.commons.relayClient

import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * Lets the next publish or reconnect dial [relays] at once, those that are down: the user asked to
 * try them again, so what they failed before no longer counts. Every other relay keeps its wait.
 */
fun INostrClient.forgiveDials(
    relays: Set<NormalizedRelayUrl>,
    parking: RelayDialParking?,
) {
    val down = relays - connectedRelaysFlow().value
    if (down.isEmpty()) return
    parking?.clear { it in down }
    down.forEach { resetBackoff(it) }
}

/**
 * Keeps the relays that keep failing to dial off the network for a while, by url, for the life
 * of the app.
 *
 * The home feed's outbox subscriptions name every followed user's write relays, and for a large
 * follow list most of them are gone. On the desktop, logged in read-only as such an account, 388
 * of the 594 relays dialed in the first twelve minutes never opened once and took 2,386 of the
 * 2,918 dials, nearly all through Tor. Quartz backs a failing relay off per relay client: from
 * 1 s, doubling to a five-minute ceiling, so nine dials each in the first eight minutes, then one
 * every five minutes for good, in waves, since they all started together. A relay client also
 * lives only while something wants the relay: the next subscription naming a relay the pool
 * dropped gets a new client, which starts over at 1 s and dials at once. On iOS each failure also
 * costs a C++ exception unwind in the Darwin socket stack.
 *
 * This holds a verdict by url, across clients. The first failure parks nothing (quartz's backoff
 * covers a blip, [FREE_FAILURES]); from the second in a row a relay is parked for
 * [FIRST_PARK_MS], doubling with each further failure up to [MAX_PARK_MS]. A dead domain, a Tor
 * "host unreachable" or a refused upgrade parks it for [DEAD_PARK_MS] at once, as quartz's own
 * client does, and doubles from there. One open connection forgives it. A parked relay is held back
 * the way Tor-routed relays are while Tor starts ([canDial] gates the [wrap]ped builder): no
 * socket, no failure, no backoff growth; the relay client dials it on a reconnect pass after the
 * parking ends (the next subscription change, or the client's keep-alive sweep, a minute at most).
 * [clear] forgives every relay at once, for the same events that clear quartz's backoffs: a new
 * network, a new Tor or clear transport, a return from the background.
 *
 * Install it on both ends of the app's pool: [wrap] around its socket builder, and [attach] on the
 * client, whose connection events feed it. Never on the builder the host hands to crawls and to the
 * user's own checks (Checkup, relay console): those must reach a failing relay, and they show a
 * builder that won't dial as "Waiting for Tor".
 */
class RelayDialParking(
    private val nowMs: () -> Long = { TimeUtils.nowMillis() },
) {
    private class Record {
        /** Failed dials in a row. */
        var failures = 0

        var parkedUntilMs = 0L

        /** True between a dial starting and its outcome; a failure after an open is a drop, not a failed dial. */
        var dialing = false
    }

    private val lock = KmpLock()
    private val records = HashMap<NormalizedRelayUrl, Record>()

    /** The relays that opened at least once in this run. Under [lock]. */
    private val opened = HashSet<NormalizedRelayUrl>()

    /** The relays that failed and never opened in this run; [clear] keeps them. Under [lock]. */
    private val neverOpened = HashSet<NormalizedRelayUrl>()

    /** False while [url] is parked. */
    fun canDial(url: NormalizedRelayUrl): Boolean = msUntilDial(url) == 0L

    /**
     * Whether [url] is worth betting a scarce connection on: not parked, nor only ever seen failing.
     * Unless no relay opened yet, when their failures say nothing about them.
     */
    fun isGoodBet(url: NormalizedRelayUrl): Boolean = canDial(url) && lock.withLock { opened.isEmpty() || url !in neverOpened }

    /** How long [url] stays parked, 0 when it may dial. */
    fun msUntilDial(url: NormalizedRelayUrl): Long {
        val until = lock.withLock { records[url]?.parkedUntilMs } ?: return 0L
        return (until - nowMs()).coerceAtLeast(0L)
    }

    /** A dial to [url] started. */
    fun dialStarted(url: NormalizedRelayUrl) {
        lock.withLock { records.getOrPut(url) { Record() }.dialing = true }
    }

    /** [url] opened: whatever it failed before is forgiven. */
    fun dialOpened(url: NormalizedRelayUrl) {
        lock.withLock {
            records.remove(url)
            opened.add(url)
            neverOpened.remove(url)
        }
    }

    /** A dial to [url] failed with the relay client's [errorMessage]. */
    fun dialFailed(
        url: NormalizedRelayUrl,
        errorMessage: String,
    ) {
        val parkMs =
            lock.withLock {
                val record = records.getOrPut(url) { Record() }
                record.dialing = false
                if (url !in opened) neverOpened.add(url)
                record.failures++
                val parkMs = parkMsFor(record.failures, isDeadFailure(errorMessage))
                record.parkedUntilMs = if (parkMs > 0) nowMs() + parkMs else 0L
                parkMs
            }
        if (parkMs > 0) Log.d(TAG) { "${url.url} parked for ${parkMs / 1000} s: $errorMessage" }
    }

    /** Forgets every relay's failures: they were measured on a network or a transport that is gone. */
    fun clear() {
        lock.withLock { records.clear() }
    }

    /** Forgets the failures of the relays that match [which]. */
    fun clear(which: (NormalizedRelayUrl) -> Boolean) {
        lock.withLock { records.keys.removeAll(which) }
    }

    /**
     * Forgets the failures of the relays that match [which] and have opened before in this run:
     * after new circuits, those failed on the dead ones. A relay that never opened says nothing
     * about the circuits (most are simply gone), so it keeps its parking, unless no relay has
     * opened at all yet (a start on dead circuits), when every match is forgiven.
     */
    fun clearProven(which: (NormalizedRelayUrl) -> Boolean) {
        lock.withLock {
            val anyOpened = opened.isNotEmpty()
            records.keys.removeAll { which(it) && (!anyOpened || it in opened) }
        }
    }

    /** [inner], with its dials gated on [canDial]. */
    fun wrap(inner: WebsocketBuilder): WebsocketBuilder =
        object : WebsocketBuilder {
            override fun build(
                url: NormalizedRelayUrl,
                out: WebSocketListener,
            ): WebSocket = inner.build(url, out)

            override fun canConnect(url: NormalizedRelayUrl) = canDial(url) && inner.canConnect(url)
        }

    private val listener =
        object : RelayConnectionListener {
            override fun onConnecting(relay: IRelayClient) = dialStarted(relay.url)

            override fun onConnected(
                relay: IRelayClient,
                pingMillis: Int,
                compressed: Boolean,
            ) = dialOpened(relay.url)

            override fun onCannotConnect(
                relay: IRelayClient,
                errorMessage: String,
            ) {
                // A relay that opened and then dropped had no record left (dialOpened removed
                // it): that is a drop for quartz's own backoff, not a failed dial.
                val wasDialing = lock.withLock { records[relay.url]?.dialing == true }
                if (wasDialing) dialFailed(relay.url, errorMessage)
            }
        }

    /** Feeds this from [client]'s connection events. */
    fun attach(client: INostrClient) {
        client.addConnectionListener(listener)
    }

    fun detach(client: INostrClient) {
        client.removeConnectionListener(listener)
    }

    companion object {
        private const val TAG = "RelayDialParking"

        /** Failed dials in a row that park nothing: quartz's per-client backoff covers a blip. */
        const val FREE_FAILURES = 1

        const val FIRST_PARK_MS = 2 * 60_000L

        /** The ceiling of a relay that keeps failing; a transport change or a return to the app forgives it sooner. */
        const val MAX_PARK_MS = 30 * 60_000L

        /** Where a relay that is gone (no such domain, a Tor host unreachable, a refused upgrade) starts doubling. */
        const val DEAD_PARK_MS = 5 * 60_000L

        internal fun parkMsFor(
            failures: Int,
            dead: Boolean,
        ): Long {
            // A relay that is gone starts at the long wait and doubles from there; any other
            // failure is free once, then starts at FIRST_PARK_MS. Doublings are capped before the
            // shift so it cannot overflow.
            val (base, doublings) =
                if (dead) {
                    DEAD_PARK_MS to failures - 1
                } else {
                    if (failures <= FREE_FAILURES) return 0L
                    FIRST_PARK_MS to failures - FREE_FAILURES - 1
                }
            return (base shl doublings.coerceIn(0, 20)).coerceAtMost(MAX_PARK_MS)
        }

        /**
         * The failures quartz's relay client itself parks for five minutes, read off the message
         * it reports (it appends the exception's type so listeners can classify them): an HTTP
         * answer to the upgrade, a name that does not resolve (unless the resolver timed out), a
         * host unreachable (Tor's SOCKS reply 4), and a dial that threw before it had a socket.
         */
        internal fun isDeadFailure(errorMessage: String): Boolean =
            errorMessage.startsWith("Server Misconfigured.") ||
                errorMessage.startsWith("Error when trying to connect:") ||
                errorMessage.contains("Host unreachable") ||
                (
                    errorMessage.contains("(UnknownHostException)") &&
                        !errorMessage.contains("Temporary failure in name resolution", ignoreCase = true)
                )
    }
}
