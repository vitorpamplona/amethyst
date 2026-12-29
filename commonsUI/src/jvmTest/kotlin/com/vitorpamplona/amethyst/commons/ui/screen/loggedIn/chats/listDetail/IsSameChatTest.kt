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

import com.vitorpamplona.amethyst.commons.model.navigation.Route
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IsSameChatTest {
    @Test
    fun roomMatchesRegardlessOfMemberOrderAndComposerExtras() {
        assertTrue(isSameChat(Route.Room("a,b", message = "hi", draftId = "d"), Route.Room("b,a")))
        assertFalse(isSameChat(Route.Room("a,b"), Route.Room("a,c")))
    }

    @Test
    fun channelsIgnoreDraftsAndReplies() {
        assertTrue(isSameChat(Route.PublicChatChannel("c", draftId = "d", replyTo = "r"), Route.PublicChatChannel("c")))
        assertTrue(isSameChat(Route.Concord("x", "y", replyTo = "r"), Route.Concord("x", "y")))
        assertFalse(isSameChat(Route.Concord("x", "y"), Route.Concord("x", "z")))
        assertTrue(isSameChat(Route.MarmotGroupChat("g", message = "m"), Route.MarmotGroupChat("g")))
        assertTrue(isSameChat(Route.GeohashChat("u4pr", teleported = true), Route.GeohashChat("u4pr")))
    }

    @Test
    fun relayGroupMatchesOnIdAndRelayAcrossThreadsAndChat() {
        assertTrue(isSameChat(Route.RelayGroupThreads("g", "wss://r"), Route.RelayGroup("g", "wss://r")))
        assertTrue(isSameChat(Route.RelayGroup("g", "wss://r", inviteCode = "c"), Route.RelayGroupThreads("g", "wss://r")))
        assertFalse(isSameChat(Route.RelayGroup("g", "wss://r"), Route.RelayGroup("g", "wss://other")))
    }

    @Test
    fun differentKindsNeverMatch() {
        assertFalse(isSameChat(Route.PublicChatChannel("a"), Route.MarmotGroupChat("a")))
        assertFalse(isSameChat(Route.EphemeralChat("a", "wss://r"), Route.RelayGroup("a", "wss://r")))
    }
}
