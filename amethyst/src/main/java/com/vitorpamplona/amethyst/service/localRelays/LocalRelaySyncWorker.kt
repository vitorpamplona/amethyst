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
package com.vitorpamplona.amethyst.service.localRelays

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.vitorpamplona.amethyst.Amethyst
import com.vitorpamplona.amethyst.LocalPreferences
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/**
 * Catches every loaded account's local relays up with its outbox, inbox and DM relays while the
 * app is not in use: every few hours, on a network and with enough battery, it runs the account's
 * [com.vitorpamplona.amethyst.commons.model.localRelays.LocalRelaySync] if one is due. A no-op for
 * accounts without a local relay.
 */
class LocalRelaySyncWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {
    override suspend fun doWork(): Result {
        // Most people have no local relay: read each saved account's settings, which is cheap,
        // and load (relays, signer, subscriptions) only the accounts that have one. A cold
        // process has none loaded; a warm one gets the account it already holds back.
        val cache = Amethyst.instance.accountsCache
        var checked = 0
        LocalPreferences.allSavedAccounts().forEach { saved ->
            if (!saved.canSign()) return@forEach
            try {
                val settings = LocalPreferences.loadAccountConfigFromEncryptedStorage(saved.npub) ?: return@forEach
                if (settings.localRelayServers.value.isEmpty()) return@forEach
                // One at a time: each holds a side client and pages its relays. Each call waits
                // for the sync it starts (or the one already running), so the job does not end
                // mid-sync.
                cache.loadAccount(settings).localRelaySync.syncIfStale()
                checked++
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Local relay sync of ${saved.npub} failed", e)
            }
        }
        Log.d(TAG) { "Synced the local relays of $checked accounts" }
        return Result.success()
    }

    companion object {
        private const val TAG = "LocalRelaySyncWorker"
        private const val WORK_NAME = "local_relay_sync"

        fun schedule(context: Context) {
            val constraints =
                Constraints
                    .Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true)
                    .build()

            val request =
                PeriodicWorkRequestBuilder<LocalRelaySyncWorker>(6, TimeUnit.HOURS)
                    .setConstraints(constraints)
                    .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        /** Drops the periodic chain, so a device with no local relay is not woken every few hours. */
        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }
    }
}
