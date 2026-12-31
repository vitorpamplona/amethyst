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
package com.vitorpamplona.amethyst.commons.lists.quietFollows

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetScreenHarness
import com.vitorpamplona.amethyst.commons.muteSets.awaitValue
import com.vitorpamplona.amethyst.commons.notices.PeopleListNotice
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip02FollowList.tags.ContactTag
import com.vitorpamplona.quartz.nip51Lists.followSet.FollowSetEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Quiet follows on a real [Account]: the follow list and people lists it publishes, and what undo
 * puts back. The relays are the harness's: they answer every REQ with [MuteSetScreenHarness.RecordingClient.relays].
 */
class QuietFollowsViewModelTest {
    private val harness = MuteSetScreenHarness()
    private val month = 2_629_746L
    private val now = TimeUtils.now()

    // LocalCache holds notes weakly: these keep the cached ones alive.
    private val pins = mutableListOf<Note>()

    @AfterTest
    fun tearDown() = harness.close()

    private class Person {
        val signer = NostrSignerInternal(KeyPair())
        val hex: HexKey get() = signer.pubKey

        suspend fun note(monthsAgo: Double): Event = signer.sign(EventTemplate<Event>(TimeUtils.now() - (monthsAgo * 2_629_746L).toLong(), 1, emptyArray(), "hello"))
    }

    /** An account following [contacts], seen by the view model as it opens. */
    private suspend fun accountFollowing(contacts: List<ContactTag>): Account {
        val account = harness.account()
        account.followContacts(contacts)
        account.kind3FollowList.flow.awaitValue { it.authors.containsAll(contacts.map { c -> c.pubKey }) }
        return account
    }

    private suspend fun openAndCheck(account: Account): QuietFollowsViewModel {
        val viewModel = harness.track(QuietFollowsViewModel())
        viewModel.init(account, "Dormant")
        viewModel.uiState.awaitValue { !it.isChecking && it.total > 0 }
        return viewModel
    }

    private fun contactList(account: Account): ContactListEvent? = account.kind3FollowList.getFollowListEvent()

    @Test
    fun moveMakesTheListUnfollowsAndUndoPutsBackTheOriginalEntries() =
        runTest {
            val quiet = Person()
            val alsoQuiet = Person()
            val active = Person()
            harness.client.relays = listOf(quiet.note(8.0), alsoQuiet.note(14.0), active.note(0.5))

            val account =
                accountFollowing(
                    listOf(
                        ContactTag(quiet.hex, null, "Old friend"),
                        ContactTag(alsoQuiet.hex, null, null),
                        ContactTag(active.hex, null, null),
                    ),
                )
            val viewModel = openAndCheck(account)

            val state = viewModel.uiState.value
            assertEquals(setOf(QuietBucket.SIX_TO_TWELVE_MONTHS, QuietBucket.ONE_TO_TWO_YEARS), state.groups.map { it.bucket }.toSet())
            assertEquals(setOf(quiet.hex, alsoQuiet.hex), state.selected.map { it.pubkeyHex }.toSet())
            // The one who posted two weeks ago is counted in the header's bar, not listed.
            assertEquals(1, state.active)

            viewModel.move(state.selected)

            val moved =
                assertIs<QuietOutcome.Moved>(
                    viewModel.uiState
                        .awaitValue { it.outcomes.isNotEmpty() }
                        .outcomes
                        .single(),
                )
            assertTrue(moved.unfollowed)
            // Derived on another dispatcher, so it can lag behind the move.
            account.kind3FollowList.flow.awaitValue { it.authors == setOf(active.hex) }
            val list = assertIs<FollowSetEvent>(harness.published(FollowSetEvent.KIND).last())
            assertEquals("Dormant", list.title())
            // Moved out of the blocks: nobody left to act on.
            assertTrue(
                viewModel.uiState.value.groups
                    .isEmpty(),
            )

            viewModel.undo(moved)

            account.kind3FollowList.flow.awaitValue { it.authors.size == 3 }
            val restored = contactList(account)!!.follows().single { it.pubKey == quiet.hex }
            assertEquals("Old friend", restored.petname)
            // The screen's state is derived on Dispatchers.Default from the ViewModel's own collector of
            // the follow list, so it catches up after the account's flow: wait for it, not read it once.
            val after = viewModel.uiState.awaitValue { it.outcomes.isEmpty() && it.quietCount == 2 }
            assertTrue(after.outcomes.isEmpty())
            assertEquals(2, after.quietCount)
        }

