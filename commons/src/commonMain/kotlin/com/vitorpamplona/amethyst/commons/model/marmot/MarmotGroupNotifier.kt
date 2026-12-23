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
package com.vitorpamplona.amethyst.commons.model.marmot

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.quartz.marmot.mip02Welcome.WelcomeEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent

/**
 * Where the account's Marmot processing reports what the user should hear about. A Welcome has no
 * `p` tag and a group message arrives inside a gift wrap, so the cache-observer notification path
 * never sees either; the decrypting side calls this instead. The app shows system notifications; a
 * host without them passes [None].
 */
interface MarmotGroupNotifier {
    /** "You've been added to <group>": [event] was just accepted for [account]. */
    suspend fun notifyWelcome(
        event: WelcomeEvent,
        account: Account,
    )

    /**
     * "You've been added to <group>" for a join through a kind 442 post-quantum Welcome: its seal
     * and rumor are signed by an ephemeral key and its time is randomized, so it names neither
     * the inviter nor when the invite was sent. [notificationId] is the rumor's id.
     */
    suspend fun notifyJoinedGroup(
        nostrGroupId: String,
        notificationId: String,
        account: Account,
    ) = Unit

    /**
     * A new chat message, [innerEvent], arrived in the Marmot group [nostrGroupId] for [account].
     * Only called for an event [notifies] accepts.
     */
    suspend fun notifyGroupMessage(
        innerEvent: Event,
        nostrGroupId: String,
        account: Account,
    )

    /**
     * The user muted [nostrGroupId] (here or on a linked device): take down the system notifications
     * already shown for its messages, so a muted chat leaves nothing in the shade.
     */
    suspend fun clearGroupNotifications(
        nostrGroupId: String,
        account: Account,
    ) = Unit

    companion object {
        /**
         * True when [innerEvent] is chat a member should hear about: a kind 9 message or a
         * NIP-22 kind 1111 thread message. MDK's reply contract
         * (docs/marmot-architecture/overview/thread-messages.md, mdk#3581) has a thread message
         * notify and mention like kind 9, and White Noise sends them. Reactions, deletions, edits
         * and control messages stay silent.
         *
         * A kind 1111 is a thread message only when it names its parent with a lowercase `e`
         * (with or without `k`: White Noise before 2026-11-17 sent `e` alone, and MDK still reads
         * that as a thread message). One with a numeric `k` but no `e` is a comment without a
         * parent and one with neither is a custom event; MDK counts neither as chat activity, so
         * neither notifies.
         */
        fun notifies(innerEvent: Event): Boolean =
            when (innerEvent) {
                is ChatEvent -> true
                is CommentEvent -> innerEvent.replyEventIds().isNotEmpty()
                else -> false
            }
    }

    /** Notifies nothing (previews, tests). */
    object None : MarmotGroupNotifier {
        override suspend fun notifyWelcome(
            event: WelcomeEvent,
            account: Account,
        ) = Unit

        override suspend fun notifyGroupMessage(
            innerEvent: Event,
            nostrGroupId: String,
            account: Account,
        ) = Unit
    }
}
