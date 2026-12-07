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

import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.model.cache.NotePins
import com.vitorpamplona.amethyst.commons.model.nip51Lists.HiddenUsersState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.InMemorySubscribedMuteSetsRepository
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSetsSavedCopy
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSetsState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListState.Companion.FIRST_RETRY
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListState.Companion.MAX_RETRY
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.MuteTag
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * A decryption of the subscription list that the signer refused or let time out is tried again,
 * on a growing delay, so the private entries come back without the list changing. On virtual
 * time: the delays are the state's own.
 */
class SubscribedMuteSetsListRetryTest {
    private val alice = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000007".hexToByteArray()))
    private val bob = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000009".hexToByteArray()))

    private val setA = MuteSetEvent.createAddress(bob.pubKey, "a")
    private val setB = MuteSetEvent.createAddress(bob.pubKey, "b")

    // The cache holds notes weakly; these keep each consumed one alive until the test reads it.
    private val pins = NotePins()

    private val repository = InMemorySubscribedMuteSetsRepository()

    private class Retrying(
        val cache: EventCache,
        val savedCopy: SubscribedMuteSetsSavedCopy,
        val state: SubscribedMuteSetsListState,
    )

    /** The list state over [signer], its collectors and its delays on the test's virtual time. */
    private fun TestScope.retrying(signer: RefusingSigner): Retrying {
        val cache = EventCache()
        val savedCopy = SubscribedMuteSetsSavedCopy(repository, cache)
        val dispatcher = StandardTestDispatcher(testScheduler)
        val state = SubscribedMuteSetsListState(signer, cache, SubscribedMuteSetsListDecryptionCache(signer), backgroundScope, savedCopy, NoListOnTheRelays, dispatcher)
        return Retrying(cache, savedCopy, state)
    }

    private suspend fun privateList(
        vararg addresses: Address,
        createdAt: Long = 1_000,
    ) = SubscribedMuteSetsListEvent.create(privateMuteSets = addresses.map { AddressBookmark(it) }, signer = alice, createdAt = createdAt)

    private fun Retrying.addresses() = state.flow.value.map { it.address }

    private fun TestScope.advance(by: Duration) {
        advanceTimeBy(by)
        runCurrent()
    }

    @Test
    fun aDecryptionRefusedOnceIsTriedAgainAndTheSubscribedWordsApply() =
        runTest {
            val signer = RefusingSigner(alice, decryptRefusals = 1)
            val retrying = retrying(signer)
            val set = bob.sign(MuteSetEvent.build("Spam", null, listOf("hwl-retry-word"), dTag = "a"))
            pins.consume(retrying.cache, set)
            pins.consume(retrying.cache, privateList(setA))
            runCurrent()
            assertEquals(emptyList(), retrying.addresses(), "refused: no private entry")

            advance(FIRST_RETRY - 1.seconds)
            assertEquals(1, signer.decryptAttempts.size, "not before the delay")
            advance(1.seconds)

            assertEquals(listOf(setA), retrying.addresses())
            assertEquals(2, signer.decryptAttempts.size)

            // The words reach the hidden words, the rest of the chain running in real time.
            val realScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val sets = SubscribedMuteSetsState(retrying.cache, retrying.state.flow, realScope, retrying.savedCopy)
                val noTags = MutableStateFlow<List<MuteTag>>(emptyList())
                val hidden = HiddenUsersState(noTags, noTags, sets.flow, realScope, AccountSettings(KeyPair()))
                withContext(Dispatchers.Default) { withTimeout(30_000) { hidden.flow.first { "hwl-retry-word" in it.listWords } } }
            } finally {
                realScope.cancel()
            }

