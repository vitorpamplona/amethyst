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

import com.vitorpamplona.amethyst.commons.relayauth.RelayAuthPolicy
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.AuthOutcome
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.RelayAuthSnapshot
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.awaitAuthOutcome
import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

/**
 * `--pre-auth`: logs in to the relays (NIP-42) before the verb's first request. A relay that serves
 * strangers less answers the first query with what a stranger may see and an EOSE, and nothing in
 * that answer says it was cut short.
 */
object PreAuth {
    /** How long a connected relay has to send its challenge; most send it with the connection, or not at all. */
    private const val CHALLENGE_WAIT_MS = 2_000L

    /** What came of one relay, as the `pre_auth` field names it. */
    private enum class Outcome(
        val warning: String?,
    ) {
        AUTHENTICATED(null),
        NO_CHALLENGE("never asked for a login, so its answer may be the one it gives strangers"),
        REFUSED("did not accept the login"),
        UNREACHABLE("could not be reached to log in"),
    }

    /** Reads `--pre-auth`, which implies `--auth`. Call before the [Context] opens. */
    fun requested(args: Args): Boolean {
        if (!args.bool("pre-auth")) return false
        if (RunOptions.auth == RelayAuthPolicy.NEVER) throw BadArgs("--pre-auth and --no-auth can't be used together")
        RunOptions.auth = RelayAuthPolicy.ALWAYS
        return true
    }

    /**
     * Logs in to [relays] when the verb was [requested] to, all at once and for at most [timeoutMs], and
     * keeps them connected until [ctx] closes: a login belongs to its connection. The result is the verb's
     * `pre_auth` field, relay to outcome; empty when it was not asked for.
     */
    suspend fun run(
        ctx: Context,
        requested: Boolean,
        relays: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
    ): Map<String, Any?> {
        if (!requested) return emptyMap()
        val dialed = ctx.dialable(relays)
        ctx.signOnFirstChallenge(dialed)
        val outcomes = login(ctx.client, dialed, timeoutMs)
        outcomes.forEach { (relay, outcome) -> outcome.warning?.let { System.err.println("warning: ${relay.url} $it") } }
        return mapOf("pre_auth" to outcomes.entries.associate { (relay, outcome) -> relay.url to outcome.name.lowercase() })
    }

    private suspend fun login(
        client: INostrClient,
        relays: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
    ): Map<NormalizedRelayUrl, Outcome> {
        val unreachable = MutableStateFlow(emptySet<NormalizedRelayUrl>())
        val listener =
            object : RelayConnectionListener {
                override fun onCannotConnect(
                    relay: IRelayClient,
                    errorMessage: String,
                ) = unreachable.update { it + relay.url }
            }
        client.addConnectionListener(listener)
        try {
            relays.forEach(client::keepConnected)
            return coroutineScope {
                relays
                    .map { relay ->
                        async {
                            // True once connected, false once a dial failed; still null when neither came in time.
                            val dial = client.connectedRelaysFlow().combine(unreachable) { up, down -> if (relay in up || relay in down) relay in up else null }
                            val connected = withTimeoutOrNull(timeoutMs) { dial.first { it != null } } == true
                            relay to if (connected) awaitLogin(client, relay, timeoutMs) else Outcome.UNREACHABLE
                        }
                    }.awaitAll()
                    .toMap()
            }
        } finally {
            client.removeConnectionListener(listener)
        }
    }

    private suspend fun awaitLogin(
        client: INostrClient,
        relay: NormalizedRelayUrl,
        timeoutMs: Long,
    ): Outcome {
        // `since` is 0: the count starts over with each connection, so any login on this one counts.
        if (client.awaitAuthOutcome(relay, since = 0, graceMs = CHALLENGE_WAIT_MS, settleMs = timeoutMs) == AuthOutcome.AUTHENTICATED) return Outcome.AUTHENTICATED
        val asked = client.authResponders().any { it.authSnapshot(relay).phase != RelayAuthSnapshot.Phase.IDLE }
        return if (asked) Outcome.REFUSED else Outcome.NO_CHALLENGE
    }
}
