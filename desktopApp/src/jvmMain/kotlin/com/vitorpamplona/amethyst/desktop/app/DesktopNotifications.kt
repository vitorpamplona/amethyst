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
package com.vitorpamplona.amethyst.desktop.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import com.vitorpamplona.amethyst.commons.claudecode.ChatAttention
import com.vitorpamplona.amethyst.commons.claudecode.ClaudeCodeService
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotGroupNotifier
import com.vitorpamplona.amethyst.commons.moderation.notifications.AwtTrayNotifier
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotifKind
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationClickRouter
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationDismissal
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationDispatcher
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationSettings
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationSpec
import com.vitorpamplona.amethyst.commons.moderation.notifications.NucleusNotificationDispatcher
import com.vitorpamplona.amethyst.commons.moderation.notifications.PreferencesNotificationSettings
import com.vitorpamplona.amethyst.commons.moderation.notifications.SendResult
import com.vitorpamplona.amethyst.commons.notifications.AccountNotifier
import com.vitorpamplona.amethyst.commons.relayClient.user.UserFinderFilterAssembler
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.claude_code_notify_asks
import com.vitorpamplona.amethyst.commons.resources.claude_code_notify_finished
import com.vitorpamplona.amethyst.commons.resources.claude_code_notify_needs_you
import com.vitorpamplona.amethyst.commons.resources.claude_code_notify_publish
import com.vitorpamplona.amethyst.commons.resources.desktop_notification_open
import com.vitorpamplona.amethyst.commons.resources.desktop_notifications
import com.vitorpamplona.amethyst.commons.resources.desktop_notifications_denied
import com.vitorpamplona.amethyst.commons.resources.desktop_notifications_description
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SystemNotificationSettings
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * OS notifications for mentions, replies, reactions, zaps and messages: the native notifier
 * (Notification Center, the Windows toast, libnotify) with the system tray as the fallback.
 * Off until the user turns them on.
 */
class DesktopNotifications(
    private val scope: CoroutineScope,
    privateMessagesLocked: () -> Boolean,
    userFinder: () -> UserFinderFilterAssembler?,
) {
    val settings: NotificationSettings = PreferencesNotificationSettings()

    /** Clicks on the notifications below: the window comes forward and opens what each was about. */
    val clicks = NotificationClickRouter()

    // Built on first use: it loads the native notifier.
    private val lazyDispatcher: Lazy<NotificationDispatcher> =
        lazy {
            NucleusNotificationDispatcher(
                bundleId = BUNDLE_ID,
                appLabel = APP_LABEL,
                fallback = AwtTrayNotifier(),
                scope = scope,
                openActionLabel = { loadStringRes(Res.string.desktop_notification_open) },
                onClick = clicks::onClick,
            )
        }

    val dispatcher: NotificationDispatcher by lazyDispatcher

    /** Withdraws what the user has read. A notifier not built yet has nothing up, and this must not load it. */
    fun dismiss(what: NotificationDismissal) {
        if (lazyDispatcher.isInitialized()) dispatcher.dismiss(what)
    }

    private val accountNotifier =
        AccountNotifier(
            scope = scope,
            settings = settings,
            dispatcher = { withContext(Dispatchers.IO) { dispatcher } },
            privateMessagesLocked = privateMessagesLocked,
            userFinder = userFinder,
        )

    /** Where the accounts report their private groups' messages and invites. */
    val groups: MarmotGroupNotifier get() = accountNotifier.groups

    /** Notifies [account] of new events for it: see [AccountNotifier.watch]. */
    fun watch(
        account: Account,
        cache: LocalCache,
        holdBack: StateFlow<Boolean>,
        accountLabel: () -> String? = { null },
    ): Job = accountNotifier.watch(account, cache, holdBack, accountLabel)

    /**
     * Tells the user when a Claude Code session waits on their approval or finishes its turn,
     * while the window is in the background: long tasks run without being watched. Follows the
     * OS notifications switch and Do Not Disturb.
     */
    fun watchClaudeCode(isWindowFocused: StateFlow<Boolean>): Job =
        scope.launch {
            ClaudeCodeService.shared.attention.collect { event ->
                if (!settings.enabled.value || isWindowFocused.value) return@collect
                if (settings.dnd.value.isActive(TimeUtils.now())) return@collect
                val title =
                    loadStringRes(
                        when (event.kind) {
                            ChatAttention.Kind.NEEDS_APPROVAL -> Res.string.claude_code_notify_needs_you
                            ChatAttention.Kind.ASKS -> Res.string.claude_code_notify_asks
                            ChatAttention.Kind.FINISHED -> Res.string.claude_code_notify_finished
                            ChatAttention.Kind.REQUESTS_PUBLISH -> Res.string.claude_code_notify_publish
                        },
                        event.agent,
                    )
                val notifier = withContext(Dispatchers.IO) { dispatcher }
                val result = notifier.send(NotificationSpec(title = title, body = event.title, kind = NotifKind.AGENT, threadId = CLAUDE_CODE_THREAD))
                if (result is SendResult.Failed) Log.w(TAG, "Could not post the Claude Code notification", result.error)
            }
        }

    companion object {
        private const val BUNDLE_ID = "com.vitorpamplona.amethyst.desktop"
        private const val APP_LABEL = "Amethyst"
        private const val CLAUDE_CODE_THREAD = "claude-code"
        private const val TAG = "DesktopNotifications"
    }
}

/** The notification settings' delivery section on desktop: the OS notifications switch and preview. */
@Composable
fun DesktopNotificationDeliverySettings(notifications: DesktopNotifications) =
    SystemNotificationSettings(
        settings = notifications.settings,
        dispatcher = notifications.dispatcher,
        title = Res.string.desktop_notifications,
        description = Res.string.desktop_notifications_description,
        blocked = Res.string.desktop_notifications_denied,
    )
