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
package com.vitorpamplona.amethyst.commons.domain.nip46

import com.vitorpamplona.amethyst.commons.relayClient.auth.ClientKeyAuth
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip46RemoteSigner.signer.NostrSignerRemote
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/** What a remote signer answered to `switch_relays`. */
sealed interface SignerRelaysAnswer {
    /** It did not move, refused, or did not answer. */
    data object Stayed : SignerRelaysAnswer

    /** It moved and answers on [relays]: the ones to save. */
    data class Moved(
        val relays: Set<NormalizedRelayUrl>,
    ) : SignerRelaysAnswer

    /** It said it moved to [relays], where nothing answers from here: the old ones stay in use. */
    data class Unreachable(
        val relays: Set<NormalizedRelayUrl>,
    ) : SignerRelaysAnswer
}

/**
 * Asks a remote signer whether it moved (NIP-46 `switch_relays`), and follows it only to relays it
 * answers on. [NostrSignerRemote.switchRelays] moves at once, and an account saved with relays it can't
 * reach has lost its signer for good: it can't even ask again. So a second connection, under the same
 * client key, moves first and pings there.
 */
object FollowSignerRelaysUseCase {
    /** Two relay connections and a round trip; a phone may have to wake up. */
    const val PING_TIMEOUT_MS = 20_000L

    /** @param askTimeoutMs how long the signer has to answer `switch_relays`; one from before the method may never. */
    suspend fun execute(
        remote: NostrSignerRemote,
        askTimeoutMs: Long = PING_TIMEOUT_MS,
        pingTimeoutMs: Long = PING_TIMEOUT_MS,
        clientKeyAuth: ClientKeyAuth = ClientKeyAuth.on(remote.client),
    ): SignerRelaysAnswer {
        val scout = NostrSignerRemote(remote.signer, remote.remotePubkey, remote.relays, remote.client)
        // The scout dials the relays it is given as it moves there, so their challenges must be heard from now.
        val signIn = clientKeyAuth.open({ scout.relays - remote.relays }, remote.signer)
        val heard = SignerAnswersWatch(scout)
        scout.openSubscription()
        try {
            val given = answerOrNull("switch_relays", askTimeoutMs) { scout.switchRelays() } ?: return SignerRelaysAnswer.Stayed
            // The relays it named were dialed just now.
            heard.await()
            val answers = answerOrNull("ping", pingTimeoutMs) { scout.ping() } != null
            if (!answers) return SignerRelaysAnswer.Unreachable(given)

            // Its answer may differ, or be "stay" from a signer that saw the ping: that only leaves this
            // session on the relays it already works on.
            answerOrNull("switch_relays", askTimeoutMs) { remote.switchRelays() }
            return SignerRelaysAnswer.Moved(given)
        } finally {
            heard.close()
            signIn.close()
            scout.closeSubscription()
        }
    }

    private suspend fun <T : Any> answerOrNull(
        method: String,
        timeoutMs: Long,
        ask: suspend () -> T?,
    ): T? =
        try {
            withTimeoutOrNull(timeoutMs) { ask() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d("FollowSignerRelays") { "The remote signer did not take $method: ${e.message}" }
            null
        }
}
