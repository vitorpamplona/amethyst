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
package com.vitorpamplona.amethyst.commons.notifications

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationTarget
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKey
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import io.mockk.every
import io.mockk.mockk
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SystemNotificationRulesTest {
    private val me = "a".repeat(64)
    private val friend = "b".repeat(64)
    private val id = "c".repeat(64)
    private val toMe = arrayOf(arrayOf("p", me))
    private val account = mockk<Account>(relaxed = true) { every { signer.pubKey } returns me }

    private fun noteOf(event: Event) = Note(event.id).also { it.event = event }

    private fun dm() = noteOf(ChatMessageEvent(id, friend, 1L, toMe, "secret", ""))

    private fun textNote(sig: String) = noteOf(TextNoteEvent(id, friend, 1L, toMe, "hi", sig))

    private fun routeOf(target: NotificationTarget) = NotificationClickRules.routeFor(target, account)

    @Test
    fun aPublicNoteOpensByItsId() {
        assertEquals(NotificationTarget.Note(id), SystemNotificationRules.targetOf(account, textNote(sig = "d".repeat(128))))
    }

    @Test
    fun aMessageOpensItsChatWithoutTheMessageInTheCache() {
        // By the message's id, a tap after a restart would ask relays for a private event.
        assertEquals(Route.Room(ChatroomKey(setOf(friend))), routeOf(SystemNotificationRules.targetOf(account, dm())))
    }

    @Test
    fun aPrivateNoteIsNeverLookedUpOnRelays() {
        assertEquals(Route.EventRedirect(id, isPrivate = true), routeOf(SystemNotificationRules.targetOf(account, textNote(sig = ""))))
    }

    @Test
    fun aMessageRequestStaysQuiet() {
        val room = ChatroomKey(setOf(friend))
        every { account.isKnownChatroom(room, any<HexKey>()) } returns false
        assertFalse(SystemNotificationRules.isFromKnownChat(account, dm()))

        every { account.isKnownChatroom(room, friend) } returns true
        assertTrue(SystemNotificationRules.isFromKnownChat(account, dm()))
        assertTrue(SystemNotificationRules.isFromKnownChat(account, textNote(sig = "")))
    }
}
