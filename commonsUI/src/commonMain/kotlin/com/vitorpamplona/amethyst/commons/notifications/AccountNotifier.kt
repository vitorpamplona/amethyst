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
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.marmot.isReadMarmotMessage
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.TopFilter
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationDispatcher
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationSettings
import com.vitorpamplona.amethyst.commons.notifications.composers.MentionNotificationComposer
import com.vitorpamplona.amethyst.commons.notifications.composers.StandardNotificationComposer
import com.vitorpamplona.amethyst.commons.notifications.dal.NotificationFeedFilter
import com.vitorpamplona.amethyst.commons.relayClient.user.UserFinderFilterAssembler
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * The system's notifications of an account's new events, for the apps that notify while they run:
 * the desktop and the web. Android has its own service.
 */
class AccountNotifier(
    private val scope: CoroutineScope,
    private val settings: NotificationSettings,
    /** Asked for only once notifications are on: building it can load a native library. */
    private val dispatcher: suspend () -> NotificationDispatcher,
    /** See [NewEventNotifier]. */
    private val newsForSec: Long = 30,
    /** See [GroupMessageNotifier]. */
    privateMessagesLocked: () -> Boolean = { false },
    userFinder: () -> UserFinderFilterAssembler? = { null },
) {
    /** The private groups' messages and invites of the accounts watched here. */
    val groups = GroupMessageNotifier(settings, dispatcher, privateMessagesLocked, userFinder)

    /** Events older than the app are history, not news. */
    private val sessionStartSec = TimeUtils.now()

    /**
     * Notifies [account] of new events for it, except while [holdBack] is true (the account is on
     * screen in a focused window). Watches the event stream only while notifications are on (they
     * start off). A toast goes out only for what the Notifications tab would list under its
     * current top-nav filter, read at each event so a change applies at once. [accountLabel] names
     * the account in the toast when more than one is notified.
     */
    fun watch(
        account: Account,
        cache: LocalCache,
        holdBack: StateFlow<Boolean>,
        accountLabel: () -> String? = { null },
    ): Job =
        scope.launch {
            launch { groups.run(account, cache, holdBack, accountLabel, sessionStartSec) }
            val isListed = notifiesAbout(account)
            settings.enabled.collectLatest { on ->
                if (!on) return@collectLatest
                val notifier = dispatcher()
                coroutineScope {
                    NewEventNotifier(
                        dispatcher = notifier,
                        settings = settings,
                        myPubKeyHex = account.signer.pubKey,
                        eventStream = cache.getEventStream(),
                        authorOf = { id -> cache.getNoteIfExists(id)?.event?.pubKey },
                        displayNameOf = { pubKey -> cache.getUserIfExists(pubKey)?.toBestDisplayName() },
                        compose = { event -> compose(account, event) },
                        // A private group's reply or like that tags the user is no public one: Android's gate.
                        isAcceptable = { note -> isListed(note) && note.event?.let(PrivateRumorGate::mayNotifyPublicly) == true },
                        isWindowFocused = holdBack,
                        sessionStartSec = sessionStartSec,
                        scope = this,
                        accountLabel = accountLabel,
                        newsForSec = newsForSec,
                    ).start()
                }
            }
        }

    /** A new top-level note that tags the user is a mention; every other kind goes to its shared composer. */
    private suspend fun compose(
        account: Account,
        event: Event,
    ): NotificationMessage? {
        val draft =
            if (event is TextNoteEvent) {
                MentionNotificationComposer.compose(account, event)
            } else {
                StandardNotificationComposer.compose(account, event)
            }
        return draft?.render()
    }

    companion object {
        /**
         * Whether a note may raise a toast for [account]: the Notifications tab would list it under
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
    }
}
