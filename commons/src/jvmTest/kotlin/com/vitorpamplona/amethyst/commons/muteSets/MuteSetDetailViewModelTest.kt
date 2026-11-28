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
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetEditResult
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetWordRules
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.OwnedMuteSet
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSet
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.MuteSetSubscriptionResult
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.RefusingSigner
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The detail screen of someone else's mute set: where it reads the set from, and Subscribe. */
@OptIn(ExperimentalCoroutinesApi::class)
class MuteSetDetailViewModelTest {
    private val harness = MuteSetScreenHarness()
    private val curator = NostrSignerInternal(KeyPair())
    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://hwl-curator-relay.example")!!

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() {
        harness.scope.cancel()
        Dispatchers.resetMain()
    }

    /** A set by the curator, with a fresh `d` tag, signed but not in the cache yet. */
    private suspend fun curatorSet(words: List<String> = listOf("hwl-detail-one.example", "hwl-detail-two.example", "hwl-detail-three.example")): MuteSetEvent = curator.sign(MuteSetEvent.build("Phishing domains", "Domains used in drainer posts.", words))

    /** [set] in the cache, as the relay [relay] delivered it. */
    private fun deliver(set: MuteSetEvent) {
        harness.pin(set.address())
        assertTrue(LocalCache.justConsume(set, relay, true))
    }

    private fun detailOf(
        account: Account,
        set: MuteSetEvent,
        launcher: SignerLauncher = harness.launcher,
    ) = MuteSetDetailViewModel(account, set.pubKey, set.dTag(), launcher)

    private fun subscriptionsOf(account: Account) = account.subscribedMuteSetsList.flow.value

    @Test
    fun aSetTheAccountDoesNotSubscribeToIsReadFromItsNote() =
        runTest {
            val set = curatorSet()
            deliver(set)
            val viewModel = detailOf(harness.account(), set)

            val detail = assertNotNull(viewModel.detail.awaitValue { it != null })
            assertEquals("Phishing domains", detail.set.title)
            assertEquals(set.words(), detail.set.distinctWords)
            assertFalse(detail.isSubscribed)
            assertFalse(detail.isOverLimit)
            assertFalse(detail.isTooLong)
            assertEquals(3, detail.wordsThatApply)
            assertFalse(viewModel.isOwn)
        }

    @Test
    fun subscribePassesTheRelayTheSetWasSeenOnAndTheStateFollowsTheList() =
        runTest {
            val set = curatorSet()
            deliver(set)
            val account = harness.account()
            val viewModel = detailOf(account, set)
            viewModel.detail.awaitValue { it != null }

            viewModel.setSubscribed(true)

            assertTrue(viewModel.detail.awaitValue { it?.isSubscribed == true }!!.isSubscribed)
            assertEquals(relay, subscriptionsOf(account).single { it.address == set.address() }.relayHint)
            assertEquals(1, harness.published(SubscribedMuteSetsListEvent.KIND).size)
            assertFalse(viewModel.isSwitching)

            viewModel.setSubscribed(false)

            viewModel.detail.awaitValue { it?.isSubscribed == false }
            assertEquals(emptyList(), subscriptionsOf(account).filter { it.address == set.address() })
            assertEquals(2, harness.published(SubscribedMuteSetsListEvent.KIND).size)
            assertEquals(emptyList(), harness.reported)
        }

    @Test
    fun aFailedSubscribeLeavesTheStateAndReportsTheFailure() =
        runTest {
            val set = curatorSet()
            deliver(set)
            val refusing = RefusingSigner(NostrSignerInternal(harness.keyPair), refuseSignKinds = setOf(SubscribedMuteSetsListEvent.KIND))
            val viewModel = detailOf(harness.account(refusing), set)
            viewModel.detail.awaitValue { it != null }

            viewModel.setSubscribed(true)

            assertIs<SignerExceptions.ManuallyUnauthorizedException>(harness.reported.single(), "the signer's error is shown")
            assertFalse(viewModel.isSwitching)
            withContext(Dispatchers.Default) { delay(200) }
            assertFalse(viewModel.detail.value!!.isSubscribed, "the button shows what the list says")
            assertEquals(emptyList(), harness.published(SubscribedMuteSetsListEvent.KIND))
        }

    @Test
    fun aSecondTapWhileAWriteIsInFlightSendsNothingMore() =
        runTest {
            val set = curatorSet()
            deliver(set)
            val viewModel = detailOf(harness.account(), set, harness.holdingLauncher)
            viewModel.detail.awaitValue { it != null }

            viewModel.setSubscribed(true)
            assertTrue(viewModel.isSwitching)
            viewModel.setSubscribed(true)
            assertEquals(1, harness.held.size, "the second tap is dropped")

            harness.runHeld()
            assertFalse(viewModel.isSwitching)
            viewModel.detail.awaitValue { it?.isSubscribed == true }
            assertEquals(1, harness.published(SubscribedMuteSetsListEvent.KIND).size)
        }

