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

import com.vitorpamplona.quartz.nip01Core.relay.client.listeners.RelayConnectionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.IRelayClient
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.ClosedMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.MachineReadablePrefix
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.OkMessage
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip42RelayAuth.RelayAuthEvent
import com.vitorpamplona.quartz.nip42RelayAuth.tags.ChallengeTag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * Answers NIP-42 challenges for a NIP-46 bunker account, where every signature is a round trip
 * through the bunker's relays and may need a tap on the user's phone.
 *
 * Two rules keep that to one bunker call per relay that needs it:
 *
 * - **Only when asked for.** A fresh challenge ([answer] with `interactive = true`) waits until the
 *   relay refuses a request with `auth-required:`, and is dropped if the connection ends first. Most
 *   relays that challenge on connect serve reads without it, and a crawl dials hundreds of them. It
 *   waits rather than declining because relays send the challenge and the refusal back to back
 *   (inbox.nostr.wine: 1 ms apart): while this answer is pending, RelayAuthenticator skips its own
 *   re-run on the refusal, so a declined challenge would never be signed.
 * - **Once per challenge.** RelayAuthenticator drops a repeated (pubkey, challenge) only after it is
 *   signed, and it re-runs the stored challenge on every refusal, every EOSE `auth` hint and every
 *   publish retry. So the first answer for a (relay, challenge), signed or not, is kept and handed
 *   back to every later and concurrent ask.
 *
 * Register it on the client as a [RelayConnectionListener] before the RelayAuthenticator, so a
 * refusal is seen before the authenticator acts on it.
 */
class BunkerRelayAuth(
    private val timeoutMs: Long,
    private val log: (String) -> Unit = { System.err.println(it) },
    /**
     * The relays the signer is reached through. The client key signs in to them, so a refusal there
     * says the account is wanted only once that AUTH was taken ([signedInAsClient]).
     */
    private val signerRelays: () -> Set<NormalizedRelayUrl> = { emptySet() },
    private val sign: suspend (EventTemplate<RelayAuthEvent>) -> RelayAuthEvent,
) : RelayConnectionListener {
    /** Per connection: completes `true` when the relay refuses until we sign in, `false` when it disconnects. */
    private val refusals = ConcurrentHashMap<NormalizedRelayUrl, CompletableDeferred<Boolean>>()
    private val answers = ConcurrentHashMap<Pair<NormalizedRelayUrl, String>, CompletableDeferred<RelayAuthEvent?>>()

    /** Per signer relay, the id of the client key's AUTH, and whether the relay took it. */
    private val clientAuths = ConcurrentHashMap<NormalizedRelayUrl, ClientAuth>()

    private class ClientAuth(
        val eventId: String,
    ) {
        @Volatile
        var accepted = false
    }

    /** The client key's AUTH [eventId] is about to go to [relay], one of [signerRelays]. */
    fun signedInAsClient(
        relay: NormalizedRelayUrl,
        eventId: String,
    ) {
        clientAuths.putIfAbsent(relay, ClientAuth(eventId))
    }

    private fun refusal(relay: NormalizedRelayUrl) = refusals.computeIfAbsent(relay) { CompletableDeferred() }

    /** The sign-ins for [relay]'s AUTH [template]: one event, or none when the relay never asks or the bunker fails. */
    suspend fun answer(
        relay: NormalizedRelayUrl,
        template: EventTemplate<RelayAuthEvent>,
        interactive: Boolean,
    ): List<RelayAuthEvent> {
        if (interactive && !refusal(relay).await()) return emptyList()
        val challenge = template.tags.firstNotNullOfOrNull(ChallengeTag::parse) ?: return emptyList()
        val key = relay to challenge

        val mine = CompletableDeferred<RelayAuthEvent?>()
        val earlier = answers.putIfAbsent(key, mine)
        if (earlier != null) return listOfNotNull(earlier.await())

        val signed =
            try {
                withTimeoutOrNull(timeoutMs) { sign(template) }
                    .also { if (it == null) log("[nip46] the signer did not sign the AUTH for ${relay.url} in time") }
            } catch (e: CancellationException) {
                // Not an answer: let the next ask try again.
                answers.remove(key, mine)
                mine.cancel(e)
                throw e
            } catch (e: Exception) {
                log("[nip46] the signer refused the AUTH for ${relay.url}: ${e.message}")
                null
            }
        mine.complete(signed)
        return listOfNotNull(signed)
    }

    /** [relay] turned a request down until we sign in. */
    fun refusedUntilAuth(relay: NormalizedRelayUrl) {
        refusal(relay).complete(true)
    }

    /** A challenge lives as long as its connection; a new connection starts over. */
    fun forget(relay: NormalizedRelayUrl) {
        refusals.remove(relay)?.complete(false)
        answers.keys.removeIf { it.first == relay }
        clientAuths.remove(relay)
    }

    override suspend fun onIncomingMessage(
        relay: IRelayClient,
        msgStr: String,
        msg: Message,
    ) {
        if (relay.url in signerRelays()) {
            val clientAuth = clientAuths[relay.url] ?: return
            if (msg is OkMessage && msg.eventId == clientAuth.eventId) clientAuth.accepted = msg.success
            if (!clientAuth.accepted) return
        }
        if (isAuthRefusal(msg)) refusedUntilAuth(relay.url)
    }

    override fun onDisconnected(relay: IRelayClient) = forget(relay.url)

    companion object {
        /** A refused REQ (`CLOSED`) or EVENT (`OK false`) that says to sign in first. */
        fun isAuthRefusal(msg: Message): Boolean {
            val reason =
                when (msg) {
                    is ClosedMessage -> msg.message
                    is OkMessage -> if (msg.success) return false else msg.message
                    else -> return false
                }
            return MachineReadablePrefix.parse(reason) == MachineReadablePrefix.AUTH_REQUIRED
        }
    }
}
