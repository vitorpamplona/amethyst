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
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.Nip46PermissionAuthorizer
import com.vitorpamplona.amethyst.commons.connectedApps.signers.AppSignerPolicy
import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrOpDecision
import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrSignerOp
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46PairedClient
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46SignerState
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip46RemoteSigner.NostrConnectURI
import com.vitorpamplona.quartz.utils.TimeUtils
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
                CLIENTS -> BunkerSocket.Reply.ok(state.pairedClients().map { toJson(it) }.let { mapOf("count" to it.size, "clients" to it) })
                FORGET -> forget(params.toSet())
                FORGET_ALL -> forget(state.pairedClients().mapTo(LinkedHashSet()) { it.pubKey })
                TRUST -> if (params.size == 2) trust(params[0], params[1]) else malformed(method)
                DECIDE -> if (params.size >= 4) decide(params[0], params[1], params[2], params.drop(3)) else malformed(method)
                RESET -> if (params.isNotEmpty()) reset(params[0], params.drop(1)) else malformed(method)
                ROTATE_SECRET -> rotate(address = false)
                ROTATE_ADDRESS -> rotate(address = true)
                URI -> BunkerSocket.Reply.ok(address())
                URI_OFFLINE -> savedAddress()
                else -> BunkerSocket.Reply.failed("bad_args", "the running bunker does not know \"$method\"; it may be an older amy")
            }
        }

    private fun malformed(method: String) = BunkerSocket.Reply.failed("bad_args", "malformed $method request")

    /** `policy` and `operations` are the ledger's own names; `trust` and `overrides` the words `bunker trust` and `allow` take. */
    private suspend fun toJson(client: Nip46PairedClient): Map<String, Any?> {
        val overrides = overridesOf(client)
        return mapOf(
            "pubkey" to client.pubKey,
            "npub" to NPub.create(client.pubKey),
            "name" to client.info.name?.let { printable(it) },
            "url" to client.info.url?.let(::printableUrl),
            "relays" to client.info.relays.toList(),
            "policy" to policyName(client.policy),
            "trust" to SignerGate.levelName(client.policy),
            "last_used" to client.lastUsedAt,
            "overrides" to overrides.map { mapOf("op" to opName(it.op), "decision" to it.decision.name.lowercase(), "expires_at" to it.expiresAt) },
        ) + if (overrides.isEmpty()) emptyMap() else mapOf("operations" to overrides.associate { it.op.key to it.decision.name.lowercase() })
    }

    private class Override(
        val op: NostrSignerOp,
        val decision: NostrOpDecision,
        val expiresAt: Long?,
    )

    /** What was decided for single operations and still holds. */
    private suspend fun overridesOf(client: Nip46PairedClient): List<Override> {
        val now = TimeUtils.now()
        return client.opDecisions.mapNotNull { (key, decision) ->
            val op = NostrSignerOp.fromKey(key) ?: return@mapNotNull null
            val expiresAt = state.ledger.store.loadOpExpiry(coordinateOf(client), op)
            if (expiresAt != null && expiresAt < now) null else Override(op, decision, expiresAt)
        }
    }

    private fun opName(op: NostrSignerOp): String = if (op is NostrSignerOp.SignKind) "sign_event:${op.kind}" else op.key

    private fun coordinateOf(client: Nip46PairedClient) = Nip46PermissionAuthorizer.coordinateFor(state.signer.pubKey, client.pubKey)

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

    /** The paired clients [ref] names: a whole key, or a prefix of one that is not too short. */
    private fun matching(
        paired: List<Nip46PairedClient>,
        ref: String,
    ) = if (ref.length < BunkerRunOptions.MIN_KEY_PREFIX) emptyList() else paired.filter { it.pubKey.startsWith(ref) }

    private fun ambiguous(
        ref: String,
        fits: Int,
    ) = BunkerSocket.Reply.failed("ambiguous", "'$ref' fits $fits paired clients; give more of the key")

    private fun notPaired(refs: List<String>) = BunkerSocket.Reply.failed("not_found", "not paired with this bunker: ${refs.joinToString()}")

    private suspend fun forget(clients: Set<String>): BunkerSocket.Reply {
        val paired = state.pairedClients()
        val found = clients.associateWith { matching(paired, it) }
        // Nothing is forgotten when one of them could be another client.
        found.entries.firstOrNull { it.value.size > 1 }?.let { return ambiguous(it.key, it.value.size) }
        val unknown = found.filterValues { it.isEmpty() }.keys.toList()
        val known =
            found.values
                .flatten()
                .map { it.pubKey }
                .distinct()
        if (known.isEmpty() && unknown.isNotEmpty()) return notPaired(unknown)
        known.forEach { state.forgetClient(it) }
        return BunkerSocket.Reply.ok(mapOf("forgotten" to known, "not_paired" to unknown))
    }

    /** Runs [change] on the ledger record of the one client [ref] names, and answers with that client as it is after. */
    private suspend fun edit(
        ref: String,
        change: suspend (coordinate: String) -> Unit,
    ): BunkerSocket.Reply {
        val found = matching(state.pairedClients(), ref)
        val client = found.singleOrNull() ?: return if (found.isEmpty()) notPaired(listOf(ref)) else ambiguous(ref, found.size)
        change(coordinateOf(client))
        return state.pairedClients().firstOrNull { it.pubKey == client.pubKey }?.let { BunkerSocket.Reply.ok(toJson(it)) } ?: notPaired(listOf(ref))
    }

    private suspend fun trust(
        ref: String,
        level: String,
    ): BunkerSocket.Reply {
        val policy = SignerGate.trustLevel(level)
        return edit(ref) { state.ledger.setPolicy(it, policy) }
    }

    private suspend fun decide(
        ref: String,
        decision: String,
        until: String,
        keys: List<String>,
    ): BunkerSocket.Reply {
        val verdict = DECISIONS[decision] ?: return malformed(DECIDE)
        val expiresAt = if (until.isEmpty()) null else until.toLongOrNull() ?: return malformed(DECIDE)
        val ops = opsOf(keys) ?: return malformed(DECIDE)
        return edit(ref) { coordinate ->
            for (op in ops) {
                // An expiry left by an earlier timed allow would end this one too.
                state.ledger.revokeOpDecision(coordinate, op)
                if (expiresAt != null) {
                    state.ledger.setTimedOpDecision(coordinate, op, verdict, expiresAt)
                } else {
                    state.ledger.setOpDecision(coordinate, op, verdict)
                }
            }
        }
    }

    /** Drops the overrides for [keys], or all of them when it names none. */
    private suspend fun reset(
        ref: String,
        keys: List<String>,
    ): BunkerSocket.Reply {
        val ops = opsOf(keys) ?: return malformed(RESET)
        return edit(ref) { coordinate ->
            val dropped =
                ops.ifEmpty {
                    state.ledger.store
                        .allOpDecisions(coordinate)
                        .keys
                        .mapNotNull { NostrSignerOp.fromKey(it) }
                }
            dropped.forEach { state.ledger.revokeOpDecision(coordinate, it) }
        }
    }

    /** [keys] as operations, or null when one of them is none. */
    private fun opsOf(keys: List<String>): List<NostrSignerOp>? = keys.map { NostrSignerOp.fromKey(it) ?: return null }

    private suspend fun rotate(address: Boolean): BunkerSocket.Reply {
        if (address) state.rotateAddress() else state.regenerateSecret()
        // Before it is told: a new address that is gone after a restart is worse than the old one.
        saveKeys()?.let { return BunkerSocket.Reply.failed("runtime", it) }
        return BunkerSocket.Reply.ok(address() + ("rotated" to if (address) "address" else "secret"))
    }

    /** The address, with its keys saved: the next `amy bunker` then serves the one printed here. */
    private suspend fun savedAddress(): BunkerSocket.Reply = saveKeys()?.let { BunkerSocket.Reply.failed("runtime", it) } ?: BunkerSocket.Reply.ok(address())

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
        // The parameters each takes are after it; a client is its key, or a prefix that fits one.
        const val CONNECT = "connect"
        const val CLIENTS = "clients"
        const val FORGET = "forget"
        const val FORGET_ALL = "forget_all"

        /** Client, level. */
        const val TRUST = "trust"

        /** Client, `allow` or `deny`, unix seconds it ends at (empty: never), then each operation's key. */
        const val DECIDE = "decide"

        /** Client, then the operations' keys; none for all. */
        const val RESET = "reset"
        const val ALLOW = "allow"
        const val DENY = "deny"
        private val DECISIONS = mapOf(ALLOW to NostrOpDecision.ALLOW, DENY to NostrOpDecision.DENY)
        const val ROTATE_SECRET = "rotate_secret"
        const val ROTATE_ADDRESS = "rotate_address"
        const val URI = "uri"
        const val URI_OFFLINE = "uri_offline"
    }
}
