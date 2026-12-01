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
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSet
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.subscribedSet
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.MuteTag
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
import kotlin.test.assertSame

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
}