    @Test
    fun aSecondMoveToTheNewListAddsToItInsteadOfMakingAnother() =
        runTest {
            val first = Person()
            val second = Person()
            harness.client.relays = listOf(first.note(8.0), second.note(30.0))
            val viewModel = openAndCheck(accountFollowing(listOf(ContactTag(first.hex, null, null), ContactTag(second.hex, null, null))))
            viewModel.setKeepFollowing(true)

            val one =
                viewModel.uiState.value.groups
                    .single { it.bucket == QuietBucket.SIX_TO_TWELVE_MONTHS }
                    .people
                    .map { it.user }
            val two =
                viewModel.uiState.value.groups
                    .single { it.bucket == QuietBucket.OVER_TWO_YEARS }
                    .people
                    .map { it.user }
            viewModel.move(one)
            viewModel.move(two)

            val outcomes =
                viewModel.uiState
                    .awaitValue { it.outcomes.size == 2 }
                    .outcomes
                    .map { it as QuietOutcome.Moved }
            assertEquals(1, outcomes.map { it.dTag }.distinct().size)
            assertIs<QuietDestination.Existing>(viewModel.uiState.value.destination)
        }

    @Test
    fun undoLeavesPeopleWhoWereAlreadyOnTheList() =
        runTest {
            val alreadyThere = Person()
            val newcomer = Person()
            harness.client.relays = listOf(alreadyThere.note(9.0), newcomer.note(9.0))
            val account = accountFollowing(listOf(ContactTag(alreadyThere.hex, null, null), ContactTag(newcomer.hex, null, null)))
            val dTag = account.createPeopleListWith("Friends", listOf(LocalCache.getOrCreateUser(alreadyThere.hex)), isPrivate = false)
            harness.pin(FollowSetEvent.createAddress(account.signer.pubKey, dTag))
            account.followSets.uiListFlow.awaitValue { lists -> lists.any { it.identifierTag == dTag } }

            val viewModel = openAndCheck(account)
            viewModel.setKeepFollowing(true)
            viewModel.setDestination(QuietDestination.Existing(dTag, "Friends"))
            viewModel.move(viewModel.uiState.value.selected)

            val moved =
                viewModel.uiState
                    .awaitValue { it.outcomes.isNotEmpty() }
                    .outcomes
                    .single() as QuietOutcome.Moved
            assertEquals(listOf(newcomer.hex), moved.addedToList.map { it.pubkeyHex })

            viewModel.undo(moved)

            val after = account.followSets.uiListFlow.awaitValue { lists -> lists.single { it.identifierTag == dTag }.publicMembers.size == 1 }
            assertEquals(
                setOf(alreadyThere.hex),
                after
                    .single { it.identifierTag == dTag }
                    .publicMembers
                    .map { it.pubkeyHex }
                    .toSet(),
            )
        }

    @Test
    fun peopleWithNoPostsFoundStartUnselected() =
        runTest {
            val silent = Person()
            harness.client.relays = emptyList()
            val viewModel = openAndCheck(accountFollowing(listOf(ContactTag(silent.hex, null, null))))

            val group =
                viewModel.uiState.value.groups
                    .single()
            assertEquals(QuietBucket.NO_POSTS_FOUND, group.bucket)
            assertFalse(group.people.single().selected)
            assertTrue(
                viewModel.uiState.value.selected
                    .isEmpty(),
            )

            viewModel.toggleGroup(group)
            assertEquals(
                listOf(silent.hex),
                viewModel.uiState
                    .awaitValue { it.selected.isNotEmpty() }
                    .selected
                    .map { it.pubkeyHex },
            )
        }

