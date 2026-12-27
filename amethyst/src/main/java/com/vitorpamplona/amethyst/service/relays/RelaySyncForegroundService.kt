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
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventSync
import com.vitorpamplona.amethyst.service.foreground.FlowProgressForegroundService
import com.vitorpamplona.amethyst.ui.stringRes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/**
 * Keeps a Relay Sync going after the user leaves the app, with a progress card in the notification
 * shade. The card's action cancels the sync, like the screen's Cancel: it can be resumed there.
 * Accounts sync independently, so there can be several at once: the card adds them up.
 */
class RelaySyncForegroundService : RelayCopyForegroundService<RelaySyncForegroundService.Progress?>() {
    /** Relays read so far, of [total]. */
    data class Progress(
        val done: Int,
        val total: Int,
    )

    override val channelId = CHANNEL_ID
    override val channelNameRes = R.string.event_sync_title
    override val channelDescRes = R.string.relay_move_channel_description
    override val notificationId = NOTIFICATION_ID
    override val cancelAction = ACTION_CANCEL
    override val cancelLabelRes = R.string.event_sync_cancel
    override val wakeLockTag = "amethyst:relay-sync"

    @OptIn(ExperimentalCoroutinesApi::class)
    private val progress: StateFlow<Progress?> by lazy {
        tracked
            .flatMapLatest { syncs -> if (syncs.isEmpty()) flowOf(null) else combine(syncs.map { it.progress() }) { sumOf(it.asList()) } }
            .stateIn(scope, SharingStarted.Eagerly, sumOf(tracked.value.map { sync -> sync.running()?.let { Progress(it.relaysCompleted.value, it.totalRelays.value) } }))
    }

    private fun sumOf(all: List<Progress?>): Progress? = all.filterNotNull().reduceOrNull { a, b -> Progress(a.done + b.done, a.total + b.total) }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun EventSync.progress(): Flow<Progress?> = syncState.flatMapLatest { state -> (state as? EventSync.SyncState.Running)?.progress() ?: flowOf(null) }

    private fun EventSync.SyncState.Running.progress(): Flow<Progress> = combine(relaysCompleted, totalRelays, ::Progress)

    override fun state(): StateFlow<Progress?> = progress

    override fun isActive(value: Progress?) = value != null

    override fun cancelAll() {
        tracked.value.forEach { it.cancel() }
    }

    override fun onDestroy() {
        // A sync that is over holds on to its account, which may have logged out by now.
        tracked.update { syncs -> syncs.filter { it.running() != null } }
        super.onDestroy()
    }

    override fun render(value: Progress?): Content {
        val total = value?.total ?: 0
        val done = (value?.done ?: 0).coerceAtMost(total)
        return Content(
            title = stringRes(this, R.string.event_sync_title),
            text = if (total > 0) "$done / $total" else null,
            bar = if (total > 0) Bar.Determinate(done.toDouble() / total) else Bar.Indeterminate,
        )
    }

    companion object {
        private const val TAG = "RelaySyncFgs"
        private const val CHANNEL_ID = "relay_sync"
        private const val NOTIFICATION_ID = 0x525359 // "RSY"
        private const val ACTION_CANCEL = "com.vitorpamplona.amethyst.relays.SYNC_CANCEL"

        /** The syncs the card shows. */
        private val tracked = MutableStateFlow<List<EventSync>>(emptyList())

        private fun EventSync.running() = syncState.value as? EventSync.SyncState.Running

        /**
         * Called when [sync] starts running; the service stops when all are over. A sync the system
         * assistant starts with the app in the background runs without it where Android won't let a
         * service start from there.
         */
        fun start(
            context: Context,
            sync: EventSync,
        ) {
            tracked.update { syncs -> syncs.filter { it !== sync && it.running() != null } + sync }
            FlowProgressForegroundService.start(context, RelaySyncForegroundService::class.java, TAG)
        }
    }
}
