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

import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationClick
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationDismissal
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationDispatcher
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationSpec
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationSubject
import com.vitorpamplona.amethyst.commons.moderation.notifications.PermissionState
import com.vitorpamplona.amethyst.commons.moderation.notifications.SendResult
import com.vitorpamplona.amethyst.ios.IosNotificationSubjects
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSError
import platform.Foundation.NSUUID
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNAuthorizationStatus
import platform.UserNotifications.UNAuthorizationStatusAuthorized
import platform.UserNotifications.UNAuthorizationStatusDenied
import platform.UserNotifications.UNAuthorizationStatusEphemeral
import platform.UserNotifications.UNAuthorizationStatusNotDetermined
import platform.UserNotifications.UNAuthorizationStatusProvisional
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNUserNotificationCenter
import kotlin.coroutines.resume

/** Posts [NotificationSpec]s as iOS local notifications, shown at once. Taps go to [IosNotificationClicks]. */
internal class IosNotificationDispatcher : NotificationDispatcher {
    private val center get() = UNUserNotificationCenter.currentNotificationCenter()

    private val mutablePermission = MutableStateFlow<PermissionState>(PermissionState.NotRequested)
    override val permission: StateFlow<PermissionState> = mutablePermission.asStateFlow()

    override val nativeAvailable: StateFlow<Boolean> = MutableStateFlow(true)

    /** iOS shows its prompt only the first time; later calls just read the answer. */
    override suspend fun requestPermission(): PermissionState {
        suspendCancellableCoroutine<Boolean> { cont ->
            center.requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionSound) { granted, _ -> cont.resume(granted) }
        }
        return refreshPermission()
    }

    override suspend fun refreshPermission(): PermissionState {
        val status =
            suspendCancellableCoroutine<UNAuthorizationStatus> { cont ->
                center.getNotificationSettingsWithCompletionHandler { settings ->
                    cont.resume(settings?.authorizationStatus ?: UNAuthorizationStatusNotDetermined)
                }
            }
        val state =
            when (status) {
                UNAuthorizationStatusAuthorized,
                UNAuthorizationStatusProvisional,
                UNAuthorizationStatusEphemeral,
                -> PermissionState.Granted

                UNAuthorizationStatusDenied -> PermissionState.Denied

                else -> PermissionState.NotRequested
            }
        mutablePermission.value = state
        return state
    }

    override suspend fun send(spec: NotificationSpec): SendResult {
        val content = UNMutableNotificationContent()
        content.setTitle(spec.title)
        content.setBody(spec.body)
        content.setSound(UNNotificationSound.defaultSound())
        // One stack per account in Notification Center.
        spec.account?.let { content.setThreadIdentifier(it) }
        content.setUserInfo(IosNotificationClicks.userInfoOf(NotificationClick.of(spec)) + (IosNotificationSubjects.KEY to NotificationSubject.of(spec).encode()))

        // The same event for the same account replaces its notification instead of adding one.
        val id = spec.threadId?.let { "$ID_PREFIX${spec.account}:$it" } ?: NSUUID().UUIDString
        val request = UNNotificationRequest.requestWithIdentifier(id, content, null)
        val error =
            suspendCancellableCoroutine<NSError?> { cont ->
                center.addNotificationRequest(request) { error -> cont.resume(error) }
            }
        return if (error == null) SendResult.Delivered else SendResult.Failed(IllegalStateException(error.localizedDescription))
    }

    override fun dismiss(what: NotificationDismissal) = IosNotificationSubjects.dismiss(what)

    override fun release() {}

    private companion object {
        const val ID_PREFIX = "event:"
    }
}
