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
@file:OptIn(ExperimentalCoroutinesApi::class)

package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.ClosedMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.EoseMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.OkMessage
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip42RelayAuth.RelayAuthEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class BunkerRelayAuthTest {
    private val relay = "wss://inbox.example.com".normalizeRelayUrl()
    private val keys = NostrSignerInternal(KeyPair())
    private val calls = AtomicInteger()
    private val logs = mutableListOf<String>()

    private fun challenge(c: String = "c1"): EventTemplate<RelayAuthEvent> = RelayAuthEvent.build(relay, c)

    private fun auth(sign: suspend (EventTemplate<RelayAuthEvent>) -> RelayAuthEvent = { keys.sign(it) }) =
        BunkerRelayAuth(timeoutMs = 60_000, log = { logs.add(it) }) {
            calls.incrementAndGet()
            sign(it)
        }

    @Test
    fun aFreshChallengeWaitsForTheRefusalThenSigns() =
        runTest {
            val auth = auth()
            val answer = async { auth.answer(relay, challenge(), interactive = true) }
            runCurrent()
            assertFalse(answer.isCompleted, "a challenge alone must not reach the bunker")
            assertEquals(0, calls.get())

            auth.refusedUntilAuth(relay)
            assertEquals(1, answer.await().size)
            assertEquals(1, calls.get())
        }

    @Test
    fun aRefusalBeforeTheChallengeSignsAtOnce() =
        runTest {
            val auth = auth()
            auth.refusedUntilAuth(relay)
            assertEquals(1, auth.answer(relay, challenge(), interactive = true).size)
        }

    @Test
    fun aRelayThatNeverRefusesIsNeverSigned() =
        runTest {
            val auth = auth()
            val answer = async { auth.answer(relay, challenge(), interactive = true) }
            runCurrent()
            auth.forget(relay)
            assertTrue(answer.await().isEmpty())
            assertEquals(0, calls.get())
        }

    @Test
    fun everyAskForOneChallengeSharesOneSignature() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val auth =
                auth {
                    gate.await()
                    keys.sign(it)
                }
            val asks = List(4) { async { auth.answer(relay, challenge(), interactive = false) } }
            runCurrent()
            gate.complete(Unit)
            val answers = asks.awaitAll()
            assertEquals(1, calls.get())
            answers.forEach { assertSame(answers[0].single(), it.single()) }

            // Later re-runs of the stored challenge (refusal, EOSE hint, publish retry) reuse it too.
            auth.answer(relay, challenge(), interactive = false)
            assertEquals(1, calls.get())
        }

    @Test
    fun aNewChallengeIsSignedAgain() =
        runTest {
            val auth = auth()
            auth.answer(relay, challenge("c1"), interactive = false)
            auth.answer(relay, challenge("c2"), interactive = false)
            assertEquals(2, calls.get())
        }

    @Test
    fun aNewConnectionStartsOver() =
        runTest {
            val auth = auth()
            auth.refusedUntilAuth(relay)
            auth.answer(relay, challenge(), interactive = true)
            auth.forget(relay)

            val answer = async { auth.answer(relay, challenge(), interactive = true) }
            runCurrent()
            assertFalse(answer.isCompleted, "the old connection's refusal must not carry over")
            auth.refusedUntilAuth(relay)
            answer.await()
            assertEquals(2, calls.get())
        }

    @Test
    fun aBunkerThatNeverAnswersTimesOutOnceAndIsNotAskedAgain() =
        runTest {
            val auth = auth { CompletableDeferred<RelayAuthEvent>().await() }
            assertTrue(auth.answer(relay, challenge(), interactive = false).isEmpty())
            assertTrue(auth.answer(relay, challenge(), interactive = false).isEmpty())
            assertEquals(1, calls.get())
            assertEquals(1, logs.count { "in time" in it })
        }

    @Test
    fun aRefusingBunkerIsLoggedAndNotAskedAgain() =
        runTest {
            val auth = auth { throw IllegalStateException("not allowed") }
            assertTrue(auth.answer(relay, challenge(), interactive = false).isEmpty())
            assertTrue(auth.answer(relay, challenge(), interactive = false).isEmpty())
            assertEquals(1, calls.get())
            assertTrue(logs.single().contains("refused the AUTH for ${relay.url}: not allowed"))
        }

    @Test
    fun aCancelledAskLeavesTheChallengeForTheNextOne() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val auth =
                auth {
                    gate.await()
                    keys.sign(it)
                }
            val first = launch(start = CoroutineStart.UNDISPATCHED) { auth.answer(relay, challenge(), interactive = false) }
            first.cancelAndJoin()
            gate.complete(Unit)
            assertEquals(1, auth.answer(relay, challenge(), interactive = false).size)
            assertEquals(2, calls.get())
        }

    @Test
    fun onlyAuthRequiredRefusalsCount() {
        assertTrue(BunkerRelayAuth.isAuthRefusal(ClosedMessage("s", "auth-required: sign in")))
        assertTrue(BunkerRelayAuth.isAuthRefusal(OkMessage("id", false, "auth-required: sign in")))
        assertFalse(BunkerRelayAuth.isAuthRefusal(OkMessage("id", true, "auth-required: odd")))
        assertFalse(BunkerRelayAuth.isAuthRefusal(OkMessage("id", false, "restricted: user unauthorized")))
        assertFalse(BunkerRelayAuth.isAuthRefusal(ClosedMessage("s", "rate-limited: slow down")))
        assertFalse(BunkerRelayAuth.isAuthRefusal(EoseMessage("s")))
    }
}
