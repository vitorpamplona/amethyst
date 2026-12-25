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
import com.vitorpamplona.amethyst.R
import com.vitorpamplona.amethyst.commons.relays.move.MoveStep
import com.vitorpamplona.amethyst.commons.relays.move.RelayMove
import com.vitorpamplona.amethyst.commons.relays.move.RelayMoveState
import com.vitorpamplona.amethyst.service.foreground.FlowProgressForegroundService
import com.vitorpamplona.amethyst.ui.stringRes
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn

/**
 * Keeps a Relay Move's copy and its verify going after the user leaves the app, with a progress
 * card in the notification shade. The card's action pauses the move, like the screen's Pause.
 */
class RelayMoveForegroundService : RelayCopyForegroundService<RelayMoveState?>() {
    override val channelId = CHANNEL_ID
    override val channelNameRes = R.string.relay_move_channel_name
    override val channelDescRes = R.string.relay_move_channel_description
    override val notificationId = NOTIFICATION_ID
    override val cancelAction = ACTION_PAUSE
    override val cancelLabelRes = R.string.relay_move_notification_pause

    override val wakeLockTag = "amethyst:relay-move"

    @OptIn(ExperimentalCoroutinesApi::class)
    private val moveState: StateFlow<RelayMoveState?> by lazy {
        tracked
            .flatMapLatest { it?.state ?: flowOf(null) }
            .stateIn(scope, SharingStarted.Eagerly, tracked.value?.state?.value)
    }

    override fun state(): StateFlow<RelayMoveState?> = moveState

    override fun isActive(value: RelayMoveState?) = isWorking(value)

    override fun cancelAll() {
        tracked.value?.stop()
    }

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
