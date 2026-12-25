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

package com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList

import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.model.cache.NotePins
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.InMemorySubscribedMuteSetsRepository
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSetsSavedCopy
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSetsState
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListEvent
import com.vitorpamplona.quartz.utils.LogLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/**
 * What the log says when the subscription list cannot be read or edited, and what it never says:
 * which sets the account subscribes to is encrypted on the relay, and a log is plain text.
 */
class MuteSetsLoggingTest {
    private val alice = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000007".hexToByteArray()))
    private val bob = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000009".hexToByteArray()))

    private val setA = MuteSetEvent.createAddress(bob.pubKey, "hwl-private-dtag-a")
    private val setB = MuteSetEvent.createAddress(bob.pubKey, "hwl-private-dtag-b")

    // The cache holds notes weakly; these keep each consumed one alive until the test reads it.
    private val pins = NotePins()
    private val log = LogCapture()

    private class Harness(
        val cache: EventCache,
        val savedCopy: SubscribedMuteSetsSavedCopy,
        val state: SubscribedMuteSetsListState,
    )

    /** The list state over [signer], its collectors and its delays on the test's virtual time. */
    private fun TestScope.harness(
        signer: NostrSigner,
        finder: SubscribedMuteSetsListFinder = NoListOnTheRelays,
    ): Harness {
        val cache = EventCache()
        val savedCopy = SubscribedMuteSetsSavedCopy(InMemorySubscribedMuteSetsRepository(), cache)
        val state = SubscribedMuteSetsListState(signer, cache, SubscribedMuteSetsListDecryptionCache(signer), backgroundScope, savedCopy, finder, StandardTestDispatcher(testScheduler))
        return Harness(cache, savedCopy, state)
    }

    private suspend fun privateList(vararg addresses: Address) = SubscribedMuteSetsListEvent.create(privateMuteSets = addresses.map { AddressBookmark(it) }, signer = alice, createdAt = 1_000)

    private fun TestScope.advance(by: Duration) {
        advanceTimeBy(by)
        runCurrent()
    }

    /** The lines about reading the list's private part: each starts with the version it is about, an 8-character id. */
    private fun decryptionLines() = log.muteSets.filter { it.message.matches(Regex("Subscription list [0-9a-f]{8} .*")) }

    private fun editFailures() = log.muteSets.filter { "edit not signed" in it.message }

    @Test
    fun aRefusedFirstReadWritesOneLineAndARefusedRetryOneMoreThenNothing() =
        runTest {
            log.capture {
                val signer = RefusingSigner(alice, refuseDecrypt = true)
                val harness = harness(signer)
                pins.consume(harness.cache, privateList(setA))
                runCurrent()

                val first = decryptionLines().single()
                assertEquals(LogLevel.INFO, first.level, "asked again: the retry's line says why")
                assertTrue("could not read its private part" in first.message, first.message)
                assertTrue("mayRetry=true" in first.message, first.message)

                advance(30.minutes)
                assertEquals(2, signer.decryptAttempts.size)
                val retry = decryptionLines().drop(1).single()
                assertEquals(LogLevel.INFO, retry.level, "a refusal is the user's answer")
                assertIs<SignerExceptions.ManuallyUnauthorizedException>(retry.throwable)
                assertTrue("not asking again" in retry.message, retry.message)

                advance(1.hours)
                assertEquals(2, decryptionLines().size, "the loop stopped")
            }
        }

    @Test
    fun aDecryptionThatKeepsTimingOutIsNotLoggedAtEveryAttempt() =
        runTest {
            log.capture {
                val signer = RefusingSigner(alice, refuseDecrypt = true, decryptRefusal = { SignerExceptions.TimedOutException("no answer") })
                val harness = harness(signer)
                pins.consume(harness.cache, privateList(setA))
                runCurrent()

                advance(30.minutes)

                assertEquals(10, signer.decryptAttempts.size, "the first read and nine retries")
                val (first, retry) = decryptionLines().also { assertEquals(2, it.size, it.joinToString("\n")) }
                assertTrue("could not read" in first.message)
                assertEquals(LogLevel.WARN, retry.level)
                assertIs<SignerExceptions.TimedOutException>(retry.throwable)
            }
        }

