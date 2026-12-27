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

import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.cache.filter
import com.vitorpamplona.amethyst.commons.model.nip85TrustedAssertions.UserAssertionsState
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.UserAssertionEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Who this account hides as spam: the authors the cache's filter caught, except the account itself,
 * the people it follows and the ones it cleared, here or on their contact card.
 */
class SpamFlagsState(
    private val me: HexKey,
    private val cache: LocalCache,
    private val hiddenUsers: HiddenUsersState,
    private val userAssertions: UserAssertionsState,
    private val followsFlow: Flow<Set<HexKey>>,
    private val follows: () -> Set<HexKey>,
    private val scope: CoroutineScope,
) {
    /** Authors whose card is being read, one reader each. */
    private val reading = MutableStateFlow<Set<HexKey>>(emptySet())

    fun start() {
        scope.launch {
            cache.antiSpam.flowSpam.collect { state ->
                reviewAll(
                    state.cache.spamMessages
                        .snapshot()
                        .values
                        .mapNotNullTo(LinkedHashSet()) { if (it.shouldHide()) it.pubkeyHex else null },
                )
            }
        }

        // Someone flagged before the follow list loaded, or followed since.
        scope.launch {
            followsFlow.collect { follows ->
                hiddenUsers.transientHiddenUsers.value.forEach { if (it in follows) show(it) }
            }
        }

        // The card that clears a user can arrive after their posts got them flagged.
        scope.launch {
            cache.live.newEventBundles
                .onSubscription { userAssertions.newNotes(cache.addressables.filter(UserAssertionEvent.KIND, me)) }
                .collect { newNotes ->
                    userAssertions.newNotes(newNotes)
                    newNotes.forEach { note ->
                        val card = note.event as? UserAssertionEvent ?: return@forEach
                        if (card.pubKey == me && hiddenUsers.isHidden(card.aboutUser())) readCard(card.aboutUser())
                    }
                }
        }
    }

    /** The account says [pubkeyHex] is not a spammer: shows them and the posts the filter kept out. */
    fun clear(pubkeyHex: HexKey) {
        hiddenUsers.markNotSpam(pubkeyHex)
        loadPosts(pubkeyHex)
    }

    private fun show(pubkeyHex: HexKey) {
        hiddenUsers.showUser(pubkeyHex)
        loadPosts(pubkeyHex)
    }

    private fun loadPosts(pubkeyHex: HexKey) {
        scope.launch { cache.releaseFromSpam(pubkeyHex) }
    }

    private fun isExempt(pubkeyHex: HexKey) = pubkeyHex == me || hiddenUsers.isNotSpam(pubkeyHex) || pubkeyHex in follows()

    /**
     * Hides the [spammers] of one pass of the filter that have no card, in one update of the
     * hidden users (one set copy and one rebuild for the pass, not one per spammer), and reads the
     * cards of the others.
     */
    private fun reviewAll(spammers: Collection<HexKey>) {
        var toHide: ArrayList<HexKey>? = null
        var toRead: ArrayList<HexKey>? = null
        spammers.forEach { pubkeyHex ->
            if (hiddenUsers.isHidden(pubkeyHex) || isExempt(pubkeyHex)) return@forEach
            if (userAssertions.getCard(pubkeyHex) == null) {
                (toHide ?: ArrayList<HexKey>().also { toHide = it }).add(pubkeyHex)
            } else {
                (toRead ?: ArrayList<HexKey>().also { toRead = it }).add(pubkeyHex)
            }
        }

        toHide?.let { hidden ->
            hiddenUsers.hideUsers(hidden)
            hidden.forEach { pubkeyHex ->
                // Cleared or followed in between.
                if (isExempt(pubkeyHex)) {
                    hiddenUsers.showUser(pubkeyHex)
                } else if (userAssertions.getCard(pubkeyHex) != null) {
                    // One that arrived in between went by while they weren't hidden yet.
                    readCard(pubkeyHex)
                }
            }
        }
        toRead?.forEach(::readCard)
    }

    private fun hide(pubkeyHex: HexKey) {
        hiddenUsers.hideUser(pubkeyHex)
        // Cleared or followed in between.
        if (isExempt(pubkeyHex)) hiddenUsers.showUser(pubkeyHex)
    }

    /**
     * Clears or hides [pubkeyHex] by what their card says. Apart from the collectors: a remote
     * signer can take seconds to decrypt it, and other spammers must not wait for that.
     */
    private fun readCard(pubkeyHex: HexKey) {
        if (pubkeyHex in reading.getAndUpdate { it + pubkeyHex }) return
        scope.launch {
            var read: UserAssertionEvent? = null
            try {
                read = readCardUntilAnswered(pubkeyHex)
            } finally {
                reading.update { it - pubkeyHex }
            }
            // A newer card that arrived during the last read found it busy.
            if (hiddenUsers.isHidden(pubkeyHex) && userAssertions.getCard(pubkeyHex) !== read) readCard(pubkeyHex)
        }
    }

    /** Returns the card that was read last. */
    private suspend fun readCardUntilAnswered(pubkeyHex: HexKey): UserAssertionEvent? {
        var retries = 0
        while (true) {
            val card = userAssertions.getCard(pubkeyHex)
            val notSpam = if (card == null) false else userAssertions.decryptionCache.isNotSpamOrNull(card)
            if (notSpam == true) {
                clear(pubkeyHex)
                return card
            }
            if (isExempt(pubkeyHex)) return card
            hide(pubkeyHex)
            if (notSpam == false || retries == RETRY_DELAYS_MS.size) return card
            delay(RETRY_DELAYS_MS[retries++])
        }
    }

    companion object {
        /** When to ask again a signer that failed to decrypt a card. The decryption cache refuses to for 10 s. */
        private val RETRY_DELAYS_MS = listOf(12_000L, 60_000L, 600_000L)
    }
}
