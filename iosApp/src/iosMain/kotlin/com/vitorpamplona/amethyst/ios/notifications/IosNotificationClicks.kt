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
import kotlinx.coroutines.flow.MutableStateFlow
import platform.UserNotifications.UNNotification
import platform.UserNotifications.UNNotificationPresentationOptionBanner
import platform.UserNotifications.UNNotificationPresentationOptionList
import platform.UserNotifications.UNNotificationPresentationOptionSound
import platform.UserNotifications.UNNotificationPresentationOptions
import platform.UserNotifications.UNNotificationResponse
import platform.UserNotifications.UNUserNotificationCenter
import platform.UserNotifications.UNUserNotificationCenterDelegateProtocol
import platform.darwin.NSObject

/**
 * Taps on the app's local notifications (calendar reminders and [IosSocialNotifications]): what each
 * opens, and for which account, waits in [pending] for the logged-in shell
 * (`IosAppRoot.NavigationEffects`). The notification center has one delegate, this one, so every
 * local notification the app posts carries its [userInfoOf]. A notification that comes in while the
 * app is on screen still shows as a banner: whoever posts one decides whether it should.
 */
internal object IosNotificationClicks {
    /** The newest tap; the shell clears it as it opens it. */
    val pending = MutableStateFlow<NotificationClick?>(null)

    // The center holds its delegate weakly.
    private val delegate = Delegate()

    fun install() {
        UNUserNotificationCenter.currentNotificationCenter().delegate = delegate
    }

    /** What a notification's `userInfo` holds for its tap to open [click]. */
    fun userInfoOf(click: NotificationClick): Map<Any?, *> = click.toPayload().toMap<Any?, Any?>()

    private class Delegate :
        NSObject(),
        UNUserNotificationCenterDelegateProtocol {
        override fun userNotificationCenter(
            center: UNUserNotificationCenter,
            willPresentNotification: UNNotification,
            withCompletionHandler: (UNNotificationPresentationOptions) -> Unit,
        ) {
            withCompletionHandler(UNNotificationPresentationOptionBanner or UNNotificationPresentationOptionList or UNNotificationPresentationOptionSound)
        }

        override fun userNotificationCenter(
            center: UNUserNotificationCenter,
            didReceiveNotificationResponse: UNNotificationResponse,
            withCompletionHandler: () -> Unit,
        ) {
            val userInfo = didReceiveNotificationResponse.notification.request.content.userInfo
            pending.value = NotificationClick.fromPayload { key -> userInfo[key] as? String }
            withCompletionHandler()
        }
    }
}
