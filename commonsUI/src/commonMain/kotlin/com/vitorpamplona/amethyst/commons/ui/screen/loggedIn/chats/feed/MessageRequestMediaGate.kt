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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.feed

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.privateChats.holdsRemoteMedia
import com.vitorpamplona.amethyst.commons.model.privateChats.isMessageRequest
import com.vitorpamplona.amethyst.commons.model.privateChats.messageRequestFlow
import com.vitorpamplona.amethyst.commons.ui.components.LocalRemoteMediaGate
import com.vitorpamplona.amethyst.commons.ui.components.RemoteMediaGate
import com.vitorpamplona.amethyst.commons.ui.state.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKey
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKeyable

/**
 * Whether the DM on screen is still a message request (the New Requests tab). Set once by the chat
 * screen; [HoldMessageRequestMedia] turns it into each message's [LocalRemoteMediaGate].
 */
val LocalChatIsMessageRequest = compositionLocalOf { false }

/** [isMessageRequest], live: following, replying or pinning turns it off with the chat open. */
@Composable
fun observeIsMessageRequest(
    room: ChatroomKey,
    accountViewModel: AccountViewModel,
): Boolean {
    val account = accountViewModel.account
    val flow = remember(account, room) { account.messageRequestFlow(room) }
    val initial = remember(account, room) { account.isMessageRequest(room) }
    val isRequest by flow.collectAsStateWithLifecycle(initial)
    return isRequest
}

/**
 * Draws one message of the chat on screen, its remote media held for a tap when the chat is a
 * message request and the message is not mine. Outside a request it changes nothing.
 */
@Composable
fun HoldMessageRequestMedia(
    note: Note,
    accountViewModel: AccountViewModel,
    content: @Composable () -> Unit,
) = ProvideMessageGate(LocalChatIsMessageRequest.current, note, accountViewModel, content)

/** [HoldMessageRequestMedia] for a DM drawn outside its chat (Notifications): the message names its own room. */
@Composable
fun HoldMessageRequestMediaOutsideChat(
    note: Note,
    accountViewModel: AccountViewModel,
    content: @Composable () -> Unit,
) {
    val room = remember(note.event) { (note.event as? ChatroomKeyable)?.chatroomKey(accountViewModel.userProfile().pubkeyHex) }
    ProvideMessageGate(room != null && observeIsMessageRequest(room, accountViewModel), note, accountViewModel, content)
}

@Composable
private fun ProvideMessageGate(
    isMessageRequest: Boolean,
    note: Note,
    accountViewModel: AccountViewModel,
    content: @Composable () -> Unit,
) {
    // Always provided, never wrapped conditionally: the message must not be rebuilt when the chat becomes known.
    val held = holdsRemoteMedia(isMessageRequest, accountViewModel.isLoggedUser(note.author))
    CompositionLocalProvider(LocalRemoteMediaGate provides if (held) RemoteMediaGate.HELD else RemoteMediaGate.OPEN, content = content)
}
