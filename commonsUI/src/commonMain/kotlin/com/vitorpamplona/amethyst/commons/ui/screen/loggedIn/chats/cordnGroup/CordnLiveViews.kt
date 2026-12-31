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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.cordnGroup

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.cordn.CordnLivePrivacy
import com.vitorpamplona.amethyst.commons.model.cordnGroups.CordnGroupChatroom
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cordn_member_online
import com.vitorpamplona.amethyst.commons.resources.cordn_typing_many
import com.vitorpamplona.amethyst.commons.resources.cordn_typing_one
import com.vitorpamplona.amethyst.commons.resources.cordn_typing_two
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.feed.types.observeUserNameByHex
import com.vitorpamplona.amethyst.commons.ui.state.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.cordn.appLiveSignals.CordnLiveRoster
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * [room]'s live state (who is online, who is typing), re-read when a signal arrives and once a
 * second for leases that ran out. Empty with no session, or where the coordinator has no live
 * signals: then nothing is shown, which never means "offline".
 */
@Composable
fun rememberCordnLiveRoom(
    room: CordnGroupChatroom,
    accountViewModel: AccountViewModel,
): CordnLiveRoster.Room {
    val roster =
        remember(room) {
            accountViewModel.account.cordnRuntime
                ?.sessionOrNull(room.coordinatorPubKey)
                ?.manager
                ?.liveRoster
        }
    val changes by (roster?.changes ?: NoChanges).collectAsStateWithLifecycle()
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(roster) {
        if (roster == null) return@LaunchedEffect
        while (true) {
            delay(1_000)
            tick++
        }
    }
    // Reciprocal, as Staircase's switches are: with "Show when I'm online" (or typing) off, nobody
    // else's presence (or typing) is shown either.
    val privacy by (accountViewModel.account.cordnRuntime?.livePrivacy ?: DefaultPrivacy).collectAsStateWithLifecycle()
    return remember(roster, changes, tick, privacy) {
        val heard = roster?.room(room.gid) ?: CordnLiveRoster.Room()
        CordnLiveRoster.Room(
            online = if (privacy.showOnline) heard.online else emptySet(),
            typing = if (privacy.showTyping) heard.typing else emptySet(),
        )
    }
}

private val NoChanges: StateFlow<Long> = MutableStateFlow(0L)

private val DefaultPrivacy: StateFlow<CordnLivePrivacy> = MutableStateFlow(CordnLivePrivacy())

/**
 * "Alice is typing…" between the conversation and the message box, in a strip of its own that
 * is there whether or not anybody is typing, so nothing above or below it moves when the line
 * comes and goes (Staircase's `TypingStrip`). A polite live region for a screen reader.
 */
@Composable
fun CordnTypingStrip(
    typing: Set<String>,
    accountViewModel: AccountViewModel,
) {
    Box(Modifier.fillMaxWidth().height(18.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
        AnimatedVisibility(visible = typing.isNotEmpty(), enter = fadeIn(), exit = fadeOut()) {
            val names = typing.sorted().take(2).map { observeUserNameByHex(it, accountViewModel) }
            val text =
                when {
                    typing.size >= 3 -> pluralStringRes(Res.plurals.cordn_typing_many, typing.size, typing.size)
                    typing.size == 2 -> stringRes(Res.string.cordn_typing_two, names[0], names[1])
                    names.isNotEmpty() -> stringRes(Res.string.cordn_typing_one, names[0])
                    else -> ""
                }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

/** The dot beside an online member in group info. */
@Composable
fun CordnOnlineDot(modifier: Modifier = Modifier) {
    val label = stringRes(Res.string.cordn_member_online)
    Box(
        modifier
            .size(10.dp)
            .background(OnlineGreen, CircleShape)
            .semantics { contentDescription = label },
    )
}

private val OnlineGreen = Color(0xFF2E9E4F)
