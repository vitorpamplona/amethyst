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
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * [NotificationSettings] in the app's shared settings DataStore, device-wide, for a front end
 * without `java.util.prefs` (iOS). Off until the user turns notifications on. The per-kind choices
 * are the front end's own [defaultKinds] and Do Not Disturb is the system's: no screen here sets either.
 */
class DataStoreNotificationSettings(
    initial: Snapshot,
    private val store: DataStore<Preferences>,
    private val scope: CoroutineScope,
    defaultKinds: KindToggles = KindToggles(),
) : NotificationSettings {
    /** What is stored; [enabled] is null until the user first touches the switch. */
    data class Snapshot(
        val enabled: Boolean? = null,
        val preview: Boolean = false,
    )

    private var explicitlyDisabled = initial.enabled == false
    private val mutableEnabled = MutableStateFlow(initial.enabled ?: false)
    private val mutablePreview = MutableStateFlow(initial.preview)

    override val enabled: StateFlow<Boolean> = mutableEnabled.asStateFlow()
    override val kinds: StateFlow<KindToggles> = MutableStateFlow(defaultKinds)
    override val dnd: StateFlow<DndState> = MutableStateFlow(DndState())
    override val previewInToast: StateFlow<Boolean> = mutablePreview.asStateFlow()

    override fun setEnabled(v: Boolean) {
        explicitlyDisabled = !v
        mutableEnabled.value = v
        write { it[ENABLED] = mutableEnabled.value }
    }

    override fun wasExplicitlyDisabled(): Boolean = explicitlyDisabled

    override fun setKindToggle(
        kind: NotifKind,
        v: Boolean,
    ) {}

    override fun setManualDndUntil(epochSec: Long?) {}

    override fun setPreviewInToast(v: Boolean) {
        mutablePreview.value = v
        write { it[PREVIEW] = mutablePreview.value }
    }

    // Each write stores the value current when it runs, so two quick changes cannot land out of order.
    private fun write(block: (MutablePreferences) -> Unit) {
        scope.launch {
            try {
                store.edit { block(it) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Could not save the notification settings", e)
            }
        }
    }

    companion object {
        private const val TAG = "NotificationSettings"
        private val ENABLED = booleanPreferencesKey("systemNotifications.enabled")
        private val PREVIEW = booleanPreferencesKey("systemNotifications.preview")

        /** Reads the stored settings; on a read error notifications start off. */
        suspend fun load(store: DataStore<Preferences>): Snapshot =
            try {
                val prefs = store.data.first()
                Snapshot(enabled = prefs[ENABLED], preview = prefs[PREVIEW] ?: false)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Could not read the notification settings", e)
                Snapshot()
            }
    }
}
