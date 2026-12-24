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

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame

/**
 * How a request/response round trip (an NWC payment, a CLINK offer) reads its relays' answers:
 * only a request no relay can hold is "not sent", which an agent may retry; anything that may
 * have reached the service waits for the reply and, without one, is "timed out" (may still act).
 */
class RequestOutcomeTest {
    private val a = RelayUrlNormalizer.normalizeOrNull("wss://a.example.com")!!
    private val b = RelayUrlNormalizer.normalizeOrNull("wss://b.example.com")!!
    private val answer: Event = NostrSignerSync(KeyPair()).sign(TextNoteEvent.build("the reply"))

    private fun refused() = PublishResult(false, "blocked: not here")

    private fun unreachable() = PublishResult(false, PublishResult.CANNOT_CONNECT_PREFIX + "connection refused")

    private fun accepted() = PublishResult(true, "")

    private suspend fun settle(
        acks: Map<NormalizedRelayUrl, PublishResult>,
        reply: CompletableDeferred<Event> = CompletableDeferred(),
    ) = RequestOutcome.settle(acks, reply, timeoutMs = 50) { true }

    @Test
    fun everyRelayRefusingIsNotSent() =
        runTest {
            val acks = mapOf(a to refused(), b to refused())
            val outcome = assertIs<RequestOutcome.NotSent>(settle(acks))
            assertEquals(acks, outcome.acks)
        }

    @Test
    fun everyRelayUnreachableIsNotSent() =
        runTest {
            assertIs<RequestOutcome.NotSent>(settle(mapOf(a to unreachable(), b to unreachable())))
        }

    @Test
    fun aRefusalAndAnUnreachableRelayIsNotSent() =
        runTest {
            assertIs<RequestOutcome.NotSent>(settle(mapOf(a to refused(), b to unreachable())))
        }

    @Test
    fun aSilentRelayMayHavePassedItOn() =
        runTest {
            assertSame(RequestOutcome.TimedOut, settle(mapOf(a to PublishResult(false, PublishResult.NO_RESPONSE))))
        }

    @Test
    fun aDroppedSocketMayHavePassedItOn() =
        runTest {
            assertSame(RequestOutcome.TimedOut, settle(mapOf(a to refused(), b to PublishResult(false, PublishResult.DISCONNECTED))))
        }

    @Test
    fun oneAcceptingRelayWaitsForTheReply() =
        runTest {
            val reply = CompletableDeferred<Event>()
            launch {
                delay(1_000)
                reply.complete(answer)
            }
            val outcome = assertIs<RequestOutcome.Reply>(RequestOutcome.settle(mapOf(a to refused(), b to accepted()), reply, timeoutMs = 5_000) { true })
            assertSame(answer, outcome.event)
        }

    @Test
    fun aReplyThatArrivedDuringThePublishWins() =
        runTest {
            val reply = CompletableDeferred(answer)
            // Every relay reads as refused, but the service answered: it got the request.
            val outcome = assertIs<RequestOutcome.Reply>(settle(mapOf(a to refused(), b to unreachable()), reply))
            assertSame(answer, outcome.event)
        }

    @Test
    fun aReplyThatFailsVerificationIsATimeout() =
        runTest {
            val outcome = RequestOutcome.settle(mapOf(a to accepted()), CompletableDeferred(answer), timeoutMs = 50) { false }
            assertSame(RequestOutcome.TimedOut, outcome)
        }

    @Test
    fun noAcksAtAllWaits() =
        runTest {
            assertSame(RequestOutcome.TimedOut, settle(emptyMap()))
        }
}
