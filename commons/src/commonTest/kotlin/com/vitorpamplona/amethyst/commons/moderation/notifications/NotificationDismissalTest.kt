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
package com.vitorpamplona.amethyst.commons.moderation.notifications

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NotificationDismissalTest {
    private val me = "a".repeat(64)
    private val other = "c".repeat(64)
    private val note = "b".repeat(64)

    private fun subject(
        kind: NotifKind = NotifKind.REACTION,
        createdAt: Long? = 100,
        conversation: String? = null,
    ) = NotificationSubject.of(
        NotificationSpec(
            title = "t",
            body = "b",
            kind = kind,
            target = NotificationTarget.Note(note),
            account = me,
            createdAt = createdAt,
            conversation = conversation,
        ),
    )

    @Test
    fun anEventsNotificationGoesWhenTheEventIsRead() {
        assertTrue(NotificationDismissal.OfEvent(note).covers(subject()))
        assertFalse(NotificationDismissal.OfEvent(other).covers(subject()))
    }

    @Test
    fun theTabReadsItsOwnKindsUpToItsMarker() {
        assertTrue(NotificationDismissal.OfTab(me, 100).covers(subject()))
        assertFalse(NotificationDismissal.OfTab(me, 99).covers(subject()))
        assertFalse(NotificationDismissal.OfTab(other, 100).covers(subject()))
        assertFalse(NotificationDismissal.OfTab(me, 100).covers(subject(createdAt = null)))
        assertFalse(NotificationDismissal.OfTab(me, 100).covers(subject(NotifKind.DM, conversation = "Room/1")))
    }

    @Test
    fun aChatReadsItsMessagesUpToItsMarker() {
        val message = subject(NotifKind.DM, conversation = "Room/1")
        assertTrue(NotificationDismissal.OfConversation(me, "Room/1", 100).covers(message))
        assertTrue(NotificationDismissal.OfConversation(me, "Room/1").covers(message))
        assertFalse(NotificationDismissal.OfConversation(me, "Room/1", 99).covers(message))
        assertFalse(NotificationDismissal.OfConversation(me, "Room/2", 100).covers(message))
        assertFalse(NotificationDismissal.OfConversation(other, "Room/1", 100).covers(message))
    }

    @Test
    fun aRemovedAccountLosesAllOfIts() {
        assertTrue(NotificationDismissal.OfAccount(me).covers(subject(NotifKind.DM)))
        assertFalse(NotificationDismissal.OfAccount(other).covers(subject()))
    }

    @Test
    fun aSubjectSurvivesTheOsStoringIt() {
        val full = subject(NotifKind.DM, conversation = "RelayGroup/a|b")
        assertEquals(full, NotificationSubject.decode(full.encode()))
        val empty = NotificationSubject(null, null, null, null, readOnTab = false)
        assertEquals(empty, NotificationSubject.decode(empty.encode()))
        assertNull(NotificationSubject.decode(""))
        assertNull(NotificationSubject.decode("6f1c0d7e-1111"))
    }
}
