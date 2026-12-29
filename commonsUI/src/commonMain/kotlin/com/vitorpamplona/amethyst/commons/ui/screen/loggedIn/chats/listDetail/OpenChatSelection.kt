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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.listDetail

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.ui.layouts.NotSelected

/**
 * The chat open in the detail pane beside a chat list, so the list can mark its row. Null when no
 * chat is open beside the list, which includes every single-pane layout: there the chat covers the
 * list, and nothing should look selected when the user comes back to it.
 *
 * The state, not its value: rows read it while drawing ([rememberIsOpenChat]), so opening a chat
 * redraws the list instead of recomposing every row in it.
 */
val LocalOpenChat = staticCompositionLocalOf<State<Route?>?> { null }

/**
 * Whether the chat [row] would open is the one open in the detail pane beside the list, as a
 * function to call while drawing (`ChatHeaderLayout`'s `selected`), not during composition.
 */
@Composable
fun rememberIsOpenChat(row: Route): () -> Boolean {
    val open = LocalOpenChat.current ?: return NotSelected
    return remember(open, row) { { open.value?.let { isSameChat(it, row) } == true } }
}

/**
 * Whether two routes open the same chat. Only the chat's identity counts, not what a route carries
 * along to the composer (a draft, a reply, a message): a chat opened from a share or a notification
 * is the same chat as its row in the list. A NIP-29 forum's thread list and its chat are one room.
 */
fun isSameChat(
    a: Route,
    b: Route,
): Boolean =
    when (a) {
        is Route.Room -> b is Route.Room && (a.id == b.id || a.toKey() == b.toKey())
        is Route.PublicChatChannel -> b is Route.PublicChatChannel && a.id == b.id
        is Route.EphemeralChat -> b is Route.EphemeralChat && a.id == b.id && a.relayUrl == b.relayUrl
        is Route.GeohashChat -> b is Route.GeohashChat && a.geohash == b.geohash
        is Route.RelayGroup -> isSameRelayGroup(a.id, a.relayUrl, b)
        is Route.RelayGroupThreads -> isSameRelayGroup(a.id, a.relayUrl, b)
        is Route.Concord -> b is Route.Concord && a.communityId == b.communityId && a.channelId == b.channelId
        is Route.MarmotGroupChat -> b is Route.MarmotGroupChat && a.nostrGroupId == b.nostrGroupId
        is Route.CordnGroupChat -> b is Route.CordnGroupChat && a.coordinatorPubKey == b.coordinatorPubKey && a.gid == b.gid
        else -> a == b
    }

private fun isSameRelayGroup(
    id: String,
    relayUrl: String,
    other: Route,
): Boolean =
    when (other) {
        is Route.RelayGroup -> other.id == id && other.relayUrl == relayUrl
        is Route.RelayGroupThreads -> other.id == id && other.relayUrl == relayUrl
        else -> false
    }
