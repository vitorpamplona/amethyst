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

import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationClick
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Where a click on one of the app's OS notifications goes. The notifier reports it from the OS's
 * own thread ([onClick]); the window comes forward at once ([raises], collected by the window in
 * `main`), and the logged-in shell opens what the notification was about ([pending], collected in
 * `DesktopAppRoot.NavigationEffects`), switching accounts first when it was another's.
 */
class NotificationClickRouter {
    /** The newest click waiting for a logged-in shell; the shell clears it as it opens it. */
    val pending = MutableStateFlow<NotificationClick?>(null)

    private val raiseRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** One per click: show the main window (hidden, minimized or behind others) and bring it forward. */
    val raises: SharedFlow<Unit> = raiseRequests.asSharedFlow()

    fun onClick(click: NotificationClick) {
        Log.d(TAG) { "Notification clicked: ${click.target?.let { it::class.simpleName }} for ${click.account?.take(8)}" }
        pending.value = click
        raiseRequests.tryEmit(Unit)
    }

    private companion object {
        const val TAG = "NotificationClicks"
    }
}
