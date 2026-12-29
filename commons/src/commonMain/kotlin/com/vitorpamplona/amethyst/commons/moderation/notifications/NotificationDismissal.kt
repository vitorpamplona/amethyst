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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.HexKey

/**
 * What a posted notification was about, kept with it so it can be withdrawn once the user has read
 * that in the app. Where the OS stores data with a notification this goes along ([encode]), so one
 * left over from before a restart is withdrawn too.
 */
@Immutable
data class NotificationSubject(
    /** The event the notification is for. */
    val eventId: HexKey?,
    /** The account it was posted for. */
    val account: HexKey?,
    /** When the event was made, in seconds. */
    val createdAt: Long?,
    /** The chat it was said in: that chat's last-read route. */
    val conversation: String?,
    /** Whether the Notifications tab's last-read marker reads it. */
    val readOnTab: Boolean,
) {
    // The conversation goes last: it is the one part that could hold the separator.
    fun encode(): String = listOf(eventId.orEmpty(), account.orEmpty(), createdAt?.toString().orEmpty(), if (readOnTab) "1" else "0", conversation.orEmpty()).joinToString(SEPARATOR)

    companion object {
        private const val SEPARATOR = "|"
        private const val PARTS = 5

        fun of(spec: NotificationSpec) =
            NotificationSubject(
                eventId = spec.deepLinkNoteId,
                account = spec.account,
                createdAt = spec.createdAt,
                conversation = spec.conversation,
                readOnTab = spec.kind.readOnNotificationsTab,
            )

        /** Reads what [encode] wrote; null for anything else, such as an older version's notification. */
        fun decode(text: String): NotificationSubject? {
            val parts = text.split(SEPARATOR, limit = PARTS)
            if (parts.size != PARTS) return null
            return NotificationSubject(
                eventId = parts[0].ifEmpty { null },
                account = parts[1].ifEmpty { null },
                createdAt = parts[2].toLongOrNull(),
                conversation = parts[4].ifEmpty { null },
                readOnTab = parts[3] == "1",
            )
        }
    }
}

/** Which posted notifications to withdraw ([NotificationDispatcher.dismiss]). */
@Immutable
sealed interface NotificationDismissal {
    fun covers(subject: NotificationSubject): Boolean

    /** The event [eventId] was read, whichever account it notified. */
    data class OfEvent(
        val eventId: HexKey,
    ) : NotificationDismissal {
        override fun covers(subject: NotificationSubject) = subject.eventId == eventId
    }

    /** [account] read its Notifications tab up to [readUpTo], in seconds. Messages stay: they are read in their chat. */
    data class OfTab(
        val account: HexKey,
        val readUpTo: Long,
    ) : NotificationDismissal {
        override fun covers(subject: NotificationSubject) = subject.readOnTab && subject.account == account && subject.createdAt != null && subject.createdAt <= readUpTo
    }

    /**
     * [account] read the chat whose last-read route is [conversation] up to [readUpTo], in seconds.
     * With no time everything of the chat goes, as when it is muted.
     */
    data class OfConversation(
        val account: HexKey,
        val conversation: String,
        val readUpTo: Long = Long.MAX_VALUE,
    ) : NotificationDismissal {
        override fun covers(subject: NotificationSubject) = subject.conversation == conversation && subject.account == account && (subject.createdAt ?: 0L) <= readUpTo
    }

    /** [account] was logged out: nothing of it may stay on the screen. */
    data class OfAccount(
        val account: HexKey,
    ) : NotificationDismissal {
        override fun covers(subject: NotificationSubject) = subject.account == account
    }
}
