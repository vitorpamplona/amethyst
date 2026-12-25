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
import com.vitorpamplona.amethyst.R
import com.vitorpamplona.amethyst.commons.relays.move.MoveStep
import com.vitorpamplona.amethyst.commons.relays.move.RelayMove
import com.vitorpamplona.amethyst.commons.relays.move.RelayMoveState
import com.vitorpamplona.amethyst.service.foreground.FlowProgressForegroundService
import com.vitorpamplona.amethyst.ui.stringRes
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Keeps a Relay Move's copy and its verify going after the user leaves the app, with a progress
 * card in the notification shade. The copy runs in the account's view model scope; without this,
 * the cached-apps freezer stops it once the app is in the background.
 *
 * `dataSync`, like the Blossom sync: the copy is a long transfer the user started, so it always
 * starts from the foreground (the Start button). The card's action pauses the move, like the
 * screen's Pause.
 */
class RelayMoveForegroundService : FlowProgressForegroundService<RelayMoveState?>() {
    // Only passed to startForeground on API 34+, where the type exists.
    @Suppress("InlinedApi")
    override val fgsType: Int = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
    override val channelId = CHANNEL_ID
    override val channelNameRes = R.string.relay_move_channel_name
    override val channelDescRes = R.string.relay_move_channel_description
    override val notificationId = NOTIFICATION_ID
    override val cancelAction = ACTION_PAUSE
    override val cancelLabelRes = R.string.relay_move_notification_pause

    private var wakeLock: PowerManager.WakeLock? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    private val moveState: StateFlow<RelayMoveState?> by lazy {
        tracked
            .flatMapLatest { it?.state ?: flowOf(null) }
            .stateIn(scope, SharingStarted.Eagerly, tracked.value?.state?.value)
    }

    override fun onCreate() {
        super.onCreate()
        // The screen may go off mid-copy; the lock is renewed while the service lives.
        wakeLock =
            runCatching {
                (getSystemService(Context.POWER_SERVICE) as PowerManager)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "amethyst:relay-move")
                    .apply {
                        setReferenceCounted(false)
                        acquire(WAKE_LOCK_TIMEOUT_MS)
                    }
            }.onFailure { Log.w(TAG, "Could not acquire the relay move wake lock", it) }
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

    override fun state(): StateFlow<RelayMoveState?> = moveState

    override fun isActive(value: RelayMoveState?) = isWorking(value)

    override fun cancelAll() {
        tracked.value?.stop()
    }

    /** Android 15 ended dataSync's budget: pause, so the user can resume from the screen. */
    override fun onBudgetExhausted() = cancelAll()

    override fun render(value: RelayMoveState?): Content {
        val to =
            value
                ?.plan
                ?.to
                ?.displayUrl()
                .orEmpty()
        if (value == null || value.step == MoveStep.VERIFYING) {
            return Content(stringRes(this, R.string.relay_move_notification_checking, to), null, Bar.Indeterminate)
        }
        val total = value.total
        val done = value.processed.coerceAtMost(total)
        return Content(
            title = stringRes(this, R.string.relay_move_notification_copying, to),
            text = if (total > 0) "$done / $total" else null,
            bar = if (total > 0) Bar.Determinate(done.toDouble() / total) else Bar.Indeterminate,
        )
    }

    companion object {
        private const val TAG = "RelayMoveFgs"
        private const val CHANNEL_ID = "relay_move"
        private const val NOTIFICATION_ID = 0x524D56 // "RMV"
        private const val ACTION_PAUSE = "com.vitorpamplona.amethyst.relays.MOVE_PAUSE"
        private const val WAKE_LOCK_TIMEOUT_MS = 10 * 60 * 1000L

        /** The move the card shows: the last one that started copying. */
        private val tracked = MutableStateFlow<RelayMove?>(null)

        /** True while [state] copies or verifies: what the service stays up for. */
        fun isWorking(state: RelayMoveState?): Boolean = state != null && ((state.step == MoveStep.COPYING && !state.paused) || state.step == MoveStep.VERIFYING)

        /** Called when [move] starts copying, from the foreground; the service stops when it is done or paused. */
        fun start(
            context: Context,
            move: RelayMove,
        ) {
            tracked.value = move
            FlowProgressForegroundService.start(context, RelayMoveForegroundService::class.java, TAG)
        }
    }
}
