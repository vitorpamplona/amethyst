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

import com.vitorpamplona.amethyst.commons.relayauth.RelayAuthCustomToggles
import com.vitorpamplona.amethyst.commons.relayauth.RelayAuthDecision
import com.vitorpamplona.amethyst.commons.relayauth.RelayAuthInputs
import com.vitorpamplona.amethyst.commons.relayauth.RelayAuthPolicy
import com.vitorpamplona.amethyst.commons.relayauth.RelayAuthResolver
import com.vitorpamplona.amethyst.commons.relayauth.RelayAuthVerdict
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.cancellation.CancellationException

/** What an account saved about answering NIP-42 challenges: its policy and its answers per relay. */
data class SavedRelayAuth(
    val policy: RelayAuthPolicy,
    val decisions: Map<String, RelayAuthDecision> = emptyMap(),
) {
    /**
     * Whether to log in to [relay]. The app's own rule ([RelayAuthResolver]), without the account's
     * lists and follows: under `custom` a relay with no saved answer is then the question
     * `relay-auth-ask` answers ([ask]).
     */
    fun allows(
        relay: NormalizedRelayUrl,
        ask: Boolean,
    ): Boolean =
        when (
            RelayAuthResolver.resolve(
                RelayAuthInputs(
                    storedOverride = decisions[relay.url],
                    isBlocked = false,
                    policy = policy,
                    toggles = RelayAuthCustomToggles(),
                    isInMyRelayList = false,
                    servesTrustedVenue = false,
                    servesFollowedReadCounterparty = false,
                    servesFollowedWriteCounterparty = false,
                    servesStrangerWriteCounterparty = false,
                    hasAttributablePurpose = true,
                ),
            )
        ) {
            RelayAuthVerdict.ALLOW -> true
            RelayAuthVerdict.DENY -> false
            RelayAuthVerdict.ASK -> ask
        }
}

/**
 * Decides whether a run may answer a relay's NIP-42 challenge, which tells the relay who is asking,
 * before the account itself is loaded: most relay verbs never load it, and they must still obey its
 * `relay-auth-policy`. `--auth` and `--no-auth` ([runPolicy]) come first; then what the account
 * [saved], read once per run; an account that saved nothing logs in, as the apps do by default.
 */
class RelayAuthGate(
    private val runPolicy: RelayAuthPolicy?,
    private val ask: () -> Boolean,
    private val saved: suspend () -> SavedRelayAuth?,
) {
    private val lock = Mutex()
    private var read: Result<SavedRelayAuth?>? = null

    suspend fun allows(relay: NormalizedRelayUrl): Boolean =
        when (runPolicy) {
            RelayAuthPolicy.ALWAYS -> true
            RelayAuthPolicy.NEVER -> false
            else -> readOnce().fold({ it?.allows(relay, ask()) ?: true }, { false })
        }

    /** The saved answers. One that can't be read logs in nowhere: the user may have said never. */
    private suspend fun readOnce(): Result<SavedRelayAuth?> =
        lock.withLock {
            read ?: try {
                Result.success(saved())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("RelayAuthGate", "could not read the saved relay-auth settings", e)
                System.err.println("warning: could not read the saved relay-auth settings; not logging in to relays (--auth does)")
                Result.failure(e)
            }.also { read = it }
        }
}
