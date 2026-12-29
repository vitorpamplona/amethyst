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
package com.vitorpamplona.amethyst.commons.ui.note.types

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import com.vitorpamplona.amethyst.commons.catallax.state.CatallaxTaskState
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNote
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteReplies
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteZaps
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.catallax.task.CatallaxTaskEvent

/**
 * Where the task in [note] stands, kept current while it shows: the patron's note (where bids,
 * zaps and conclusions hang) and the copies its arbiter and worker sign under the patron's `d`,
 * each loaded from relays when this device lacks it. [note] may be any of those copies.
 */
@Composable
fun observeCatallaxTask(
    note: Note,
    accountViewModel: AccountViewModel,
): CatallaxTaskState? {
    val base by observeNote(note, accountViewModel)
    val baseTask = base.note.event as? CatallaxTaskEvent ?: return null

    val home = remember(baseTask.patronAddress()) { if (baseTask.isPatronsVersion()) note else LocalCache.getOrCreateAddressableNote(baseTask.patronAddress()) }
    val homeState by observeNote(home, accountViewModel)
    val replies by observeNoteReplies(home, accountViewModel)
    val zaps by observeNoteZaps(home, accountViewModel)
    val homeTask = homeState.note.event as? CatallaxTaskEvent

    // The arbiter's and the worker's copies, at their own addresses under the patron's `d`.
    val roles = homeTask ?: baseTask
    val copies =
        CatallaxTaskState.versionAddresses(roles).filter { it != home.address() }.map { address ->
            key(address) {
                val copy = remember(address) { LocalCache.getOrCreateAddressableNote(address) }
                val copyState by observeNote(copy, accountViewModel)
                copyState.note.event as? CatallaxTaskEvent
            }
        }

    return remember(baseTask, homeTask, copies, replies, zaps) {
        val versions = CatallaxTaskState.versions(*(listOfNotNull(homeTask, baseTask) + copies.filterNotNull()).toTypedArray())
        CatallaxTaskState.of(home, versions)
    }
}