    @Test
    fun aListReadOnTheRetryIsLoggedAsRead() =
        runTest {
            log.capture {
                val signer = RefusingSigner(alice, decryptRefusals = 1)
                val harness = harness(signer)
                pins.consume(harness.cache, privateList(setA, setB))
                runCurrent()
                advance(30.minutes)

                val lines = decryptionLines()
                assertEquals(2, lines.size, lines.joinToString("\n"))
                assertTrue(lines[1].message.endsWith("read: entries=2"), lines[1].message)
            }
        }

    @Test
    fun aSubscribeTheSignerRefusesWritesExactlyOneLine() =
        runTest {
            log.capture {
                val signer = RefusingSigner(alice, refuseSignKinds = setOf(SubscribedMuteSetsListEvent.KIND))
                val harness = harness(signer)
                pins.consume(harness.cache, privateList(setA))
                runCurrent()

                val result = harness.state.subscribe(setB, null)
                runCurrent()

                assertIs<SignerExceptions.ManuallyUnauthorizedException>(assertIs<MuteSetSubscriptionResult.Failed>(result).cause)
                val line = editFailures().single()
                assertEquals(LogLevel.INFO, line.level)
                assertIs<SignerExceptions.ManuallyUnauthorizedException>(line.throwable)
                assertEquals(1, log.lines.count { it.throwable === line.throwable }, "logged once, in one place")
            }
        }

    /** A signer app whose answer does not verify: quartz puts the event's JSON in the message, so the line names the class alone. */
    @Test
    fun aSubscribeWhoseSignatureDoesNotVerifyNamesOnlyTheExceptionsClass() =
        runTest {
            log.capture {
                val signer = RefusingSigner(alice, signError = RefusingSigner.failsToVerify(setOf(SubscribedMuteSetsListEvent.KIND), "hwl-json-word"))
                val harness = harness(signer)
                pins.consume(harness.cache, privateList(setA))
                runCurrent()

                val cause = assertIs<IllegalStateException>(assertIs<MuteSetSubscriptionResult.Failed>(harness.state.subscribe(setB, null)).cause)

                val line = editFailures().single()
                assertEquals(LogLevel.WARN, line.level)
                assertTrue(line.message.endsWith("(IllegalStateException)"), line.message)
                assertEquals(null, line.throwable)
                val json = cause.message.orEmpty().substringAfter("Failed to verify event: ")
                assertEquals(emptyList(), log.lines.map { it.toString() }.filter { "hwl-json-word" in it || json in it })
            }
        }

    @Test
    fun anEditWithNoListAndNoRelayAnsweringSaysNoRelayAnswered() =
        runTest {
            log.capture {
                val relays = FakeRelays(pins, answering = false)
                val harness = harness(alice, relays.finder(EventCache()))
                runCurrent()

                assertIs<MuteSetSubscriptionResult.Failed>(harness.state.subscribe(setA, null))

                val line = editFailures().single()
                assertEquals(LogLevel.WARN, line.level)
                assertTrue("no relay answered" in line.message, line.message)
            }
        }

    @Test
    fun aCancelledEditWritesNothing() =
        runTest {
            log.capture {
                val signer = RefusingSigner(alice, hangSignKinds = setOf(SubscribedMuteSetsListEvent.KIND))
                val harness = harness(signer)
                runCurrent()

                val edit = launch { harness.state.subscribe(setA, null) }
                runCurrent()
                assertEquals(1, signer.hanging, "the edit waits in the signer")
                edit.cancel()
                edit.join()

                assertTrue(edit.isCancelled)
                assertEquals(emptyList(), editFailures().map { it.toString() })
                assertTrue(log.lines.none { it.throwable is CancellationException }, log.lines.joinToString("\n"))
            }
        }

