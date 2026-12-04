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
package com.vitorpamplona.amethyst.commons.muteSets

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetCreation
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetEditResult
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetWordCheck
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetWordRules
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.RefusingSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The mute set editor's adds, removes, switch and delete, against a real account with a recording client. */
@OptIn(ExperimentalCoroutinesApi::class)
class MuteSetEditorViewModelTest {
    private val harness = MuteSetScreenHarness()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() {
        harness.close()
        Dispatchers.resetMain()
    }

    /** A set of the account's own, not subscribed to, and an editor open on it once it is in the account's sets. */
    private suspend fun editorOn(
        account: Account,
        words: List<String> = emptyList(),
        launcher: SignerLauncher = harness.launcher,
    ): MuteSetEditorViewModel {
        val set = assertIs<MuteSetEditResult.Signed<MuteSetEvent>>(account.createMuteSet("Spam", null, words)).event
        harness.pin(set.address())
        val viewModel = harness.track(MuteSetEditorViewModel(account, set.dTag(), launcher))
        viewModel.set.awaitValue { it != null }
        return viewModel
    }

    /** A set created with "Hide these for me too", and an editor open on it once the subscription shows. */
    private suspend fun subscribedEditorOn(account: Account): MuteSetEditorViewModel {
        val set = assertIs<MuteSetCreation.Created>(account.createMuteSetAndSubscribe("Spam", null)).set
        harness.pin(set.address())
        val viewModel = harness.track(MuteSetEditorViewModel(account, set.dTag(), harness.launcher))
        viewModel.isSubscribed.awaitValue { it }
        return viewModel
    }

    private fun storedWords(viewModel: MuteSetEditorViewModel) = (harness.stored(viewModel.address) as MuteSetEvent).words()

    private fun MuteSetEditorViewModel.type(text: String) = onWordToAddChange(text)

    @Test
    fun anAddedWordClearsTheField() =
        runTest {
            val viewModel = editorOn(harness.account())
            viewModel.type("  HWL-Test-One.example ")
            assertTrue(viewModel.canAdd)
            viewModel.addWord()

            assertEquals("", viewModel.wordToAdd)
            assertNull(viewModel.refusal)
            assertFalse(viewModel.isAdding, "(+) comes back")
            assertEquals(listOf("hwl-test-one.example"), storedWords(viewModel))
            assertEquals(listOf("hwl-test-one.example"), viewModel.set.awaitValue { it?.words?.isNotEmpty() == true }!!.words)
        }

    @Test
    fun eachRefusalKeepsTheTextAndSaysWhy() =
        runTest {
            val viewModel = editorOn(harness.account(), listOf("hwl-test-one.example"))

            viewModel.type("ab")
            viewModel.addWord()
            assertEquals("ab", viewModel.wordToAdd)
            assertEquals(MuteSetWordCheck.TooShort, viewModel.refusal)

            viewModel.type("HWL-Test-One.example")
            assertNull(viewModel.refusal, "a refusal goes when the text changes")
            viewModel.addWord()
            assertEquals("HWL-Test-One.example", viewModel.wordToAdd)
            assertEquals(MuteSetWordCheck.AlreadyThere, viewModel.refusal)

            viewModel.type("HWL-Test-One.example")
            assertEquals(MuteSetWordCheck.AlreadyThere, viewModel.refusal, "the same text is no change")

            val full = editorOn(harness.account(), List(MuteSetWordRules.MAX_WORDS_PER_SET) { "hwl-word-$it" })
            full.type("one-too-many.example")
            full.addWord()
            assertEquals("one-too-many.example", full.wordToAdd)
            assertEquals(MuteSetWordCheck.ListFull, full.refusal)

            assertEquals(1, harness.published(MuteSetEvent.KIND).filter { (it as MuteSetEvent).dTag() == viewModel.identifier }.size, "a refusal sends nothing")
        }

    @Test
    fun aRefusalGoesWhenTheSetsWordsChange() =
        runTest {
            val viewModel = editorOn(harness.account(), listOf("hwl-test-one.example"))
            viewModel.type("hwl-test-one.example")
            viewModel.addWord()
            assertEquals(MuteSetWordCheck.AlreadyThere, viewModel.refusal)

            viewModel.removeWord("hwl-test-one.example")

            viewModel.set.awaitValue { it?.words?.isEmpty() == true }
            withContext(Dispatchers.Default) { withTimeout(30_000) { while (viewModel.refusal != null) delay(10) } }
            assertEquals("hwl-test-one.example", viewModel.wordToAdd, "the field is not touched")
        }

    @Test
    fun removeTakesTheWordAsTheSetHoldsIt() =
        runTest {
            val signer = NostrSignerInternal(harness.keyPair)
            // Another client wrote capitals and a word this one would refuse.
            val foreign = signer.sign(MuteSetEvent.build("Foreign", null, listOf("Mixed-Case.example", "xy"), dTag = "foreign"))
            harness.consume(foreign, foreign.address())
            val account = harness.account(signer)
            val viewModel = harness.track(MuteSetEditorViewModel(account, "foreign", harness.launcher))
            assertEquals(listOf("Mixed-Case.example", "xy"), viewModel.set.awaitValue { it != null }!!.words, "shown as the set holds them")

            viewModel.removeWord("Mixed-Case.example")
            assertEquals(listOf("xy"), storedWords(viewModel))
            viewModel.removeWord("xy")
            assertEquals(emptyList(), storedWords(viewModel))
        }

