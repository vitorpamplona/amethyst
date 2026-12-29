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
package com.vitorpamplona.amethyst.commons.catallax.dal

import com.vitorpamplona.amethyst.commons.catallax.state.CatallaxTaskState
import com.vitorpamplona.amethyst.commons.feeds.AdditiveFeedFilter
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.cache.filterIntoSet
import com.vitorpamplona.amethyst.commons.relayClient.catallax.BountiesFeedKinds
import com.vitorpamplona.quartz.catallax.arbiter.CatallaxArbiterEvent
import com.vitorpamplona.quartz.catallax.task.CatallaxTaskEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey

/**
 * The signed-in user's own contract work, newest first: the tasks where they are the patron,
 * the arbiter or the worker, open or concluded, and the arbiter services they published.
 *
 * Deliberately unfiltered by follow list: this is the user's own shelf.
 */
class BountiesMineFeedFilter(
    val account: Account,
) : AdditiveFeedFilter<Note>() {
    override fun feedKey(): String = account.userProfile().pubkeyHex + "-bounties-mine"

    override fun limit() = 200

    private fun mine() = account.userProfile().pubkeyHex

    private fun isMine(
        note: Note,
        me: HexKey,
    ): Boolean =
        when (val noteEvent = note.event) {
            is CatallaxTaskEvent -> {
                // The roles of the version that counts: an arbiter may have taken the worker off.
                val task = CatallaxTaskState.of(note)?.task ?: noteEvent
                CatallaxTaskState.isCard(note) && (task.patronKey() == me || task.arbiter()?.pubKey == me || task.worker()?.pubKey == me)
            }

            is CatallaxArbiterEvent -> {
                noteEvent.pubKey == me
            }

            else -> {
                false
            }
        }

    override fun feed(): List<Note> {
        val me = mine()
        return sort(LocalCache.addressables.filterIntoSet(BountiesFeedKinds) { _, it -> isMine(it, me) })
    }

    override fun applyFilter(newItems: Set<Note>): Set<Note> {
        val me = mine()
        return newItems.filterTo(HashSet()) { isMine(it, me) }
    }

    override fun sort(items: Set<Note>): List<Note> = items.sortedWith(compareByDescending<Note> { it.createdAt() }.thenBy { it.idHex })
}
