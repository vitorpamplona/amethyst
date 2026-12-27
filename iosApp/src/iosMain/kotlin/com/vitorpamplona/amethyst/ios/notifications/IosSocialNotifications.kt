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
package com.vitorpamplona.amethyst.ios.notifications

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationSettings
import com.vitorpamplona.amethyst.commons.moderation.notifications.PermissionState
import com.vitorpamplona.amethyst.commons.notifications.NotificationAccountLabel
import com.vitorpamplona.amethyst.commons.notifications.SystemNotificationAutoDispatcher
import com.vitorpamplona.amethyst.commons.notifications.SystemNotificationRules
import com.vitorpamplona.amethyst.commons.notifications.composers.SystemNotificationText
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Local notifications for new mentions, replies, zaps and messages while the app's process runs, with
 * no push server: in the seconds between leaving the app and iOS suspending it, and for as long as a
 * room, call or video keeps it awake in the background (the `audio` mode). Off until the user turns
 * them on, which is also when iOS asks for permission ([IosNotificationDeliverySettings]).
 *
 * What notifies, and its text, is the desktop's ([SystemNotificationAutoDispatcher] and
 * [SystemNotificationRules]). Private messages say only that one came, never who or what.
 */
internal class IosSocialNotifications(
    val settings: NotificationSettings,
    /** The accounts loaded on this phone. Only the one on screen pulls its notifications from relays. */
    private val accounts: StateFlow<Map<HexKey, Account>>,
    /** The account on screen, if any: it holds its notifications back while the app is in the foreground. */
    private val onScreen: Flow<HexKey?>,
    private val isForeground: StateFlow<Boolean>,
    /** Keeps the relay pool connected while collected (`RelayProxyClientConnector.relayServices`). */
    private val relayServices: Flow<Any?>,
    /** True while the privacy lock covers messages: a group message's text stays out of its notification. */
    private val messagesLocked: () -> Boolean,
    private val scope: CoroutineScope,
) {
    val dispatcher = IosNotificationDispatcher()

    /** Events older than this run are history, not news. */
    private val sessionStartSec = TimeUtils.now()

    fun start() {
        // The permission can change in the system settings while the app is away. This never prompts.
        scope.launch {
            isForeground.filter { it }.collect { dispatcher.refreshPermission() }
        }

        scope.launch {
            combine(settings.enabled, accounts) { on, loaded -> if (on) loaded else emptyMap() }
                .distinctUntilChanged()
                .collectLatest { watch(it) }
        }

        // The relay pool disconnects a while after the app leaves the screen. If iOS still runs the
        // process then (a room or video is playing), it has to stay connected for anything to notify.
        scope.launch {
            combine(settings.enabled, dispatcher.permission, isForeground) { on, permission, foreground ->
                on && permission == PermissionState.Granted && !foreground
            }.distinctUntilChanged()
                .collectLatest { hold -> if (hold) relayServices.collect {} }
        }
    }

    /** Runs until cancelled: one dispatcher per account. */
    private suspend fun watch(loaded: Map<HexKey, Account>) =
        coroutineScope {
            loaded.forEach { (pubKey, account) ->
                val notifiesAbout = SystemNotificationRules.notifiesAbout(account)
                SystemNotificationAutoDispatcher(
                    dispatcher = dispatcher,
                    settings = settings,
                    myPubKeyHex = account.signer.pubKey,
                    eventStream = LocalCache.getEventStream(),
                    authorOf = { id -> LocalCache.getNoteIfExists(id)?.event?.pubKey },
                    displayNameOf = { author -> LocalCache.getUserIfExists(author)?.toBestDisplayName() },
                    compose = { event -> SystemNotificationText.compose(account, event, messagesLocked()) },
                    isAcceptable = { note -> notifiesAbout(note) && SystemNotificationRules.isFromKnownChat(account, note) },
                    isWindowFocused =
                        combine(isForeground, onScreen) { foreground, shown -> foreground && shown == pubKey }
                            .stateIn(this, SharingStarted.Eagerly, true),
                    sessionStartSec = sessionStartSec,
                    scope = this,
                    accountLabel = { NotificationAccountLabel.of(account, accounts.value.size) },
                    targetOf = { note -> SystemNotificationRules.targetOf(account, note) },
                    isPrivate = { note -> note.isPrivateRumor() },
                ).start()
            }
        }
}
