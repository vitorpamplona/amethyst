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
package com.vitorpamplona.amethyst.commons.model

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.vitorpamplona.amethyst.commons.model.preferences.AppPreferenceStores
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.cancellation.CancellationException

/**
 * Per-account bounded LRU of `(rootEventId -> lastOpenedEpochSeconds)` so thread views can show
 * unread dots without storing per-note read flags in a database.
 */
class ThreadReadHistory(
    private val store: DataStore<Preferences>,
    private val maxEntries: Int = MAX_TRACKED_THREADS,
) {
    private val mutex = Mutex()
    private val cachedByAccount = HashMap<HexKey, LinkedHashMap<HexKey, Long>>()

    /**
     * Returns the timestamp recorded the previous time [accountPubkey] opened [rootId] (null on
     * first open), then records [openedAtSeconds] as the new last-opened time.
     */
    suspend fun snapshotAndMarkOpened(
        accountPubkey: HexKey,
        rootId: HexKey,
        openedAtSeconds: Long,
    ): Long? =
        mutex.withLock {
            val map = loadAccountLocked(accountPubkey)
            val previous = map.remove(rootId)
            // Ignore small backward jitter via maxOf, but recover if a past clock jump left a far-future timestamp.
            map[rootId] =
                if (previous != null && previous > openedAtSeconds + MAX_FUTURE_SKEW_SECONDS) {
                    openedAtSeconds
                } else {
                    maxOf(previous ?: 0L, openedAtSeconds)
                }
            while (map.size > maxEntries) {
                val eldest = map.keys.firstOrNull() ?: break
                map.remove(eldest)
            }
            persistAccountLocked(accountPubkey, map)
            previous
        }

    private suspend fun loadAccountLocked(accountPubkey: HexKey): LinkedHashMap<HexKey, Long> {
        cachedByAccount[accountPubkey]?.let { return it }
        val loaded =
            try {
                decodeEntries(store.data.first()[keyFor(accountPubkey)], maxEntries)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w("ThreadReadHistory", "Could not read thread read history", e)
                LinkedHashMap()
            }
        cachedByAccount[accountPubkey] = loaded
        return loaded
    }

    private suspend fun persistAccountLocked(
        accountPubkey: HexKey,
        map: LinkedHashMap<HexKey, Long>,
    ) {
        try {
            store.edit { prefs ->
                prefs[keyFor(accountPubkey)] = encodeEntries(map)
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w("ThreadReadHistory", "Could not save thread read history", e)
        }
    }

    companion object {
        const val FILE_NAME = "thread_read_history"
        const val MAX_TRACKED_THREADS = 200
        const val MAX_FUTURE_SKEW_SECONDS = 86_400L

        private val ID_UNESCAPE_REGEX = Regex("%(2C|25)")

        private fun keyFor(accountPubkey: HexKey) = stringPreferencesKey("read.$accountPubkey")

        private fun encodeId(id: HexKey): String = id.replace("%", "%25").replace(",", "%2C")

        private fun decodeId(id: String): HexKey =
            ID_UNESCAPE_REGEX.replace(id) { match ->
                if (match.groupValues[1] == "2C") "," else "%"
            }

        internal fun encodeEntries(entries: Map<HexKey, Long>): String = entries.entries.joinToString(",") { "${encodeId(it.key)}:${it.value}" }

        internal fun decodeEntries(
            raw: String?,
            maxEntries: Int = MAX_TRACKED_THREADS,
        ): LinkedHashMap<HexKey, Long> {
            val result = LinkedHashMap<HexKey, Long>()
            if (raw.isNullOrBlank()) return result
            raw.split(',').forEach { token ->
                val sep = token.lastIndexOf(':')
                if (sep <= 0 || sep >= token.lastIndex) return@forEach
                val id = decodeId(token.substring(0, sep))
                val ts = token.substring(sep + 1).toLongOrNull() ?: return@forEach
                if (id.isNotBlank() && ts > 0L) {
                    result.remove(id)
                    result[id] = ts
                }
            }
            while (result.size > maxEntries) {
                val eldest = result.keys.firstOrNull() ?: break
                result.remove(eldest)
            }
            return result
        }
    }
}

private val threadReadHistoryLock = KmpLock()
private val threadReadHistoryCache = mutableMapOf<AppPreferenceStores, ThreadReadHistory>()

fun AppPreferenceStores.threadReadHistory(): ThreadReadHistory =
    threadReadHistoryLock.withLock {
        threadReadHistoryCache.getOrPut(this) { ThreadReadHistory(getDataStore(ThreadReadHistory.FILE_NAME)) }
    }
