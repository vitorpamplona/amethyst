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

import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetEditResult
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.MuteSetSubscriptionResult
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.RefusingSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip51Lists.muteList.MuteListEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.WordTag
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Create and rename on the mute set form, against a real account with a recording client. */
@OptIn(ExperimentalCoroutinesApi::class)
class MuteSetMetadataViewModelTest {
    private val harness = MuteSetScreenHarness()
    private val outcomes = mutableListOf<MuteSetFormOutcome>()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() {
        harness.close()
        Dispatchers.resetMain()
    }

    private fun publishedSets() = harness.published(MuteSetEvent.KIND).map { it as MuteSetEvent }

    @Test
    fun aBlankNameCannotCreate() =
        runTest {
            val viewModel = harness.track(MuteSetMetadataViewModel(harness.account(), null, harness.launcher))
            assertFalse(viewModel.canSave, "an empty name")

            viewModel.name = "   "
            assertFalse(viewModel.canSave, "a name of spaces")
            viewModel.save { outcomes += it }

            assertEquals(emptyList(), outcomes, "save does nothing while it cannot save")
            assertEquals(emptyList(), publishedSets())
        }

    @Test
    fun createCopiesTheCleanedOwnWordsOnlyWhenTheSwitchIsOn() =
        runTest {
            val signer = NostrSignerInternal(harness.keyPair)
            val muteList = MuteListEvent.create(privateMutes = listOf(WordTag("HWL-Own-Word"), WordTag("xy"), WordTag("second-word")), signer = signer)
            harness.consume(muteList, MuteListEvent.createAddress(signer.pubKey))
            val account = harness.account(signer)
            val viewModel = harness.track(MuteSetMetadataViewModel(account, null, harness.launcher))

            val toCopy = viewModel.wordsToCopy.awaitValue { it.isNotEmpty() }
            assertEquals(setOf("hwl-own-word", "second-word"), toCopy.toSet(), "lowercased, and without the too-short word")

            viewModel.name = "Switch off"
            viewModel.save { outcomes += it }
            assertEquals(emptyList(), publishedSets().single().words())

            val second = harness.track(MuteSetMetadataViewModel(account, null, harness.launcher))
            second.name = "Switch on"
            second.startFromHiddenWords = true
            second.save { outcomes += it }
            assertEquals(toCopy, publishedSets().last().words())
            assertEquals(2, outcomes.filterIsInstance<MuteSetFormOutcome.Created>().size)
        }

    @Test
    fun createSubscribesAndReportsTheNewSet() =
        runTest {
            val viewModel = harness.track(MuteSetMetadataViewModel(harness.account(), null, harness.launcher))
            viewModel.name = "  Crypto giveaway spam "
            viewModel.description = "Fake airdrops"
            viewModel.save { outcomes += it }

            val set = publishedSets().single()
            assertEquals("Crypto giveaway spam", set.title())
            assertEquals("Fake airdrops", set.description())
            val created = assertIs<MuteSetFormOutcome.Created>(outcomes.single())
            assertEquals(set.dTag(), created.identifier)
            assertIs<MuteSetSubscriptionResult.Signed>(created.subscription)
            assertEquals(1, harness.published(SubscribedMuteSetsListEvent.KIND).size)
            assertEquals(emptyList(), harness.reported)
        }

    @Test
    fun aFailedSubscriptionStillOpensTheNewSetAndIsReportedAfter() =
        runTest {
            val refusing = RefusingSigner(NostrSignerInternal(harness.keyPair), refuseSignKinds = setOf(SubscribedMuteSetsListEvent.KIND))
            val viewModel = harness.track(MuteSetMetadataViewModel(harness.account(refusing), null, harness.launcher))
            viewModel.name = "Spam"
            var reportedWhenOpened = -1
            viewModel.save {
                outcomes += it
                reportedWhenOpened = harness.reported.size
            }

            val created = assertIs<MuteSetFormOutcome.Created>(outcomes.single())
            assertEquals(publishedSets().single().dTag(), created.identifier, "the editor opens on the published set")
            assertIs<MuteSetSubscriptionResult.Failed>(created.subscription)
            assertEquals(0, reportedWhenOpened, "the editor opens before the error is shown")
            assertIs<SignerExceptions.ManuallyUnauthorizedException>(harness.reported.single())
            assertEquals(emptyList(), harness.published(SubscribedMuteSetsListEvent.KIND))
            assertTrue(viewModel.isSaving, "the form is leaving: Create stays off so a second tap makes no second set")
        }

    @Test
    fun renamingAnUnknownSetDoesNotCrash() =
        runTest {
            val viewModel = harness.track(MuteSetMetadataViewModel(harness.account(), "missing", harness.launcher))
            viewModel.name = "New name"
            viewModel.save { outcomes += it }

            assertEquals(listOf<MuteSetFormOutcome>(MuteSetFormOutcome.NotSaved), outcomes)
            assertFalse(viewModel.isSaving, "Save comes back")
            assertEquals(emptyList(), publishedSets())
            assertEquals(emptyList(), harness.reported)
        }

    @Test
    fun renameFillsTheFormAndSaves() =
        runTest {
            val account = harness.account()
            val original = assertIs<MuteSetEditResult.Signed<MuteSetEvent>>(account.createMuteSet("Old name", "Old description")).event
            harness.pin(original.address())
            account.ownedMuteSets.flow.awaitValue { sets -> sets.any { it.identifier == original.dTag() } }

            val viewModel = harness.track(MuteSetMetadataViewModel(account, original.dTag(), harness.launcher))
            assertFalse(viewModel.isNewList)
            assertEquals("Old name", viewModel.name)
            assertEquals("Old description", viewModel.description)

            viewModel.name = "New name"
            viewModel.description = ""
            viewModel.save { outcomes += it }

            assertEquals(listOf<MuteSetFormOutcome>(MuteSetFormOutcome.Saved), outcomes)
            val renamed = publishedSets().last()
            assertEquals("New name", renamed.title())
            assertEquals(null, renamed.description(), "an emptied description is removed")

            viewModel.save { outcomes += it }
            assertEquals(MuteSetFormOutcome.Saved, outcomes.last(), "saving what it already is goes back too")
        }

    @Test
    fun aSecondCreateWhileTheFirstIsSigningMakesNoSecondSet() =
        runTest {
            val viewModel = harness.track(MuteSetMetadataViewModel(harness.account(), null, harness.holdingLauncher))
            viewModel.name = "Spam"
            viewModel.save { outcomes += it }
            assertFalse(viewModel.canSave, "Create is off while the set is signed")
            viewModel.save { outcomes += it }
            assertEquals(1, harness.held.size)

            viewModel.name = "Changed after the tap"
            harness.runHeld()
            assertEquals("Spam", publishedSets().single().title(), "the name sent is the one tapped")
            assertEquals(1, outcomes.size)
        }
}