    @Test
    fun aSetThatArrivesAfterTheScreenOpenedIsPickedUp() =
        runTest {
            val set = curatorSet()
            harness.pin(set.address())
            val viewModel = detailOf(harness.account(), set)
            assertNull(viewModel.detail.value, "nothing to show yet")

            deliver(set)

            assertEquals(
                set.title(),
                viewModel.detail
                    .awaitValue { it != null }!!
                    .set.title,
            )
        }

    @Test
    fun aSetDeletedWhileOpenBecomesNotFound() =
        runTest {
            val set = curatorSet()
            deliver(set)
            val viewModel = detailOf(harness.account(), set)
            viewModel.detail.awaitValue { it != null }

            assertTrue(LocalCache.justConsume(curator.sign(DeletionRequestEvent.build(listOf(set))), relay, true))

            assertNull(viewModel.detail.awaitValue { it == null })
        }

    @Test
    fun aSetLongerThanAListMayBeIsTooLongToApplyInFull() =
        runTest {
            val set = curatorSet(words = List(MuteSetWordRules.MAX_WORDS_PER_SET + 5) { "hwl-long-$it.example" })
            deliver(set)
            val viewModel = detailOf(harness.account(), set)

            val detail = viewModel.detail.awaitValue { it != null }!!
            assertTrue(detail.isTooLong)
            assertEquals(MuteSetWordRules.MAX_WORDS_PER_SET, detail.wordsThatApply)
            assertEquals(MuteSetWordRules.MAX_WORDS_PER_SET + 5, detail.set.distinctWords.size, "the screen lists every word")
        }

    @Test
    fun aSubscribedSetPastTheTotalLimitIsOverTheLimit() =
        runTest {
            val account = harness.account()
            // Five full sets fill the total; the one after them is over it, however small.
            val fullSets = List(MuteSetWordRules.MAX_SUBSCRIBED_WORDS_TOTAL / MuteSetWordRules.MAX_WORDS_PER_SET) { n -> curatorSet(words = List(MuteSetWordRules.MAX_WORDS_PER_SET) { "hwl-full-$n-$it.example" }) }
            fullSets.forEach {
                deliver(it)
                account.subscribeToMuteSet(it.address(), relay)
            }
            val set = curatorSet()
            deliver(set)
            val viewModel = detailOf(account, set)

            viewModel.setSubscribed(true)

            account.subscribedMuteSets.flow.awaitValue { rows -> rows.any { it.address == set.address() && it.state == SubscribedMuteSet.State.OverLimit } }
            val detail = viewModel.detail.awaitValue { it?.isOverLimit == true }!!
            assertTrue(detail.isSubscribed)
            assertFalse(detail.isTooLong)
        }

    @Test
    fun everyScreenCountsASetWithARepeatedWordTheSame() =
        runTest {
            val signer = NostrSignerInternal(harness.keyPair)
            // Another client wrote one word twice.
            val repeated = signer.sign(MuteSetEvent.build("Repeats", null, listOf("hwl-twice.example", "hwl-twice.example", "hwl-once.example"), dTag = "repeats"))
            harness.consume(repeated, repeated.address())
            val account = harness.account(signer)
            assertIs<MuteSetSubscriptionResult.Signed>(account.subscribeToMuteSet(repeated.address(), null))

            val hubAndEditor =
                account.ownedMuteSets.flow
                    .awaitValue { sets -> sets.any { it.identifier == "repeats" } }
                    .single { it.identifier == "repeats" }
            val subscribedRow =
                account.subscribedMuteSets.flow
                    .awaitValue { rows -> rows.any { it.address == repeated.address() && it.state.applies } }
                    .single { it.address == repeated.address() }
            val card = OwnedMuteSet.of(repeated)
            val detail = MuteSetDetailViewModel(account, repeated.pubKey, repeated.dTag(), harness.launcher).detail.awaitValue { it != null }!!

            assertEquals(2, hubAndEditor.distinctWords.size)
            assertEquals(2, card.distinctWords.size)
            assertEquals(2, detail.set.distinctWords.size)
            assertEquals(2, detail.wordsThatApply, "Subscribed · hiding N words")
            assertEquals(2, subscribedRow.words.size, "the hub's subscribed row")
        }

    @Test
    fun theAccountsOwnSetIsOwn() =
        runTest {
            val account = harness.account()
            val own = assertIs<MuteSetEditResult.Signed<MuteSetEvent>>(account.createMuteSet("Mine", null)).event
            assertTrue(MuteSetDetailViewModel(account, own.pubKey, own.dTag(), harness.launcher).isOwn)
        }
}
