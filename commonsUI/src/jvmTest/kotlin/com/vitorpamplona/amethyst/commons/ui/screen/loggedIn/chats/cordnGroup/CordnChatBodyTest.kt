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

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * What the conversation area shows. Round 11 saw "No messages yet" for the second or two a
 * room took to read its stored history: an empty room only says so once that read is done.
 */
class CordnChatBodyTest {
    @Test
    fun `an empty room still reading its history shows loading, not the empty state`() {
        assertEquals(CordnChatBody.LOADING, cordnChatBody(noRows = true, historyLoaded = false))
    }

    @Test
    fun `an empty room whose history is read shows the empty state`() {
        assertEquals(CordnChatBody.EMPTY, cordnChatBody(noRows = true, historyLoaded = true))
    }

    @Test
    fun `messages show as soon as there are any, loaded or not`() {
        assertEquals(CordnChatBody.MESSAGES, cordnChatBody(noRows = false, historyLoaded = false))
        assertEquals(CordnChatBody.MESSAGES, cordnChatBody(noRows = false, historyLoaded = true))
    }
}
