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
package com.vitorpamplona.amethyst.ios

import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationDismissal
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationSubject
import platform.UserNotifications.UNNotification
import platform.UserNotifications.UNUserNotificationCenter

/**
 * Withdraws the notifications on the phone whose post or chat was read in the app. Each says what
 * it is about under [KEY] of its `userInfo`, so those delivered while the app was closed go too.
 * Only delivered ones: a reminder still to come stays booked.
 */
internal object IosNotificationSubjects {
    /** The `userInfo` key of an encoded [NotificationSubject]. */
    const val KEY = "subject"

    fun dismiss(what: NotificationDismissal) {
        val center = UNUserNotificationCenter.currentNotificationCenter()
        center.getDeliveredNotificationsWithCompletionHandler { delivered ->
            val read =
                delivered.orEmpty().mapNotNull { notification ->
                    val request = (notification as? UNNotification)?.request
                    val subject = (request?.content?.userInfo?.get(KEY) as? String)?.let(NotificationSubject::decode)
                    request?.identifier?.takeIf { subject != null && what.covers(subject) }
                }
            if (read.isNotEmpty()) center.removeDeliveredNotificationsWithIdentifiers(read)
        }
    }
}