    /**
     * A subscribe, an unsubscribe, a failed decryption and a resolution over sets with known words
     * and addresses: no line of any tag names a word, a subscribed set's `d` tag or address, its
     * curator, or the list's content.
     */
    @Test
    fun noLineNamesAWordASubscribedSetOrTheListsContent() =
        runTest {
            val setAEvent = bob.sign(MuteSetEvent.build("hwl-private-title-a", null, listOf("hwl-private-word-1", "hwl-private-word-2"), dTag = "hwl-private-dtag-a"))
            val setBEvent = bob.sign(MuteSetEvent.build("hwl-private-title-b", null, listOf("hwl-private-word-3"), dTag = "hwl-private-dtag-b"))
            val lists = mutableListOf<Event>()
            var failedJson = ""

            log.capture {
                // A subscribe and an unsubscribe, sent, then the sets resolved against them.
                val harness = harness(alice)
                pins.consume(harness.cache, setAEvent)
                pins.consume(harness.cache, setBEvent)
                val first = assertIs<MuteSetSubscriptionResult.Signed>(harness.state.subscribe(setA, null)).event
                pins.consume(harness.cache, first)
                runCurrent()
                val second = assertIs<MuteSetSubscriptionResult.Signed>(harness.state.subscribe(setB, null)).event
                pins.consume(harness.cache, second)
                runCurrent()
                lists += listOf(first, second)

                val realScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
                try {
                    SubscribedMuteSetsState(harness.cache, harness.state.flow, realScope, harness.savedCopy)
                    awaitLine { "resolved: sets=2," in it.message && it.message.endsWith("unavailable=0, overLimit=0, wordsApplied=3") }
                    val third = assertIs<MuteSetSubscriptionResult.Signed>(harness.state.unsubscribe(setA)).event
                    pins.consume(harness.cache, third)
                    runCurrent()
                    lists += third
                    awaitLine { "resolved: sets=1," in it.message && it.message.endsWith("unavailable=0, overLimit=0, wordsApplied=1") }
                } finally {
                    realScope.cancel()
                }

                // A decryption refused on the first read and on the retry.
                val refusing = harness(RefusingSigner(alice, refuseDecrypt = true))
                val unreadable = privateList(setA, setB)
                pins.consume(refusing.cache, unreadable)
                runCurrent()
                advance(30.minutes)
                lists += unreadable

                // A subscribe the signer refuses, and one whose signature does not verify, its JSON in the exception.
                assertIs<MuteSetSubscriptionResult.Failed>(harness(RefusingSigner(alice, refuseSignKinds = setOf(SubscribedMuteSetsListEvent.KIND))).state.subscribe(setA, null))
                val unverified = RefusingSigner(alice, signError = RefusingSigner.failsToVerify(setOf(SubscribedMuteSetsListEvent.KIND), *setAEvent.words().toTypedArray(), setA.toValue()))
                val failed = assertIs<MuteSetSubscriptionResult.Failed>(harness(unverified).state.subscribe(setA, null))
                failedJson =
                    failed.cause.message
                        .orEmpty()
                        .substringAfter("Failed to verify event: ")
            }

            val forbidden =
                buildList<String> {
                    addAll(setAEvent.words() + setBEvent.words())
                    addAll(listOf("hwl-private-dtag-a", "hwl-private-dtag-b", "hwl-private-title-a", "hwl-private-title-b"))
                    addAll(listOf(setA.toValue(), setB.toValue(), bob.pubKey, alice.pubKey))
                    listOf(alice, bob).forEach { signer -> signer.keyPair.privKey?.let { add(it.toHexKey()) } }
                    lists.forEach { add(it.id) }
                    add(failedJson)
                    lists.forEach { add(it.content) }
                    lists.forEach { list -> list.tags.forEach { tag -> add(tag.joinToString(",")) } }
                    add(alice.nip44Decrypt(lists.first().content, alice.pubKey))
                }.filter { it.isNotEmpty() }
            val lines = log.lines.map { it.toString() }
            assertTrue(log.muteSets.isNotEmpty())
            forbidden.forEach { secret ->
                assertEquals(emptyList(), lines.filter { secret in it }, "a line names \"$secret\"")
            }
        }

    private suspend fun awaitLine(predicate: (LogCapture.Line) -> Boolean) {
        val found = withContext(Dispatchers.Default) { withTimeoutOrNull(30_000) { while (log.muteSets.none(predicate)) delay(10) } }
        assertNotNull(found, "no such line among:\n" + log.muteSets.joinToString("\n"))
    }
}
