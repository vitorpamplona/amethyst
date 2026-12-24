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
package com.vitorpamplona.amethyst.commons.relayClient.observer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import com.vitorpamplona.amethyst.commons.frontpage.PaperSources
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.relayClient.reqCommand.event.EventFinderFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.relayClient.user.UserFinderFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Loads what the edition in [html] cites while it shows ([PaperSources]): each Source's post
 * through the event finder, each named person (bylines and the posts' authors) through the user
 * finder. Both follow the outbox model, so a post is asked for on its author's relays and the
 * hints the app holds, and an author's relay list and profile come with them. A tapped Source
 * then opens from the cache, its author already named.
 */
@Composable
fun PaperSourcesSubscription(
    html: String?,
    accountViewModel: AccountViewModel,
) {
    val cache = accountViewModel.account.cache
    val cited by produceState(CitedInCache.EMPTY, html, cache) {
        value =
            if (html == null) {
                CitedInCache.EMPTY
            } else {
                // A page is tens of kilobytes of markup: read off the main thread.
                withContext(Dispatchers.Default) {
                    val sources = PaperSources.of(html)
                    if (sources.isEmpty()) CitedInCache.EMPTY else CitedInCache(sources.notes(cache), sources.users(cache))
                }
            }
    }
    cited.notes.forEach { note -> key(note.idHex) { EventFinderFilterAssemblerSubscription(note, accountViewModel) } }
    cited.users.forEach { user -> key(user.pubkeyHex) { UserFinderFilterAssemblerSubscription(user, accountViewModel) } }
}

@Immutable
private class CitedInCache(
    val notes: List<Note>,
    val users: List<User>,
) {
    companion object {
        val EMPTY = CitedInCache(emptyList(), emptyList())
    }
}
