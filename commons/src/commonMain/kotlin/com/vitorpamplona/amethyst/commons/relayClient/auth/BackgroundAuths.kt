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
package com.vitorpamplona.amethyst.commons.relayClient.auth

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip42RelayAuth.RelayAuthEvent
import com.vitorpamplona.quartz.nip42RelayAuth.tags.ChallengeTag
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.concurrent.ConcurrentMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile

/**
 * AUTHs for a relay the signer itself is reached through. A round of a RelayAuthenticator sends
 * nothing until every signature is in, so a remote signature awaited there waits for a relay that
 * waits for that round. Here it is made beside the round, once per challenge, and [resend] runs the
 * stored challenge again to send it.
 */
class BackgroundAuths(
    private val scope: CoroutineScope,
    private val resend: (NormalizedRelayUrl) -> Unit,
) {
    private class Answer(
        val challenge: String,
    ) {
        @Volatile
        var signed: RelayAuthEvent? = null

        @Volatile
        var job: Job? = null
    }

    /** The newest challenge per account and relay. An older one died with its connection. */
    private val answers = ConcurrentMap<Pair<HexKey, NormalizedRelayUrl>, Answer>()

    /** [who]'s AUTH for [template], or null while [sign] is still working on it or when it gave none. */
    fun signed(
        who: HexKey,
        relay: NormalizedRelayUrl,
        template: EventTemplate<RelayAuthEvent>,
        sign: suspend () -> RelayAuthEvent?,
    ): RelayAuthEvent? {
        val challenge = template.tags.firstNotNullOfOrNull(ChallengeTag::parse) ?: return null
        val key = who to relay
        val known = answers[key]
        if (known?.challenge == challenge) return known.signed
        known?.job?.cancel()

        val answer = Answer(challenge)
        answers[key] = answer
        answer.job =
            scope.launch {
                answer.signed =
                    try {
                        sign()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w("BackgroundAuths", "Could not sign the AUTH for ${relay.url}", e)
                        null
                    } ?: return@launch
                resend(relay)
                // Dropped when an AUTH of another key was still waiting for its OK; the same AUTH is
                // never sent twice, so asking again costs nothing.
                delay(RESEND_AGAIN_MS)
                resend(relay)
            }
        return null
    }

    private companion object {
        const val RESEND_AGAIN_MS = 3_000L
    }
}
