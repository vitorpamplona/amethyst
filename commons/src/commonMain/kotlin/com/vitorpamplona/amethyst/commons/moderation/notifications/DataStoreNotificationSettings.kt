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
package com.vitorpamplona.amethyst.commons.moderation.notifications

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import com.vitorpamplona.amethyst.commons.model.preferences.removeIfPresent
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * [NotificationSettings] in the app's shared settings DataStore, device-wide, for a front end without
 * `java.util.prefs` (iOS, the web). Off until the user turns notifications on. The kinds nobody chose
 * follow [kindDefaults].
 *
 * A platform that can block passes what [read] gave as [initial]. Elsewhere they read as off until the
 * store has been read, and a change made before that wins over what it held.
 */
class DataStoreNotificationSettings(
    private val store: DataStore<Preferences>,
    private val scope: CoroutineScope,
    kindDefaults: KindToggles = KindToggles(),
    initial: Preferences? = null,
) : NotificationSettings {
    private val enabledState = MutableStateFlow(false)
    private val kindsState = MutableStateFlow(kindDefaults)
    private val dndState = MutableStateFlow(DndState())
    private val previewState = MutableStateFlow(false)
    private var explicitlyDisabled = false

    /** What the user changed since the start: the stored value of these is older. */
    private val touched = mutableSetOf<Preferences.Key<*>>()

    override val enabled: StateFlow<Boolean> = enabledState.asStateFlow()
    override val kinds: StateFlow<KindToggles> = kindsState.asStateFlow()
    override val dnd: StateFlow<DndState> = dndState.asStateFlow()
    override val previewInToast: StateFlow<Boolean> = previewState.asStateFlow()

    init {
        if (initial != null) {
            load(initial)
        } else {
            scope.launch { read(store)?.let(::load) }
        }
    }

    private fun load(saved: Preferences) {
        if (ENABLED !in touched) {
            explicitlyDisabled = saved[ENABLED] == false
            enabledState.value = saved[ENABLED] ?: false
        }
        if (PREVIEW !in touched) previewState.value = saved[PREVIEW] ?: false
        if (DND_UNTIL !in touched) dndState.value = DndState(saved[DND_UNTIL])
        var kinds = kindsState.value
        for (kind in NotifKind.entries) {
            val key = keyFor(kind)
            if (key !in touched) saved[key]?.let { kinds = kinds.with(kind, it) }
        }
        kindsState.value = kinds
    }

    override fun setEnabled(v: Boolean) {
        explicitlyDisabled = !v
        enabledState.value = v
        save(ENABLED) { it[ENABLED] = enabledState.value }
    }

    override fun wasExplicitlyDisabled(): Boolean = explicitlyDisabled

    override fun setKindToggle(
        kind: NotifKind,
        v: Boolean,
    ) {
        kindsState.value = kindsState.value.with(kind, v)
        val key = keyFor(kind)
        save(key) { it[key] = kindsState.value.enabledFor(kind) }
    }

    override fun setManualDndUntil(epochSec: Long?) {
        dndState.value = DndState(epochSec?.takeIf { it > 0 })
        save(DND_UNTIL) {
            val until = dndState.value.manualUntilEpochSec
            if (until != null) it[DND_UNTIL] = until else it.removeIfPresent(DND_UNTIL)
        }
    }

    override fun setPreviewInToast(v: Boolean) {
        previewState.value = v
        save(PREVIEW) { it[PREVIEW] = previewState.value }
    }

    // Each write stores the value current when it runs, so two quick changes cannot land out of order.
    private fun save(
        key: Preferences.Key<*>,
        change: (MutablePreferences) -> Unit,
    ) {
        touched += key
        scope.launch {
            try {
                store.edit(change)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not save the notification settings", e)
            }
        }
    }

    companion object {
        private const val TAG = "NotificationSettings"
        private val ENABLED = booleanPreferencesKey("systemNotifications.enabled")
        private val DND_UNTIL = longPreferencesKey("systemNotifications.dnd_until")
        private val PREVIEW = booleanPreferencesKey("systemNotifications.preview")

        private fun keyFor(kind: NotifKind) = booleanPreferencesKey("systemNotifications.kind_" + kind.name.lowercase())

        /** What [store] holds, or null when it can't be read. */
        suspend fun read(store: DataStore<Preferences>): Preferences? =
            try {
                store.data.first()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not read the notification settings", e)
                null
            }
    }
}
