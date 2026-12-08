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
package com.vitorpamplona.amethyst.ui.tor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.vitorpamplona.amethyst.R
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.tor_progress_channel_description
import com.vitorpamplona.amethyst.commons.resources.tor_progress_channel_id
import com.vitorpamplona.amethyst.commons.resources.tor_progress_channel_name
import com.vitorpamplona.amethyst.commons.resources.tor_progress_downloading
import com.vitorpamplona.amethyst.commons.resources.tor_progress_downloading_unknown
import com.vitorpamplona.amethyst.commons.resources.tor_progress_ready
import com.vitorpamplona.amethyst.commons.resources.tor_progress_starting
import com.vitorpamplona.amethyst.commons.resources.tor_splash_connecting
import com.vitorpamplona.amethyst.commons.resources.tor_status_connected
import com.vitorpamplona.amethyst.commons.tor.TorBackend
import com.vitorpamplona.amethyst.commons.tor.TorManager
import com.vitorpamplona.amethyst.commons.tor.TorProgressNotice
import com.vitorpamplona.amethyst.commons.tor.TorProgressNoticeGate
import com.vitorpamplona.amethyst.commons.tor.TorServiceStatus
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.amethyst.ui.MainActivity
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Opt-in notification ([com.vitorpamplona.amethyst.commons.tor.TorSettings.progressNotification],
 * switched in the Tor settings) that shows the internal Tor client's startup: a progress bar with
 * the directory-download percentage, the current phase and a timer since the attempt began. When
 * Tor is ready it switches to a short "connected" notice that dismisses itself.
 *
 * It watches the backend's own [TorBackend.status], **not** [TorManager.status]: the manager's
 * flow starts Tor as soon as anything collects it, and a notification must never be the reason
 * Tor runs.
 */
class TorProgressNotifier(
    private val context: Context,
    private val scope: CoroutineScope,
    private val enabled: StateFlow<Boolean>,
    private val status: StateFlow<TorServiceStatus>,
    private val bootstrapProgress: StateFlow<Int>,
    /**
     * True while the process is allowed to keep making Tor progress (app in foreground or an
     * always-on foreground service is running). When false, Android's cached-app freezer can
     * suspend the process within ~10s, so any ongoing notification is hidden before freeze.
     */
    private val visible: StateFlow<Boolean> = MutableStateFlow(true),
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    @Volatile private var channelCreated = false

    /** Start of the current connecting span, for the notification's timer. 0 when not connecting. */
    private var attemptStartedAtMs = 0L

    fun start() {
        val gate = TorProgressNoticeGate()
        scope.launch {
            combine(enabled, status, bootstrapProgress, visible) { on, s, p, vis ->
                gate.next(on, s, p, vis)
            }.distinctUntilChanged()
                .collectLatest { notice ->
                    val posted = show(notice)
                    // SystemUI enforces IN_PROGRESS_TIMEOUT_MS if the OS freezes or kills this
                    // process before it can cancel the notification. While alive and still
                    // connecting, silently re-post the cached Notification to keep the TTL fresh.
                    if (notice.isInProgress && posted != null) {
                        val nm = NotificationManagerCompat.from(context)
                        while (true) {
                            delay(IN_PROGRESS_REFRESH_MS)
                            post(nm, posted)
                        }
                    }
                }
        }
    }

    private suspend fun show(notice: TorProgressNotice): Notification? {
        val nm = NotificationManagerCompat.from(context)

        if (notice.isInProgress) {
            if (attemptStartedAtMs == 0L) attemptStartedAtMs = nowMs()
        } else {
            attemptStartedAtMs = 0L
        }

        if (notice == TorProgressNotice.Hidden) {
            nm.cancel(NOTIFICATION_ID)
            return null
        }

        // POST_NOTIFICATIONS is runtime-granted on Android 13+.
        if (!nm.areNotificationsEnabled()) return null
        ensureChannel()

        val builder =
            NotificationCompat
                .Builder(context, loadStringRes(Res.string.tor_progress_channel_id))
                .setSmallIcon(R.drawable.amethyst)
                .setContentIntent(openAppIntent())
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setLocalOnly(true)

        when (notice) {
            TorProgressNotice.Starting -> {
                builder
                    .setContentTitle(loadStringRes(Res.string.tor_splash_connecting))
                    .setContentText(loadStringRes(Res.string.tor_progress_starting))
                    .setProgress(0, 0, true)
                    .inProgress()
            }

            is TorProgressNotice.Downloading -> {
                val percent = notice.percent
                builder.setContentTitle(loadStringRes(Res.string.tor_splash_connecting))
                if (percent != null) {
                    builder
                        .setContentText(loadStringRes(Res.string.tor_progress_downloading, percent))
                        .setSubText("$percent%")
                        .setProgress(100, percent, false)
                } else {
                    builder
                        .setContentText(loadStringRes(Res.string.tor_progress_downloading_unknown))
                        .setProgress(0, 0, true)
                }
                builder.inProgress()
            }

            TorProgressNotice.Ready -> {
                builder
                    .setContentTitle(loadStringRes(Res.string.tor_status_connected))
                    .setContentText(loadStringRes(Res.string.tor_progress_ready))
                    .setOngoing(false)
                    .setAutoCancel(true)
                    .setTimeoutAfter(READY_VISIBLE_MS)
            }

            TorProgressNotice.Hidden -> {
                return null
            }
        }

        val notification = builder.build()
        post(nm, notification)
        return notification
    }

    private fun post(
        nm: NotificationManagerCompat,
        notification: Notification,
    ) {
        if (!nm.areNotificationsEnabled()) return
        try {
            nm.notify(NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            // Race: permission revoked between the check above and notify().
            Log.w(TAG, "Could not post the Tor progress notification", e)
        }
    }

    private fun NotificationCompat.Builder.inProgress(): NotificationCompat.Builder =
        setOngoing(true)
            .setShowWhen(true)
            .setWhen(attemptStartedAtMs)
            .setUsesChronometer(true)
            .setTimeoutAfter(IN_PROGRESS_TIMEOUT_MS)

    private fun openAppIntent(): PendingIntent =
        PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private suspend fun ensureChannel() {
        if (channelCreated) return
        val channel =
            NotificationChannel(
                loadStringRes(Res.string.tor_progress_channel_id),
                loadStringRes(Res.string.tor_progress_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = loadStringRes(Res.string.tor_progress_channel_description)
                setShowBadge(false)
            }
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        channelCreated = true
    }

    companion object {
        private const val TAG = "TorProgressNotifier"
        private const val NOTIFICATION_ID = 0x7042
        private const val READY_VISIBLE_MS = 5_000L

        /**
         * SystemUI-enforced ceiling for an ongoing progress notification. If Android freezes or
         * kills the process mid-bootstrap, NotificationManagerService removes it automatically
         * instead of leaving a frozen chronometer ticking for hours.
         */
        private const val IN_PROGRESS_TIMEOUT_MS = 120_000L

        /** Heartbeat while alive and in progress to keep [IN_PROGRESS_TIMEOUT_MS] fresh. */
        private const val IN_PROGRESS_REFRESH_MS = 60_000L
    }
}
