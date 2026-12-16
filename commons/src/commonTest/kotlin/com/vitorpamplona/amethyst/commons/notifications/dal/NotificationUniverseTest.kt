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
package com.vitorpamplona.amethyst.commons.notifications.dal

import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.quartz.buzz.jobs.JobResultEvent
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The notification candidate set holds what passes [NotificationFeedFilter.mightBeANotification]
 * strongly, for the account's life: what plainly cannot reach me must not get in.
 */
class NotificationUniverseTest {
    private val me = "a".repeat(64)
    private val someoneElse = "b".repeat(64)
    private val bot = "c".repeat(64)

    private fun jobResultFor(requester: String) =
        Note("d".repeat(63) + requester.first()).also {
            it.event = JobResultEvent(it.idHex, bot, 1, arrayOf(arrayOf("p", requester)), "done", "")
        }

    @Test
    fun aJobResultForSomeoneElseIsNotACandidate() {
        assertFalse(NotificationFeedFilter.mightBeANotification(jobResultFor(someoneElse), me))
        assertTrue(NotificationFeedFilter.mightBeANotification(jobResultFor(me), me))
    }

    private fun mentionOf(
        target: String,
        vararg extra: Array<String>,
    ) = Note("e".repeat(63) + extra.size).also {
        it.event = ChatEvent(it.idHex, someoneElse, 1, arrayOf(arrayOf("p", target), *extra), "hey @me", "")
    }

    @Test
    fun aMessageForAgentsOnlyMentionsNobody() {
        // Buzz's ["audience","agents"] (block/buzz #10409): the relay, desktop and phone apps keep it quiet
        // even when it tags a person, so it is no notification here either.
        assertTrue(NotificationFeedFilter.mightBeANotification(mentionOf(me), me))
        assertFalse(NotificationFeedFilter.mightBeANotification(mentionOf(me, arrayOf("audience", "agents")), me))
        assertTrue(NotificationFeedFilter.mightBeANotification(mentionOf(me, arrayOf("audience", "people")), me))
        assertFalse(NotificationFeedFilter.tagsAnEventByUser(mentionOf(me, arrayOf("audience", "agents")), me))
    }
}
