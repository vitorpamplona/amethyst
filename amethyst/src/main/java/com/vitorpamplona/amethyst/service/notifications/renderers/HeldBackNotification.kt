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
package com.vitorpamplona.amethyst.service.notifications.renderers

import android.content.Context
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.notifications.NotificationRoutes
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.app_notification_held_back_body
import com.vitorpamplona.amethyst.commons.resources.app_notification_held_back_title
import com.vitorpamplona.amethyst.commons.ui.loadPluralStringRes
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.amethyst.service.notifications.NotificationCategory
import com.vitorpamplona.amethyst.service.notifications.NotificationUtils.notificationAccountFor
import com.vitorpamplona.amethyst.service.notifications.NotificationUtils.postStandard
import com.vitorpamplona.amethyst.service.notifications.notificationManager
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * The one notification that stands in for every notification the rate limiter held back
 * ([com.vitorpamplona.amethyst.service.notifications.NotificationGuards.rateLimiter]): a burst
 * from strangers collapses into this single, updating entry instead of filling the tray.
 */
object HeldBackNotification {
    private const val ID = "com.vitorpamplona.amethyst.notification.HELD_BACK"

    suspend fun post(
        context: Context,
        account: Account,
        heldBack: Int,
    ) {
        if (heldBack <= 0) return
        context.notificationManager().postStandard(
            category = NotificationCategory.MENTION,
            id = ID,
            messageTitle = loadPluralStringRes(Res.plurals.app_notification_held_back_title, heldBack, heldBack),
            messageBody = loadStringRes(Res.string.app_notification_held_back_body),
            time = TimeUtils.now(),
            pictureUrl = null,
            uri = NotificationRoutes.notificationsUri(NotificationRoutes.accountNpub(account), ""),
            applicationContext = context,
            forAccount = notificationAccountFor(account),
        )
    }
}
