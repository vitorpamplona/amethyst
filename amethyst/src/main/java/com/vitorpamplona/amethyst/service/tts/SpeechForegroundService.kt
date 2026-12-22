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
package com.vitorpamplona.amethyst.service.tts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.getSystemService
import com.vitorpamplona.amethyst.R
import com.vitorpamplona.amethyst.ui.MainActivity
import com.vitorpamplona.quartz.utils.Log

/** The notification's words, read from the shared strings before the service starts. */
class SpeechNotice(
    val title: String,
    val text: String,
    val pause: String,
)

/**
 * Keeps the app running while it reads aloud with the screen off or another app in front: without a
 * foreground service Android freezes it between two passages. It holds no audio of its own; its
 * notification pauses the reading. [AndroidSpeech]'s session starts and stops it.
 */
class SpeechForegroundService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        val reading = current
        when {
            reading == null -> {
                stopSelf()
            }

            intent?.action == ACTION_PAUSE -> {
                reading.onPause()
            }

            else -> {
                try {
                    foreground(notification(reading.notice))
                } catch (e: RuntimeException) {
                    // Not allowed from here: it reads on while the app is open.
                    Log.w("SpeechForegroundService", "Could not go to the foreground", e)
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun foreground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun notification(notice: SpeechNotice): Notification {
        getSystemService<NotificationManager>()?.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, notice.title, NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) },
        )
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return NotificationCompat
            .Builder(this, CHANNEL_ID)
            .setContentTitle(notice.title)
            .setContentText(notice.text)
            .setSmallIcon(R.drawable.amethyst)
            .setOngoing(true)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags))
            .addAction(0, notice.pause, PendingIntent.getService(this, 1, intent(this).setAction(ACTION_PAUSE), flags))
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .build()
    }

    private class Reading(
        val notice: SpeechNotice,
        val onPause: () -> Unit,
    )

    companion object {
        private const val CHANNEL_ID = "speech_foreground"
        private const val NOTIFICATION_ID = 0x5BEEC
        private const val ACTION_PAUSE = "com.vitorpamplona.amethyst.speech.PAUSE"

        @Volatile
        private var current: Reading? = null

        private fun intent(context: Context) = Intent(context, SpeechForegroundService::class.java)

        /**
         * Started plainly, not with startForegroundService: that one crashes the app when the reading
         * ends before the service got to run. The reader just pressed a button, so it is allowed.
         */
        fun start(
            context: Context,
            notice: SpeechNotice,
            onPause: () -> Unit,
        ) {
            current = Reading(notice, onPause)
            try {
                context.startService(intent(context))
            } catch (e: IllegalStateException) {
                Log.w("SpeechForegroundService", "Could not start", e)
            }
        }

        fun stop(context: Context) {
            current = null
            context.stopService(intent(context))
        }
    }
}
