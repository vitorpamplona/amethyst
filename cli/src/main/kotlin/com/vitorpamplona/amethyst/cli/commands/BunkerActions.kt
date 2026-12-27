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
import com.vitorpamplona.amethyst.cli.printable
import com.vitorpamplona.amethyst.cli.printableUrl
import com.vitorpamplona.amethyst.commons.connectedApps.signers.AppSignerPolicy
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46PairedClient
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46SignerState
import com.vitorpamplona.quartz.nip46RemoteSigner.NostrConnectURI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * What can be done to an account's bunker besides running it, by the process that holds its
 * [BunkerSocket]: the running bunker for whoever asks over the socket, or the verb itself when none
 * runs. One at a time.
 */
class BunkerActions(
    private val ctx: Context,
    private val state: Nip46SignerState,
    /** Whether this process is serving: without it an offer can't be answered. */
    private val serving: Boolean,
) {
    private val oneAtATime = Mutex()

    suspend fun handle(
        method: String,
        params: List<String>,
    ): BunkerSocket.Reply =
        oneAtATime.withLock {
            when (method) {
                CONNECT -> params.singleOrNull()?.let { connect(it) } ?: malformed(method)
                CLIENTS -> BunkerSocket.Reply.ok(mapOf("clients" to state.pairedClients().map(::toJson)))
                FORGET -> forget(params.toSet())
                FORGET_ALL -> forget(state.pairedClients().mapTo(LinkedHashSet()) { it.pubKey })
                ROTATE_SECRET -> rotate(address = false)
                ROTATE_ADDRESS -> rotate(address = true)
                URI -> BunkerSocket.Reply.ok(address())
                else -> BunkerSocket.Reply.failed("bad_args", "the running bunker does not know \"$method\"; it may be an older amy")
            }
        }

    private fun malformed(method: String) = BunkerSocket.Reply.failed("bad_args", "malformed $method request")

    fun toJson(client: Nip46PairedClient): Map<String, Any?> =
        mapOf(
            "pubkey" to client.pubKey,
            "name" to client.info.name?.let { printable(it) },
            "url" to client.info.url?.let(::printableUrl),
            "relays" to client.info.relays.toList(),
            "policy" to policyName(client.policy),
            "last_used" to client.lastUsedAt,
        ) + if (client.opDecisions.isEmpty()) emptyMap() else mapOf("operations" to client.opDecisions.mapValues { it.value.name.lowercase() })

    private fun policyName(policy: AppSignerPolicy) = policy.name.lowercase()

    /** The address and its parts, under the keys `amy bunker` starts with. */
    fun address(): Map<String, Any?> {
        val uri = state.bunkerUri()
        val parsed = NostrConnectURI.parseBunker(uri)
        return mapOf(
            "bunker_uri" to uri,
            "pubkey" to ctx.identity.pubKeyHex,
            "transport_pubkey" to parsed?.remoteSignerPubKey,
            "relays" to state.homeRelays().map { it.url },
            "secret" to parsed?.secret,
        )
    }

    private suspend fun forget(clients: Set<String>): BunkerSocket.Reply {
        val paired = state.pairedClients().mapTo(HashSet()) { it.pubKey }
        val (known, unknown) = clients.partition { it in paired }
        if (known.isEmpty() && unknown.isNotEmpty()) return BunkerSocket.Reply.failed("not_found", "not paired with this bunker: ${unknown.joinToString()}")
        known.forEach { state.forgetClient(it) }
        return BunkerSocket.Reply.ok(mapOf("forgotten" to known, "not_paired" to unknown))
    }

    private suspend fun rotate(address: Boolean): BunkerSocket.Reply {
        if (address) state.rotateAddress() else state.regenerateSecret()
        // Before it is told: a new address that is gone after a restart is worse than the old one.
        saveKeys()?.let { return BunkerSocket.Reply.failed("runtime", it) }
        return BunkerSocket.Reply.ok(address() + ("rotated" to if (address) "address" else "secret"))
    }

    /** Pairs the app behind a `nostrconnect://` [uri], from another amy run, and answers it. */
    private suspend fun connect(uri: String): BunkerSocket.Reply {
        if (!serving) return BunkerSocket.Reply.failed("not_running", "no bunker is running to answer the offer")
        val offer = NostrConnect.parseOffer(uri) ?: return BunkerSocket.Reply.failed("bad_args", "not a valid nostrconnect:// uri")
        return BunkerRelays(ctx.client, offer.relays)
            .use { connect(uri, offer, it) }
            .also { if (it.error == null) System.err.println("[bunker] paired with ${BunkerLog.nameOf(offer.clientPubkey, nameOf(offer.clientPubkey))}, handed over by `amy bunker connect`") }
    }

    private suspend fun nameOf(client: String) =
        state
            .pairedClients()
            .firstOrNull { it.pubKey == client }
            ?.info
            ?.name

    /** Pairs the app behind [offer], reached on [reach], and answers it. */
    suspend fun connect(
        uri: String,
        offer: NostrConnect.Offer,
        reach: BunkerRelays,
    ): BunkerSocket.Reply {
        state.expectOfferOn(offer.relays)
        // Before the pairing is kept: an app that can't be answered is not paired.
        if (!reach.await()) return reach.unreachable()
        return when (val result = state.connectViaNostrConnect(uri)) {
            is Nip46SignerState.ConnectResult.Connected -> {
                BunkerSocket.Reply.ok(
                    mapOf(
                        "connected_to" to offer.clientPubkey,
                        "pubkey" to ctx.identity.pubKeyHex,
                        "relays" to offer.relays.map { it.url },
                        "requested_perms" to offer.perms,
                    ) + reach.json(),
                )
            }

            Nip46SignerState.ConnectResult.Declined -> {
                BunkerSocket.Reply.failed("declined", "the connection was declined")
            }

            Nip46SignerState.ConnectResult.InvalidUri -> {
                BunkerSocket.Reply.failed("bad_args", "not a valid nostrconnect:// uri")
            }

            Nip46SignerState.ConnectResult.NoRelays -> {
                BunkerSocket.Reply.failed("bad_args", "nostrconnect uri carries no relay")
            }

            Nip46SignerState.ConnectResult.NotWriteable -> {
                BunkerSocket.Reply.failed("read_only", "this account cannot sign")
            }

            is Nip46SignerState.ConnectResult.Failed -> {
                BunkerSocket.Reply.failed("signer_error", "the pairing failed: ${printable(result.reason, 300)}")
            }
        }
    }

    /**
     * Saves the account's bunker secret and transport key, minted if it has none. Why they can't be
     * kept, or null: the address would then be good for this run only, and its owner would not know.
     */
    suspend fun saveKeys(): String? {
        state.ensureKeys()
        return try {
            ctx.graph.platform.saveAccountSettings(state.settings)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            "could not save the bunker's secret and transport key: ${e.message}"
        }
    }

    companion object {
        const val CONNECT = "connect"
        const val CLIENTS = "clients"
        const val FORGET = "forget"
        const val FORGET_ALL = "forget_all"
        const val ROTATE_SECRET = "rotate_secret"
        const val ROTATE_ADDRESS = "rotate_address"
        const val URI = "uri"
    }
}