            advance(1.hours)
            assertEquals(2, signer.decryptAttempts.size, "read: no more attempts")
        }

    @Test
    fun aDecryptionThatTimesOutIsTriedAgain() =
        runTest {
            val signer = RefusingSigner(alice, decryptRefusals = 2, decryptRefusal = { SignerExceptions.TimedOutException("no answer") })
            val retrying = retrying(signer)
            pins.consume(retrying.cache, privateList(setA))
            runCurrent()

            advance(FIRST_RETRY)
            assertEquals(emptyList(), retrying.addresses())
            advance(FIRST_RETRY * 2)

            assertEquals(listOf(setA), retrying.addresses())
            assertEquals(3, signer.decryptAttempts.size)
        }

    @Test
    fun aSignerThatKeepsTimingOutIsAskedLessOftenUpToTheCap() =
        runTest {
            val signer = RefusingSigner(alice, refuseDecrypt = true, decryptRefusal = { SignerExceptions.TimedOutException("no answer") })
            val times = mutableListOf<Long>()
            signer.onDecrypt = { times.add(testScheduler.currentTime) }
            val retrying = retrying(signer)
            pins.consume(retrying.cache, privateList(setA))
            runCurrent()

            advance(30.minutes)

            val intervals = times.zipWithNext { a, b -> (b - a).milliseconds }
            assertEquals(listOf(10.seconds, 20.seconds, 40.seconds, 80.seconds, 160.seconds) + List(4) { MAX_RETRY }, intervals)
            assertEquals(emptyList(), retrying.addresses())
        }

    @Test
    fun aFailureThatWillNotChangeIsNotTriedAgain() =
        runTest {
            val verdicts =
                listOf<() -> Exception>(
                    { SignerExceptions.ReadOnlyException() },
                    { SignerExceptions.AutomaticallyUnauthorizedException("refused for good") },
                    { SignerExceptions.CouldNotPerformException("cannot decrypt") },
                    { SignerExceptions.SignerNotFoundException("signer app gone") },
                )
            verdicts.forEach { verdict ->
                val signer = RefusingSigner(alice, refuseDecrypt = true, decryptRefusal = verdict)
                val retrying = retrying(signer)
                pins.consume(retrying.cache, privateList(setA))
                runCurrent()

                advance(1.hours)

                assertEquals(1, signer.decryptAttempts.size, verdict().toString())
                assertEquals(emptyList(), retrying.addresses())
            }
        }

    /** A refusal by hand is the user's answer: the first read and one retry, then nothing for that version. */
    @Test
    fun aSignerThatRefusesByHandIsAskedTwice() =
        runTest {
            val signer = RefusingSigner(alice, refuseDecrypt = true)
            val retrying = retrying(signer)
            pins.consume(retrying.cache, privateList(setA))
            runCurrent()

            advance(30.minutes)

            assertEquals(2, signer.decryptAttempts.size)
            assertEquals(emptyList(), retrying.addresses())
        }

    /** After the retries stopped, an edit the signer now allows brings the entries and the words back, without a restart. */
    @Test
    fun afterTheRetriesStoppedAnAllowedEditBringsTheEntriesBack() =
        runTest {
            val signer = RefusingSigner(alice, refuseDecrypt = true)
            val retrying = retrying(signer)
            val set = bob.sign(MuteSetEvent.build("Spam", null, listOf("hwl-allowed-word"), dTag = "a"))
            pins.consume(retrying.cache, set)
            pins.consume(retrying.cache, privateList(setA))
            runCurrent()
            advance(30.minutes)
            assertEquals(2, signer.decryptAttempts.size, "the retries stopped")

            signer.refuseDecrypt = false
            assertEquals(MuteSetSubscriptionResult.AlreadySubscribed, retrying.state.subscribe(setA, null))
            runCurrent()
            assertEquals(listOf(setA), retrying.addresses())

            val realScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val sets = SubscribedMuteSetsState(retrying.cache, retrying.state.flow, realScope, retrying.savedCopy)
                val noTags = MutableStateFlow<List<MuteTag>>(emptyList())
                val hidden = HiddenUsersState(noTags, noTags, sets.flow, realScope, AccountSettings(KeyPair()))
                withContext(Dispatchers.Default) { withTimeout(30_000) { hidden.flow.first { "hwl-allowed-word" in it.listWords } } }
            } finally {
                realScope.cancel()
            }

            // A subscribe that is sent: its new version is read without asking the signer.
            pins.consume(retrying.cache, assertIs<MuteSetSubscriptionResult.Signed>(retrying.state.subscribe(setB, null)).event)
            runCurrent()
            assertEquals(listOf(setA, setB), retrying.addresses())
            assertEquals(3, signer.decryptAttempts.size, "the two refused, and the edit's")
        }

    /** An edit that reads the list while a retry waits leaves the retry nothing to ask for. */
    @Test
    fun aListAnEditReadDuringTheWaitIsNotDecryptedAgain() =
        runTest {
            val signer = RefusingSigner(alice, decryptRefusals = 1)
            val retrying = retrying(signer)
            pins.consume(retrying.cache, privateList(setA))
            runCurrent()

            advance(FIRST_RETRY / 2)
            assertIs<MuteSetSubscriptionResult.Signed>(retrying.state.subscribe(setB, null))
            assertEquals(2, signer.decryptAttempts.size, "the refusal, then the edit's own")

            advance(1.hours)
            assertEquals(listOf(setA), retrying.addresses(), "the version the edit read")
            assertEquals(2, signer.decryptAttempts.size, "the retry does not ask again")
        }

    /** A signer app that needs the foreground is not asked from the background, and is asked again once it can prompt. */
    @Test
    fun aSignerThatNeedsTheForegroundIsAskedOnlyOnceItHasIt() =
        runTest {
            val signer = RefusingSigner(alice, decryptRefusals = 1, decryptRefusal = { SignerExceptions.RunningOnBackgroundWithoutAutomaticPermissionException("in the background") })
            val retrying = retrying(signer)
            pins.consume(retrying.cache, privateList(setA))
            runCurrent()

            advance(1.hours)
            assertEquals(1, signer.decryptAttempts.size, "not asked from the background")

            signer.foreground = true
            advance(MAX_RETRY)
            assertEquals(listOf(setA), retrying.addresses())
            assertEquals(2, signer.decryptAttempts.size)
        }

    @Test
    fun aNewVersionWhileARetryWaitsDropsTheOldRetry() =
        runTest {
            val signer = RefusingSigner(alice, decryptRefusals = 1)
            val retrying = retrying(signer)
            val v1 = privateList(setA, createdAt = 1_000)
            pins.consume(retrying.cache, v1)
            runCurrent()

            advance(FIRST_RETRY / 2)
            val v2 = privateList(setA, setB, createdAt = 2_000)
            pins.consume(retrying.cache, v2)
            runCurrent()
            assertEquals(listOf(setA, setB), retrying.addresses())

            advance(1.hours)
            assertEquals(listOf(v1.content, v2.content), signer.decryptAttempts, "v1 is not asked for again")
        }

    /** The guard the saved copy has: a list read only in part must not drop the saved sets, however many retries fail. */
    @Test
    fun theSavedSetsStayWhileTheListCannotBeRead() =
        runTest {
            val set = bob.sign(MuteSetEvent.build("Spam", null, listOf("airdrop"), dTag = "a"))
            repository.list = privateList(setA)
            repository.sets = listOf(set)
            val signer = RefusingSigner(alice, refuseDecrypt = true)
            retrying(signer)
            runCurrent()

            advance(30.minutes)

            assertEquals(listOf(set.id), repository.sets.map { it.id })
        }
}
