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
import com.vitorpamplona.amethyst.commons.model.marmot.isReadMarmotMessage
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.TopFilter
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationTarget
import com.vitorpamplona.amethyst.commons.notifications.dal.NotificationFeedFilter
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKeyable
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent

/** What an account's system notifications are about and open, on the platforms that post them while the app runs. */
object SystemNotificationRules {
    /**
     * Whether a note may raise a notification for [account]: the Notifications tab would list it under
     * the top-nav filter picked right now (Curated, All Follows, a list...), or with split
     * notifications under the Everyone tab (which holds the Following tab's people too, with
     * its own Web of Trust switch), and its author is not muted, blocked or reported.
     */
    fun notifiesAbout(account: Account): (Note) -> Boolean {
        val singleFeed = NotificationFeedFilter(account)
        val everyoneTab = NotificationFeedFilter(account, TopFilter.Global)
        // A Marmot message its chat already read (history a linked device delivered is read on
        // import) stays in Notifications but raises no toast.
        return { note ->
            val feedFilter = if (account.settings.splitNotificationsEnabled.value) everyoneTab else singleFeed
            account.isAcceptable(note) && !account.isReadMarmotMessage(note) && feedFilter.acceptableEvent(note, feedFilter.buildFilterParams(account))
        }
    }

    /** False for a direct message in a chat still among the message requests, which stays quiet as on Android. */
    fun isFromKnownChat(
        account: Account,
        note: Note,
    ): Boolean {
        val event = note.event
        if (event !is ChatroomKeyable) return true
        return account.isKnownChatroom(event.chatroomKey(account.signer.pubKey), event.pubKey)
    }

    /**
     * What a tap opens, for a notification that outlives the process. A direct message names its chat
     * and a private note its own private link: neither can be fetched again once the cache is gone,
     * and looking a private id up would tell relays about it (see [NotificationRoutes]).
     */
    fun targetOf(
        account: Account,
        note: Note,
    ): NotificationTarget {
        val event = note.event
        val order = (event as? OrderMessageEvent)?.let { account.orderBook.keyOf(it) }
        return when {
            order != null -> NotificationTarget.Link(NotificationRoutes.orderUri(order, NotificationRoutes.accountNpub(account)))
            event is ChatroomKeyable -> NotificationTarget.Link(NotificationRoutes.chatroomUri(event.chatroomKey(account.signer.pubKey), NotificationRoutes.accountNpub(account)))
            note.isPrivateRumor() -> NotificationTarget.Link(NotificationRoutes.privateNoteUri(note.idHex, NotificationRoutes.accountNpub(account)))
            else -> NotificationTarget.Note(note.idHex)
        }
    }
}
