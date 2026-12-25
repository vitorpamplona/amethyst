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
package com.vitorpamplona.amethyst.commons.model.nip51Lists

import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.LiveHiddenUsers
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetEntries
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSet
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.subscribedSet
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.EventTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.HashtagTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.MuteTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.UserTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.WordTag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The words of the subscribed mute sets that apply join the account's own in what the matcher
 * scans, but not in [LiveHiddenUsers.hiddenWords], and only a change of those words rebuilds the
 * hidden users.
 */
class HiddenUsersStateTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val muteList = MutableStateFlow<List<MuteTag>>(listOf(WordTag("Moon")))
    private val blockList = MutableStateFlow<List<MuteTag>>(emptyList())
    private val subscribed = MutableStateFlow<List<SubscribedMuteSet>>(emptyList())
    private val state = HiddenUsersState(muteList, blockList, subscribed, scope, AccountSettings(KeyPair()))

    @AfterTest
    fun tearDown() = scope.cancel()

    private fun awaitHidden(predicate: (LiveHiddenUsers) -> Boolean) = runBlocking { withTimeout(30_000) { state.flow.first(predicate) } }

    private fun LiveHiddenUsers.scanned() = hiddenWordsMatcher.terms.map { it.lowercase }

    @Test
    fun appliedSetsAddTheirWordsAndTheOwnWordsStayApart() {
        subscribed.value = listOf(subscribedSet("spam", "airdrop", "giveaway"), subscribedSet("scam", "claim-now"))

        val hidden = awaitHidden { it.listWords.isNotEmpty() }

        assertEquals(setOf("Moon"), hidden.hiddenWords, "the Hidden Words screen keeps showing the account's own words")
        assertEquals(setOf("airdrop", "giveaway", "claim-now"), hidden.listWords)
        assertEquals(listOf("moon", "airdrop", "giveaway", "claim-now"), hidden.scanned())
    }

    @Test
    fun setsInStatesThatDoNotApplyHideNothing() {
        subscribed.value =
            listOf(
                subscribedSet("gone", "airdrop", state = SubscribedMuteSet.State.Unavailable),
                subscribedSet("big", "giveaway", state = SubscribedMuteSet.State.OverLimit),
                subscribedSet("kept", "claim-now", state = SubscribedMuteSet.State.Remembered),
            )

        val hidden = awaitHidden { it.listWords.isNotEmpty() }

        assertEquals(setOf("claim-now"), hidden.listWords)
        assertEquals(listOf("moon", "claim-now"), hidden.scanned())
    }

    @Test
    fun wordsThatDifferOnlyInCaseAreScannedOnce() {
        muteList.value = listOf(WordTag("Airdrop"), WordTag("Moon"))
        subscribed.value = listOf(subscribedSet("spam", "airdrop"), subscribedSet("scam", "airdrop", "moon"))

        val hidden = awaitHidden { it.listWords.isNotEmpty() && it.hiddenWords.size == 2 }

        assertEquals(listOf("airdrop", "moon"), hidden.scanned())
    }

    @Test
    fun aNewVersionThatOnlyRenamesASetChangesNothing() {
        subscribed.value = listOf(subscribedSet("spam", "airdrop", title = "Spam"))
        awaitHidden { it.listWords.isNotEmpty() }
        // Starting up can emit the same words twice: settle before taking the value to compare.
        runBlocking { delay(300) }
        val before = state.flow.value

        subscribed.value = listOf(subscribedSet("spam", "airdrop", title = "Crypto spam"))
        runBlocking { delay(300) }

        assertSame(before, state.flow.value, "a title change must not make the feeds refilter")
    }

    @Test
    fun aWordAddedOrAnUnsubscribeReachesTheHiddenUsers() {
        subscribed.value = listOf(subscribedSet("spam", "airdrop"))
        awaitHidden { it.listWords == setOf("airdrop") }

        subscribed.value = listOf(subscribedSet("spam", "airdrop", "giveaway"))
        awaitHidden { it.listWords == setOf("airdrop", "giveaway") }

        subscribed.value = emptyList()
        val after = awaitHidden { it.listWords.isEmpty() }
        assertEquals(listOf("moon"), after.scanned())
    }

    @Test
    fun aFlaggedSpammerKeepsTheTermsTheWordsBuilt() {
        subscribed.value = listOf(subscribedSet("spam", "airdrop"))
        val before = awaitHidden { it.listWords.isNotEmpty() }

        state.hideUser("d".repeat(64))
        val after = awaitHidden { it.spammers.isNotEmpty() }

        assertSame(before.hiddenWordsMatcher, after.hiddenWordsMatcher, "the matcher is not built again for a spammer")
    }

    @Test
    fun aPendingHideHidesTheUserBeforeTheMuteListNamesThem() {
        val pk = "e".repeat(64)
        awaitHidden { true }

        state.beginHide(pk)
        val hidden = awaitHidden { pk in it.hiddenUsers }

        assertTrue(pk !in hidden.spammers, "a mute in flight is not spam on the settings screen")
    }

    @Test
    fun aFailedMuteShowsTheUserAgain() {
        val pk = "e".repeat(64)
        state.beginHide(pk)
        awaitHidden { pk in it.hiddenUsers }

        state.endHide(pk)
        val after = awaitHidden { pk !in it.hiddenUsers }

        assertFalse(pk in after.hiddenUsers)
    }

    @Test
    fun theUserStaysHiddenOnceTheSignedListNamesThem() {
        val pk = "e".repeat(64)
        state.beginHide(pk)
        awaitHidden { pk in it.hiddenUsers }

        muteList.value = muteList.value + UserTag(pk)
        runBlocking { withTimeout(30_000) { state.awaitMuted(pk) } }
        state.endHide(pk)
        runBlocking { delay(300) }

        assertTrue(pk in state.flow.value.hiddenUsers)
    }

    @Test
    fun anUnblockShowsTheUserBeforeTheListDropsThem() {
        val pk = "f".repeat(64)
        blockList.value = listOf(UserTag(pk))
        awaitHidden { pk in it.hiddenUsers }

        state.beginShow(pk)
        awaitHidden { pk !in it.hiddenUsers }

        // The signed list no longer names them: the tap's override can go.
        blockList.value = emptyList()
        runBlocking { withTimeout(30_000) { state.awaitShown(pk) } }
        state.endShow(pk)
        runBlocking { delay(300) }

        assertFalse(pk in state.flow.value.hiddenUsers)
    }

    @Test
    fun aFailedUnblockHidesTheUserAgain() {
        val pk = "f".repeat(64)
        blockList.value = listOf(UserTag(pk))
        awaitHidden { pk in it.hiddenUsers }

        state.beginShow(pk)
        awaitHidden { pk !in it.hiddenUsers }
        state.endShow(pk)

        awaitHidden { pk in it.hiddenUsers }
    }

    @Test
    fun aDeletionHidesTheNotesUntilItFails() {
        val id = "1".repeat(64)
        state.beginDelete(listOf(id))
        awaitHidden { id in it.pendingDeletedNotes }

        state.endDelete(listOf(id))
        awaitHidden { id !in it.pendingDeletedNotes }
    }

    @Test
    fun theEntriesOfAppliedSetsHidePeopleHashtagsAndThreads() {
        val spammer = "a".repeat(64)
        val thread = "b".repeat(64)
        val entries = MuteSetEntries(users = setOf(spammer), hashtags = setOf("giveaway"), threads = setOf(thread))
        subscribed.value =
            listOf(
                subscribedSet("spam").copy(entries = entries),
                subscribedSet("gone", state = SubscribedMuteSet.State.Unavailable).copy(entries = MuteSetEntries(users = setOf("c".repeat(64)))),
            )

        val hidden = awaitHidden { !it.listEntries.isEmpty() }

        assertEquals(entries, hidden.listEntries)
        assertTrue(hidden.isUserHidden(spammer))
        assertFalse(hidden.isUserHidden("c".repeat(64)))
        assertFalse(hidden.withoutLists().isUserHidden(spammer), "the account's own lists stay apart")
    }

    @Test
    fun aListNeverHidesTheAccountItself() {
        val keys = KeyPair()
        val me = keys.pubKey.toHexKey()
        val mine = HiddenUsersState(muteList, blockList, subscribed, scope, AccountSettings(keys))
        subscribed.value = listOf(subscribedSet("spam").copy(entries = MuteSetEntries(users = setOf(me, "a".repeat(64)))))

        val hidden = runBlocking { withTimeout(30_000) { mine.flow.first { !it.listEntries.isEmpty() } } }

        assertFalse(hidden.isUserHidden(me))
        assertTrue(hidden.isUserHidden("a".repeat(64)))
    }

    @Test
    fun onlyWhatTheAccountItselfHidesCanBeUndone() {
        val mine = "d".repeat(64)
        val both = "e".repeat(64)
        val theirs = "a".repeat(64)
        val thread = "b".repeat(64)
        muteList.value = listOf(UserTag(mine), UserTag(both), HashtagTag("mine"), EventTag(both))
        subscribed.value =
            listOf(subscribedSet("spam").copy(entries = MuteSetEntries(users = setOf(theirs, both), hashtags = setOf("giveaway"), threads = setOf(thread, both))))

        val hidden = awaitHidden { mine in it.hiddenUsers && theirs in it.hiddenUsers }

        assertTrue(hidden.isUserHiddenByAccount(mine))
        assertTrue(hidden.isUserHiddenByAccount(both), "a list naming them too doesn't take the unblock away")
        assertTrue(hidden.isUserHidden(theirs))
        assertFalse(hidden.isUserHiddenByAccount(theirs))

        assertTrue(hidden.isHashtagHiddenByAccount("Mine"))
        assertTrue(hidden.isHashtagHidden("giveaway"))
        assertFalse(hidden.isHashtagHiddenByAccount("giveaway"))

        assertTrue(hidden.isThreadMutedByAccount(both))
        assertTrue(hidden.isThreadMuted(thread))
        assertFalse(hidden.isThreadMutedByAccount(thread))
        assertSame(hidden.withoutLists(), hidden.withoutLists(), "built once, however many hidden notes ask")
    }
}
