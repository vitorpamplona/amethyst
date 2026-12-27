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
package com.vitorpamplona.amethyst.service.relays

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.PowerManager
import com.vitorpamplona.amethyst.Amethyst
import com.vitorpamplona.amethyst.service.foreground.FlowProgressForegroundService
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * What a long copy between relays needs to go on after the user leaves the app: a `dataSync`
 * foreground service with its progress card, the CPU awake with the screen off, and Tor and the HTTP
 * clients its sockets ride on. The copy itself runs in the account's view model scope; without this,
 * the cached-apps freezer stops it once the app is in the background.
 *
 * `dataSync`, like the Blossom sync: a long transfer the user started, so it always starts from the
 * foreground.
 */
abstract class RelayCopyForegroundService<T> : FlowProgressForegroundService<T>() {
    // Only passed to startForeground on API 34+, where the type exists.
    @Suppress("InlinedApi")
    override val fgsType: Int = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC

    /** Names the wake lock in battery reports. */
    protected abstract val wakeLockTag: String

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        // The screen may go off mid-copy; the lock is renewed while the service lives.
        wakeLock =
            runCatching {
                (getSystemService(Context.POWER_SERVICE) as PowerManager)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, wakeLockTag)
                    .apply {
                        setReferenceCounted(false)
                        acquire(WAKE_LOCK_TIMEOUT_MS)
                    }
            }.onFailure { Log.w("RelayCopyFgs", "Could not acquire the wake lock", it) }
                .getOrNull()

        // As the printing service does: subscribed, these keep Tor and the HTTP clients the copy's
        // sockets ride on up after the UI stops holding them.
        val app = Amethyst.instance
        scope.launch(Dispatchers.IO) {
            launch { app.relayProxyClientConnector.relayServices.collect {} }
            launch { app.okHttpClients.defaultHttpClient.collect {} }
            launch { app.okHttpClients.defaultHttpClientWithoutProxy.collect {} }
        }
        scope.launch {
            while (true) {
                delay(WAKE_LOCK_TIMEOUT_MS / 2)
                wakeLock?.let { if (it.isHeld) it.acquire(WAKE_LOCK_TIMEOUT_MS) }
            }
        }
    }

    override fun onDestroy() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        super.onDestroy()
    }

    /** Android 15 ended dataSync's budget: stop, so the user can resume from the screen. */
    override fun onBudgetExhausted() = cancelAll()

    private companion object {
        const val WAKE_LOCK_TIMEOUT_MS = 10 * 60 * 1000L
    }
}
