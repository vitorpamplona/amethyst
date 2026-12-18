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
package com.vitorpamplona.amethyst.commons.relays.checkup

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.DONE_REASON_EOSE
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndCollectResults
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAwaitingOkThroughAuth
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.TimeSource

/**
 * The two relay probes the Checkup and the assistant's `test_relays` / `test_relay_write` share:
 * one bounded read, and one write that asks again after the client logged in. Extracted from
 * `ConfigToolServer.test` and `testWrites`, with their timeouts.
 */
object RelayProbes {
    /** The read waits this long for the relay's next message, and at most [READ_DEADLINE_MS] in all. */
    const val IDLE_MS = 6_000L
    const val READ_DEADLINE_MS = 15_000L

    /** How long a write waits for the relay's OK. */
    const val WRITE_TIMEOUT_S = 15L

    /** How long to let the client answer a relay's AUTH challenge before asking again. */
    const val AUTH_SETTLE_MS = 1_500L

    /** What one read got: the relay's terminal reason, the exception it threw, how long it took, how many events. */
    class ReadAnswer(
        val doneReason: String?,
        val error: String?,
        val elapsedMs: Long,
        val served: Int,
    ) {
        val reach: RelayReach get() = RelayCheckClassifier.reachOf(error, doneReason, served)

        /** True when the relay turned the read away (CLOSED, or a login it would not take). */
        val refused: Boolean get() = error == null && doneReason != null && doneReason != DONE_REASON_EOSE && !doneReason.startsWith("cannot")

        /** True when the relay said it sent everything it has (EOSE): only then does a missing event prove anything. */
        val eose: Boolean get() = error == null && doneReason == DONE_REASON_EOSE

        /** True when the relay closed the read asking for a login (NIP-42). */
        val authRequired: Boolean get() = doneReason?.contains("auth-required") == true

        /** True when the relay ended the read itself (EOSE or CLOSED), not an error or the deadline. */
        val finished: Boolean get() = error == null && doneReason != null

        val message: String? get() = error ?: RelayCheckClassifier.messageOf(doneReason)

        /** The answer as the report's evidence shows it: `64 EVENT · EOSE in 380 ms`, `CLOSED: auth-required: …`. */
        fun summary(): String =
            when {
                error != null -> "error: $error"
                doneReason == null -> "$served EVENT · no EOSE within $elapsedMs ms"
                doneReason == DONE_REASON_EOSE -> "$served EVENT · EOSE in $elapsedMs ms"
                else -> "$served EVENT · " + doneReason.substringBefore(':').uppercase() + (RelayCheckClassifier.messageOf(doneReason)?.let { ": $it" } ?: "") + " in $elapsedMs ms"
            }
    }

    /**
     * Asks [relay] once for [filters] on [client], handing each event to [onEvent], until EOSE, a
     * refusal, [IDLE_MS] of silence or [READ_DEADLINE_MS]. A client with a NIP-42 responder
     * answers an AUTH challenge on the way.
     */
    suspend fun read(
        client: INostrClient,
        relay: NormalizedRelayUrl,
        filters: List<Filter>,
        idleMs: Long = IDLE_MS,
        deadlineMs: Long = READ_DEADLINE_MS,
        onEvent: (Event) -> Unit = {},
    ): ReadAnswer {
        var served = 0
        var error: String? = null
        val start = TimeSource.Monotonic.markNow()
        val result =
            try {
                withTimeoutOrNull(deadlineMs) {
                    client.fetchAllWithHooks(mapOf(relay to filters), idleTimeoutMs = idleMs) { _, event ->
                        served++
                        onEvent(event)
                        false
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: e::class.simpleName
                null
            }
        return ReadAnswer(result?.doneReasons?.get(relay), error, start.elapsedNow().inWholeMilliseconds, served)
    }

    /** One relay's answer to a probe event: [result] the OK, [afterLogin] when that OK came after the client logged in. */
    class WriteAnswer(
        val result: PublishResult,
        val afterLogin: Boolean,
    )

    /**
     * Publishes [event] to [relays] on [client] and collects each OK. A relay that refused it with
     * `auth-required:` is asked again once the client's NIP-42 responder has answered its challenge,
     * on the same connection: left idle in between, the pool would drop it and the second try would
     * meet a fresh, logged-out one. That is how any app's send ends there, so it is the answer.
     */
    suspend fun writeThroughAuth(
        client: INostrClient,
        event: Event,
        relays: Set<NormalizedRelayUrl>,
        timeoutS: Long = WRITE_TIMEOUT_S,
    ): Map<NormalizedRelayUrl, WriteAnswer> {
        if (relays.isEmpty()) return emptyMap()
        relays.forEach(client::keepConnected)
        try {
            val answers = HashMap<NormalizedRelayUrl, WriteAnswer>()
            client.publishAndCollectResults(event, relays, timeoutS).forEach { (relay, result) -> answers[relay] = WriteAnswer(result, false) }
            val loginFirst = answers.filterValues { RelayCheckClassifier.writeOutcomeOf(it.result, null) == WriteOutcome.AUTH_REQUIRED }.keys.toSet()
            client.publishAwaitingOkThroughAuth(event, loginFirst, timeoutS).forEach { (relay, retry) ->
                // Silence after the login says less than the refusal before it.
                if (!retry.isTransportFailure) answers[relay] = WriteAnswer(retry, afterLogin = RelayCheckClassifier.writeOutcomeOf(retry, null) != WriteOutcome.AUTH_REQUIRED)
            }
            return answers
        } finally {
            relays.forEach(client::releaseConnection)
        }
    }

    /** A REQ as the evidence shows it. */
    fun reqText(filters: List<Filter>): String = "[\"REQ\",\"checkup\"," + filters.joinToString(",") { it.toJson() } + "]"

    /** An EVENT as the evidence shows it. */
    fun eventText(event: Event): String = "[\"EVENT\"," + event.toJson() + "]"

    /** An OK as the evidence shows it. */
    fun okText(answer: WriteAnswer?): String {
        val result = answer?.result ?: return "no answer"
        val elapsed = result.elapsedMs.takeIf { it >= 0 }?.let { " in $it ms" } ?: ""
        val retry = if (answer.afterLogin) " (after AUTH)" else ""
        return "OK ${result.accepted}" + (result.message.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "") + elapsed + retry
    }
}
