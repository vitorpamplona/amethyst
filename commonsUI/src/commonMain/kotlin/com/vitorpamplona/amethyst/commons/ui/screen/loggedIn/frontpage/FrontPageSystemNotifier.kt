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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.frontpage

import com.vitorpamplona.amethyst.commons.frontpage.FrontPageNotifier
import com.vitorpamplona.amethyst.commons.frontpage.PrintJobEnd
import com.vitorpamplona.amethyst.commons.frontpage.SavedEdition
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotifKind
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationDispatcher
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationSettings
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationSpec
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationTarget
import com.vitorpamplona.amethyst.commons.moderation.notifications.SendResult
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.front_page_failed_title
import com.vitorpamplona.amethyst.commons.resources.front_page_needs_you_body
import com.vitorpamplona.amethyst.commons.resources.front_page_needs_you_title
import com.vitorpamplona.amethyst.commons.resources.front_page_ready_title
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log

/**
 * "Your paper is ready" through the platform's system notifications (the desktop's notifier, the
 * browser's), when the reader has notifications on. Android posts its own, from its print service.
 */
class FrontPageSystemNotifier(
    private val settings: NotificationSettings,
    private val dispatcher: suspend () -> NotificationDispatcher,
) : FrontPageNotifier {
    override suspend fun paperReady(
        account: HexKey,
        edition: SavedEdition,
    ) = send(account, loadStringRes(Res.string.front_page_ready_title), edition.headline.orEmpty())

    override suspend fun needsYou(account: HexKey) = send(account, loadStringRes(Res.string.front_page_needs_you_title), loadStringRes(Res.string.front_page_needs_you_body))

    override suspend fun printFailed(
        account: HexKey,
        end: PrintJobEnd,
    ) = send(account, loadStringRes(Res.string.front_page_failed_title), loadPrintEndSentence(end).orEmpty())

    private suspend fun send(
        account: HexKey,
        title: String,
        body: String,
    ) {
        if (!settings.enabled.value) return
        // One thread per account: one account's paper never replaces another's.
        val result = dispatcher().send(frontPageSpec(account, title, body))
        if (result is SendResult.Failed) Log.w(TAG, "Could not post the front page notification", result.error)
    }

    companion object {
        private const val TAG = "FrontPageNotifier"
        private const val THREAD_ID = "front-page"

        /** A click opens The Observer, as [account]: the paper is that reader's. */
        fun frontPageSpec(
            account: HexKey,
            title: String,
            body: String,
        ) = NotificationSpec(
            title = title,
            body = body,
            kind = NotifKind.FRONT_PAGE,
            threadId = "$THREAD_ID-${account.take(16)}",
            target = NotificationTarget.FrontPage,
            account = account,
        )
    }
}
