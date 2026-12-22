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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.claudecode.NoteCards
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.show_more
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.NoteCompose
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.feed.ChatroomMessageCompose
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKeyable

/** How many cards a read shows before "Show More". */
private const val FOLDED = 10

/**
 * The notes a read returned ([NoteCards]), drawn as the app's own screens draw them: messages as
 * the Messages screen's bubbles, oldest at the top, everything else as feed cards. Only what the
 * app's cache holds shows: anything else (a group message kept outside it) is left to the tool's
 * text. Replying to a message opens its conversation with the message quoted.
 */
@Composable
fun AssistantNoteCards(
    tool: String,
    result: String,
    accountViewModel: AccountViewModel,
    nav: INav,
    modifier: Modifier = Modifier,
) {
    val style = NoteCards.styleOf(tool) ?: return
    val account = accountViewModel.account
    val notes = remember(result, account) { NoteCards.notesIn(result, style, account) }
    if (notes.isEmpty()) return
    var all by rememberSaveable(result) { mutableStateOf(false) }
    // Messages fold from the oldest, so the newest stay in view; notes from the end of the list.
    val shown =
        when {
            all || notes.size <= FOLDED -> notes
            style == NoteCards.Style.MESSAGES -> notes.takeLast(FOLDED)
            else -> notes.take(FOLDED)
        }
    val more: @Composable () -> Unit = { if (shown.size < notes.size) TextButton(onClick = { all = true }) { Text(stringRes(Res.string.show_more)) } }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (style == NoteCards.Style.NOTES) 8.dp else 0.dp)) {
        when (style) {
            NoteCards.Style.MESSAGES -> {
                more()
                val me = account.signer.pubKey
                val onReply: (Note) -> Unit = { note ->
                    (note.event as? ChatroomKeyable)?.let { nav.nav(Route.Room(it.chatroomKey(me), replyId = note.idHex)) }
                }
                shown.forEach { note ->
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

            NoteCards.Style.NOTES -> {
                shown.forEach { note -> NoteCompose(baseNote = note, quotesLeft = 1, accountViewModel = accountViewModel, nav = nav) }
                more()
            }
        }
    }
}
