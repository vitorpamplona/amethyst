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
package com.vitorpamplona.amethyst.service.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Context.RECEIVER_EXPORTED
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Receives the events Pokey (a relay-listening notification app) forwards with its implicit
 * `com.shared.NOSTR` broadcast, registered at runtime only.
 *
 * Pokey sends that broadcast with no permission and without sharing its identity, so Android
 * cannot tell us who sent it, and requiring a permission Pokey does not hold would stop it working.
 * Any installed app can therefore send one, and every payload is treated like an event from an
 * unknown relay: its signature is checked on insert, it passes every notification gate (muted
 * senders, Web of Trust, the rate limiter), WakeUps are refused
 * ([com.vitorpamplona.amethyst.commons.notifications.guards.BroadcastEventIntake]), and the
 * payload size and rate are capped. There is no manifest-declared receiver: since Android 8 it
 * could not receive Pokey's implicit broadcast anyway, and it only let other apps target us with
 * an explicit intent that woke the process.
 */
class PokeyReceiver : BroadcastReceiver() {
    companion object {
        const val POKEY_ACTION = "com.shared.NOSTR"
        const val TAG = "PokeyReceiver"
        val INTENT = IntentFilter(POKEY_ACTION)
    }

    val exceptionHandler =
        CoroutineExceptionHandler { _, throwable ->
            Log.e("AmethystCoroutine", "Caught exception: ${throwable.message}", throwable)
        }

    val scope = CoroutineScope(Dispatchers.IO + SupervisorJob() + exceptionHandler)

    fun register(app: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            app.registerReceiver(this, INTENT, RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            app.registerReceiver(this, INTENT)
        }
    }

    fun unregister(app: Context) {
        app.unregisterReceiver(this)
        scope.cancel()
    }

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action == POKEY_ACTION) { // it's best practice to verify intent action before performing any operation
            val eventStr = intent.getStringExtra("EVENT")
            Log.d(TAG) { "New Pokey Notification Arrived (${eventStr?.length ?: 0} chars)" }

            if (eventStr == null || !NotificationGuards.broadcasts.admitPayload(eventStr)) {
                Log.d(TAG) { "Dropped a Pokey broadcast: empty, oversized, or over the rate" }
                return
            }

            scope.launch {
                try {
                    val event = Event.fromJson(eventStr)
                    if (!NotificationGuards.broadcasts.admitEvent(event)) return@launch
                    // Feeds the shared cache; NotificationDispatcher observes and dispatches.
                    LocalCache.justConsume(event, null, false)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to parse Pokey Event", e)
                }
            }
        }
    }
}
