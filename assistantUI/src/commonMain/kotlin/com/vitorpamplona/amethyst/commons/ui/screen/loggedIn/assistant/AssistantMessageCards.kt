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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.assistant

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.vitorpamplona.amethyst.commons.claudecode.MessageCards
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.feed.ChatroomMessageCompose
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKeyable

/**
 * The messages a messages read ([MessageCards]) returned, drawn as the Messages screen draws them,
 * oldest at the top like a chat. Only what the app's cache holds shows: a message it can't find
 * (a group message kept outside it) is left to the tool's text. Replying opens its conversation
 * with the message quoted.
 */
@Composable
fun AssistantMessageCards(
    result: String,
    accountViewModel: AccountViewModel,
    nav: INav,
    modifier: Modifier = Modifier,
) {
    val cache = accountViewModel.account.cache
    val notes =
        remember(result, cache) {
            MessageCards
                .idsOf(result)
                .mapNotNull { cache.getNoteIfExists(it) }
                .filter { it.event != null }
                .sortedBy { it.createdAt() ?: 0 }
        }
    if (notes.isEmpty()) return
    val me = accountViewModel.account.signer.pubKey
    val onReply: (Note) -> Unit = { note ->
        (note.event as? ChatroomKeyable)?.let { nav.nav(Route.Room(it.chatroomKey(me), replyId = note.idHex)) }
    }
    Column(modifier.fillMaxWidth()) {
        notes.forEach { note ->
            ChatroomMessageCompose(
                baseNote = note,
                routeForLastRead = null,
                accountViewModel = accountViewModel,
                nav = nav,
                onWantsToReply = onReply,
                onWantsToEditDraft = {},
            )
        }
    }
}
