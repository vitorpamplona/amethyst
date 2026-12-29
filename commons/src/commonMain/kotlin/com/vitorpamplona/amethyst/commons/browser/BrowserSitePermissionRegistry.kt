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
package com.vitorpamplona.amethyst.commons.browser

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.vitorpamplona.amethyst.commons.browser.BrowserSitePermission.Decision
import com.vitorpamplona.amethyst.commons.model.preferences.removeIfPresent
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile
import kotlin.coroutines.cancellation.CancellationException

/**
 * The user's answers to web sites' camera / microphone / location requests, per **origin**
 * (`https://example.com`), the way Chrome's site settings keep them, in a DataStore under
 * `"<origin>|<permission>"` keys. Absent = [Decision.ASK]: the browser prompts the next time the site
 * asks. The same answer holds on Tor and the open web: routing never changes it.
 *
 * In-memory state is authoritative for the session and written through to the store once one is
 * [attach]ed; answers given before the stored ones finished loading win over the disk copy. A store that
 * cannot be read or written is logged and otherwise ignored: the session keeps every answer, but one
 * whose write failed is not on disk, and the next write does not put it there (DataStore writes on top
 * of the file, not its cache). Android's `WebSitePermissionRegistry` (main process) and iOS's in-app
 * browser keep theirs here.
 */
class BrowserSitePermissionRegistry(
    private val scope: CoroutineScope,
) : BrowserSitePermissionStore {
    private val mutableDecisions = MutableStateFlow<Map<String, Map<BrowserSitePermission, Decision>>>(emptyMap())

    /** origin → permission → decision (only answered permissions appear). */
    override val decisions: StateFlow<Map<String, Map<BrowserSitePermission, Decision>>> = mutableDecisions.asStateFlow()

    @Volatile
    private var store: DataStore<Preferences>? = null

    // Writes, in the order the answers were given: one writer, so an answer and its reset (ALLOW, then
    // ASK) can never reach the disk the other way round, as two separate edits could. A write that fails
    // is dropped, not retried, and the writer goes on to the next answer.
    private val writes = Channel<Pair<String, Decision>>(Channel.UNLIMITED)

    /** Loads the stored answers from [dataStore] and writes every later answer there. Only the first call counts. */
    fun attach(dataStore: DataStore<Preferences>) {
        if (store != null) return
        store = dataStore
        scope.launch {
            for ((key, decision) in writes) {
                try {
                    dataStore.edit { prefs ->
                        val prefKey = stringPreferencesKey(key)
                        if (decision == Decision.ASK) prefs.removeIfPresent(prefKey) else prefs[prefKey] = decision.name
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w(TAG, "Could not store a site permission answer", e)
                }
            }
        }
        scope.launch {
            val stored =
                try {
                    dataStore.data.first()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w(TAG, "Could not load the stored site permission answers", e)
                    return@launch
                }
            val loaded = mutableMapOf<String, MutableMap<BrowserSitePermission, Decision>>()
            stored.asMap().forEach { (key, value) ->
                val origin = key.name.substringBeforeLast('|')
                val permission = BrowserSitePermission.fromKey(key.name.substringAfterLast('|')) ?: return@forEach
                val decision = runCatching { Decision.valueOf(value.toString()) }.getOrNull() ?: return@forEach
                loaded.getOrPut(origin) { mutableMapOf() }[permission] = decision
            }
            // Answers given this session (before hydration finished) win over the disk copy.
            mutableDecisions.update { current ->
                (loaded.keys + current.keys).associateWith { origin -> loaded[origin].orEmpty() + current[origin].orEmpty() }
            }
        }
    }

    fun decision(
        origin: String,
        permission: BrowserSitePermission,
    ): Decision = mutableDecisions.value[origin]?.get(permission) ?: Decision.ASK

    override fun set(
        origin: String,
        permission: BrowserSitePermission,
        decision: Decision,
    ) {
        mutableDecisions.update { current ->
            val forOrigin = current[origin].orEmpty().toMutableMap()
            if (decision == Decision.ASK) forOrigin.remove(permission) else forOrigin[permission] = decision
            if (forOrigin.isEmpty()) current - origin else current + (origin to forOrigin)
        }
        if (store == null) return
        writes.trySend("$origin|${permission.key}" to decision)
    }

    companion object {
        private const val TAG = "BrowserSitePermissionRegistry"

        /** The store's file name, the same on every front end. */
        const val FILE_NAME = "web_site_permissions"
    }
}
