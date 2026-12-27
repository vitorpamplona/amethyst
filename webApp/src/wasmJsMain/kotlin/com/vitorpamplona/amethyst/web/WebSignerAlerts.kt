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
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vitorpamplona.amethyst.web

import com.vitorpamplona.amethyst.commons.connectedApps.consent.SignerConsentAlerts
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotifKind
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationSpec
import com.vitorpamplona.amethyst.commons.moderation.notifications.PermissionState
import com.vitorpamplona.amethyst.commons.napplet.NappletPromptQueues
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_notif_connect_title
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_notif_sign_title
import com.vitorpamplona.amethyst.commons.resources.nip46_signer_notif_tap
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.js

/**
 * A browser notification for each question the NIP-46 bunker asks while the user is in another tab
 * or window, which is where the app that asks usually is. A click brings this tab forward, with the
 * question on it; the notification itself answers nothing. Needs the user's notifications switch.
 */
internal fun CoroutineScope.launchSignerAlerts(
    queues: NappletPromptQueues,
    notifications: WebNotifications,
) = launch {
    if (!canNotify()) return@launch
    SignerConsentAlerts(
        queues = queues,
        away = merge(visibilityChanges(), focusChanges()).map { !isPageFocused() }.onStart { emit(!isPageFocused()) }.distinctUntilChanged(),
        show = { isConnect ->
            val dispatcher = notifications.dispatcher
            if (notifications.settings.enabled.value && dispatcher.refreshPermission() == PermissionState.Granted) {
                // No account and no target: a click must only bring the question up, not leave the account in use.
                val _ =
                    dispatcher.send(
                        NotificationSpec(
                            title = loadStringRes(if (isConnect) Res.string.nip46_signer_notif_connect_title else Res.string.nip46_signer_notif_sign_title),
                            body = loadStringRes(Res.string.nip46_signer_notif_tap),
                            kind = NotifKind.SIGNER,
                            threadId = SIGNER_TAG,
                        ),
                    )
            }
        },
        clear = { closeNotificationsTagged(SIGNER_TAG) },
    ).run()
}

/** One notification for however many questions wait: a new one takes the place of the last. */
private const val SIGNER_TAG = "nip46-signer-consent"

/** Takes down the notifications the service worker shows under [tag]. */
private fun closeNotificationsTagged(tag: String): Unit =
    js(
        """{
            const workers = globalThis.navigator.serviceWorker
            if (workers) workers.getRegistration()
                .then(worker => worker ? worker.getNotifications({ tag: tag }) : [])
                .then(shown => shown.forEach(notification => notification.close()))
                .catch(() => {})
        }""",
    )