    @Test
    fun followsActiveInTheCacheAreNotAskedAbout() =
        runTest {
            val inFeed = Person()
            val quiet = Person()
            val recent = inFeed.note(0.2)
            assertTrue(LocalCache.justConsume(recent, null, true))
            pins.add(LocalCache.getOrCreateNote(recent.id))
            harness.client.relays = listOf(quiet.note(10.0))

            val viewModel = openAndCheck(accountFollowing(listOf(ContactTag(inFeed.hex, null, null), ContactTag(quiet.hex, null, null))))

            assertEquals(
                listOf(quiet.hex),
                viewModel.uiState.value.groups
                    .flatMap { g -> g.people.map { it.user.pubkeyHex } },
            )
            val askedAbout =
                harness.client.asked
                    .flatMap { (_, filter) -> filter.authors.orEmpty() }
                    .toSet()
            assertTrue(quiet.hex in askedAbout)
            assertFalse(inFeed.hex in askedAbout)
        }

    @Test
    fun aFollowListThatArrivesAfterOpeningIsChecked() =
        runTest {
            val quiet = Person()
            harness.client.relays = listOf(quiet.note(9.0))
            val account = harness.account()
            val viewModel = harness.track(QuietFollowsViewModel())
            viewModel.init(account, "Dormant")
            assertTrue(viewModel.uiState.value.isChecking)

            account.followContacts(listOf(ContactTag(quiet.hex, null, null)))

            val state = viewModel.uiState.awaitValue { !it.isChecking && it.total == 1 }
            assertEquals(listOf(quiet.hex), state.selected.map { it.pubkeyHex })
        }

    @Test
    fun aNewListNamedLikeAnExistingOneAddsToIt() =
        runTest {
            val quiet = Person()
            harness.client.relays = listOf(quiet.note(9.0))
            val account = accountFollowing(listOf(ContactTag(quiet.hex, null, null)))
            val dTag = account.createPeopleListWith("Friends", emptyList(), isPrivate = false)
            harness.pin(FollowSetEvent.createAddress(account.signer.pubKey, dTag))
            account.followSets.uiListFlow.awaitValue { lists -> lists.any { it.identifierTag == dTag } }

            val viewModel = openAndCheck(account)
            viewModel.setKeepFollowing(true)
            viewModel.setDestination(QuietDestination.NewList("friends"))
            viewModel.move(viewModel.uiState.value.selected)

            val moved =
                viewModel.uiState
                    .awaitValue { it.outcomes.isNotEmpty() }
                    .outcomes
                    .single() as QuietOutcome.Moved
            assertEquals(dTag, moved.dTag)
            assertEquals(1, account.followSets.uiListFlow.value.size)
        }

    @Test
    fun movingToAListThisDeviceDoesNotHaveTellsTheUserAndUnfollowsNobody() =
        runTest {
            val quiet = Person()
            harness.client.relays = listOf(quiet.note(9.0))
            val account = accountFollowing(listOf(ContactTag(quiet.hex, null, null)))
            val viewModel = openAndCheck(account)
            viewModel.setDestination(QuietDestination.Existing("gone", "Gone"))

            val error = assertFailsWith<UserNoticeException> { viewModel.move(viewModel.uiState.value.selected) }

            assertEquals(PeopleListNotice.NotFound, error.notice)
            // The event, not the list derived from it: that one can still hold somebody just unfollowed.
            assertEquals(listOf(quiet.hex), contactList(account)!!.follows().map { it.pubKey })
            // The screen state follows on another dispatcher: wait for the action to let go.
            val after = viewModel.uiState.awaitValue { !it.busy }
            assertTrue(after.outcomes.isEmpty())
        }

    @Test
    fun theBlockListIsNotOffered() =
        runTest {
            val quiet = Person()
            harness.client.relays = listOf(quiet.note(9.0))
            val account = accountFollowing(listOf(ContactTag(quiet.hex, null, null)))
            val blocked =
                FollowSetEvent.create(
                    title = "Blocked",
                    publicMembers = emptyList(),
                    privateMembers = emptyList(),
                    signer = account.signer,
                    dTag = FollowSetEvent.BLOCK_LIST_D_TAG,
                )
            assertTrue(LocalCache.justConsume(blocked, null, true))
            harness.pin(blocked.address())
            account.followSets.uiListFlow.awaitValue { lists -> lists.any { it.identifierTag == FollowSetEvent.BLOCK_LIST_D_TAG } }

            val viewModel = openAndCheck(account)

            assertTrue(viewModel.peopleLists.value.none { it.identifierTag == FollowSetEvent.BLOCK_LIST_D_TAG })
        }
}