    @Test
    fun theSwitchFollowsTheSubscriptionList() =
        runTest {
            val viewModel = editorOn(harness.account())
            assertFalse(viewModel.isSubscribed.value)

            viewModel.setSubscribed(true)
            viewModel.isSubscribed.awaitValue { it }
            assertFalse(viewModel.isSwitching)

            viewModel.setSubscribed(false)
            viewModel.isSubscribed.awaitValue { !it }
            assertEquals(2, harness.published(SubscribedMuteSetsListEvent.KIND).size)
            assertEquals(emptyList(), harness.reported)
        }

    @Test
    fun aFailedSubscribeLeavesTheSwitchOff() =
        runTest {
            val refusing = RefusingSigner(NostrSignerInternal(harness.keyPair), refuseSignKinds = setOf(SubscribedMuteSetsListEvent.KIND))
            val viewModel = editorOn(harness.account(refusing))

            viewModel.setSubscribed(true)

            assertIs<SignerExceptions.ManuallyUnauthorizedException>(harness.reported.single(), "the signer's error is shown")
            assertFalse(viewModel.isSwitching)
            withContext(Dispatchers.Default) { delay(200) }
            assertFalse(viewModel.isSubscribed.value)
            assertEquals(emptyList(), harness.published(SubscribedMuteSetsListEvent.KIND))
        }

    @Test
    fun deletingASubscribedSetAlsoUnsubscribes() =
        runTest {
            val viewModel = subscribedEditorOn(harness.account())

            var deleted = false
            viewModel.delete { deleted = true }

            assertTrue(deleted)
            assertEquals(1, harness.published(DeletionRequestEvent.KIND).size)
            assertEquals(2, harness.published(SubscribedMuteSetsListEvent.KIND).size, "the create's subscription, then the delete's unsubscribe")
            viewModel.isSubscribed.awaitValue { !it }
            viewModel.set.awaitValue { it == null }
            assertEquals(emptyList(), harness.reported)
        }

    @Test
    fun deletingAnUnsubscribedSetSendsOnlyTheDeletion() =
        runTest {
            val viewModel = editorOn(harness.account())
            var deleted = false
            viewModel.delete { deleted = true }

            assertTrue(deleted)
            assertEquals(1, harness.published(DeletionRequestEvent.KIND).size)
            assertEquals(emptyList(), harness.published(SubscribedMuteSetsListEvent.KIND))
        }

    @Test
    fun aFailedUnsubscribeAfterTheDeleteStillLeavesAndIsReported() =
        runTest {
            val refusing = RefusingSigner(NostrSignerInternal(harness.keyPair))
            val viewModel = subscribedEditorOn(harness.account(refusing))

            refusing.refuseSignKinds = setOf(SubscribedMuteSetsListEvent.KIND)
            var reportedWhenLeft = -1
            viewModel.delete { reportedWhenLeft = harness.reported.size }

            assertEquals(0, reportedWhenLeft, "the editor leaves before the error is shown")
            assertIs<SignerExceptions.ManuallyUnauthorizedException>(harness.reported.single())
            assertEquals(1, harness.published(DeletionRequestEvent.KIND).size, "the deletion is not undone")
            viewModel.set.awaitValue { it == null }
            assertTrue(viewModel.isSubscribed.value, "the leftover subscription stays for the hub to show")
        }

    @Test
    fun aSetMissingFromTheAccountsSetsIsNotFound() =
        runTest {
            val viewModel = harness.track(MuteSetEditorViewModel(harness.account(), "missing", harness.launcher))
            assertNull(viewModel.set.value)
            assertFalse(viewModel.isSubscribed.value)

            viewModel.type("hwl-test-one.example")
            viewModel.addWord()
            assertEquals("hwl-test-one.example", viewModel.wordToAdd, "nothing to add to")
            assertNull(viewModel.refusal, "not found is not a refusal")
            assertEquals(emptyList(), harness.client.published)
        }

    @Test
    fun aSecondTapWhileAWriteIsInFlightSendsNothingMore() =
        runTest {
            val viewModel = editorOn(harness.account(), launcher = harness.holdingLauncher)

            viewModel.type("hwl-test-one.example")
            viewModel.addWord()
            assertFalse(viewModel.canAdd, "(+) is off while the word is signed")
            viewModel.addWord()
            viewModel.type("typed-after-the-tap.example")
            viewModel.setSubscribed(true)
            viewModel.setSubscribed(true)
            assertEquals(2, harness.held.size, "one add and one subscribe")

            harness.runHeld()
            assertEquals(listOf("hwl-test-one.example"), storedWords(viewModel), "the word sent is the one tapped")
            assertEquals("typed-after-the-tap.example", viewModel.wordToAdd, "what was typed since stays")
            assertEquals(1, harness.published(SubscribedMuteSetsListEvent.KIND).size)

            viewModel.delete {}
            viewModel.delete {}
            assertEquals(1, harness.held.size)
            harness.runHeld()
            assertEquals(1, harness.published(DeletionRequestEvent.KIND).size)
        }
}
