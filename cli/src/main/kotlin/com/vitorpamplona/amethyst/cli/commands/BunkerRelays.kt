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

import com.vitorpamplona.amethyst.cli.BunkerRelayAuth
import com.vitorpamplona.amethyst.cli.LocalOnly
import com.vitorpamplona.amethyst.cli.printable
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.NoticeMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.OkMessage
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * Which of a bunker's relays it can be reached on. Clients answer its address at once and relays keep
 * no kind-24133 event, so an address naming relays amy is not connected to is one nobody can use.
 *
 * Holds every relay's connection open while in use, and says on stderr when one is lost or back.
 */
class BunkerRelays(
    private val client: INostrClient,
    val relays: Set<NormalizedRelayUrl>,
    private val anyTimeoutMs: Long = 10_000,
    private val restTimeoutMs: Long = 2_000,
    private val log: (String) -> Unit = { System.err.println("[bunker] $it") },
) : RelayConnectionListener,
    AutoCloseable {
    private val reasons = ConcurrentHashMap<NormalizedRelayUrl, String>()

    /** Lost since they were connected, so each loss and return is said once. */
    private val lost = ConcurrentHashMap.newKeySet<NormalizedRelayUrl>()

    /** Whether [await] took a hold on the connections, for [close] to give back. */
    private var holding = false

    val connected: Set<NormalizedRelayUrl> get() = relays intersect client.connectedRelaysFlow().value

    /** Each relay that is not connected, and why. */
    val failed: Map<NormalizedRelayUrl, String> get() = (relays - connected).associateWith(::reasonOf)

    private fun reasonOf(relay: NormalizedRelayUrl) =
        when {
            !LocalOnly.allowsRelay(relay) -> "refused: ${LocalOnly.ENV} is set and it is not on this machine or its private network"
            else -> reasons[relay] ?: "not connected in time"
        }

    /**
     * Dials the relays and waits for one of them, then a moment for the others. False when there is
     * none ([unreachable]).
     */
    suspend fun await(): Boolean {
        client.addConnectionListener(this)
        relays.forEach(client::keepConnected)
        holding = true
        client.connect()

        val dialable = relays.filterTo(HashSet()) { LocalOnly.allowsRelay(it) }
        val open = client.connectedRelaysFlow()
        if (dialable.isNotEmpty()) withTimeoutOrNull(anyTimeoutMs) { open.first { up -> dialable.any { it in up } } }
        if (connected.isEmpty()) return false
        withTimeoutOrNull(restTimeoutMs) { open.first { it.containsAll(dialable) } }
        log("connected to ${connected.joinToString { it.url }}")
        failed.forEach { (relay, reason) -> log("not connected to ${relay.url}: $reason") }
        return true
    }

    /** What to answer after an [await] that found no relay. */
    fun unreachable(): BunkerSocket.Reply = BunkerSocket.Reply.failed("relays_unreachable", "none of the bunker's relays could be reached, so no client could reach it", mapOf("failed_relays" to failedJson()))

    /** The JSON keys that say what [await] found. */
    fun json(): Map<String, Any?> = mapOf("connected_relays" to connected.map { it.url }, "failed_relays" to failedJson())

    private fun failedJson() = failed.map { (relay, reason) -> mapOf("relay" to relay.url, "reason" to reason) }

    override fun onCannotConnect(
        relay: IRelayClient,
        errorMessage: String,
    ) {
        if (relay.url in relays) reasons[relay.url] = errorMessage
    }

    override suspend fun onIncomingMessage(
        relay: IRelayClient,
        msgStr: String,
        msg: Message,
    ) {
        if (relay.url !in relays) return
        when (msg) {
            is NoticeMessage -> {
                log("${relay.url.url} says: ${printable(msg.message, 200)}")
            }

            // A login asked for is given, and the answer sent again.
            is OkMessage -> {
                if (!msg.success && !BunkerRelayAuth.isAuthRefusal(msg)) log("${relay.url.url} refused an answer: ${printable(msg.message, 200)}")
            }

            else -> {}
        }
    }

    override fun onDisconnected(relay: IRelayClient) {
        if (relay.url in relays && lost.add(relay.url)) log("lost ${relay.url.url}; reconnecting")
    }

    override fun onConnected(
        relay: IRelayClient,
        pingMillis: Int,
        compressed: Boolean,
    ) {
        if (lost.remove(relay.url)) log("back on ${relay.url.url}")
    }

    override fun close() {
        if (!holding) return
        holding = false
        client.removeConnectionListener(this)
        relays.forEach(client::releaseConnection)
    }
}
