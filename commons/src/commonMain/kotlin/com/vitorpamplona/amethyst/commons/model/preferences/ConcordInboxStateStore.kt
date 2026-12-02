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
package com.vitorpamplona.amethyst.commons.model.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.vitorpamplona.amethyst.commons.model.concord.ConcordInboxStates
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * Per-account persistence for the Concord inbox choices ([ConcordInboxStates]: hidden, muted and
 * blocked communities). None of the three has a Nostr event behind it, so without this they would
 * silently reset on every restart — a blocked community's invite would come right back. Mirrors
 * [ConcordDirectInviteDeclineStore]: loads this account's saved sets into [states] on construction,
 * then writes every later change back. Construct once per account.
 */
class ConcordInboxStateStore(
    private val store: DataStore<Preferences>,
    private val scope: CoroutineScope,
    private val pubKeyHex: HexKey,
    private val states: ConcordInboxStates,
) {
    private val hiddenKey = stringSetPreferencesKey("$KEY_PREFIX$pubKeyHex.hidden")
    private val mutedKey = stringSetPreferencesKey("$KEY_PREFIX$pubKeyHex.muted")
    private val blockedKey = stringSetPreferencesKey("$KEY_PREFIX$pubKeyHex.blocked")

    init {
        scope.launch {
            restoreFromDisk()
            // drop(1) skips the value present at collection start, which restoreFromDisk already wrote.
            combine(states.hidden, states.muted, states.blocked) { h, m, b -> Triple(h, m, b) }
                .drop(1)
                .collect { (hidden, muted, blocked) -> persist(hidden, muted, blocked) }
        }
    }

    private suspend fun restoreFromDisk() {
        try {
            val prefs = store.data.first()
            states.restore(
                prefs[hiddenKey].orEmpty(),
                prefs[mutedKey].orEmpty(),
                prefs[blockedKey].orEmpty(),
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e("ConcordInbox") { "Error reading inbox states: ${e.message}" }
        }
    }

    private suspend fun persist(
        hidden: Set<String>,
        muted: Set<String>,
        blocked: Set<String>,
    ) {
        try {
            store.edit { prefs ->
                prefs[hiddenKey] = hidden
                prefs[mutedKey] = muted
                prefs[blockedKey] = blocked
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e("ConcordInbox") { "Error writing inbox states: ${e.message}" }
        }
    }

    companion object {
        private const val KEY_PREFIX = "concord.inboxStates."
    }
}
