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
package com.vitorpamplona.amethyst.commons.model.nip78AppSpecific

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.serialization.Serializable

/**
 * The user's choices about individual relays, synced in their own NIP-78 event
 * ([RelaySettingsState.D_TAG]) so a long list of relays never weighs on the main settings blob.
 * Each field of [defaults] holds for every relay; an entry in [relays] overrides it for one relay.
 * Unknown fields are ignored on read, so a newer version can add settings to [RelayOverrides]
 * without breaking this one.
 */
@Immutable
@Serializable
data class RelaySettings(
    val defaults: RelayDefaults = RelayDefaults(),
    /** Per-relay overrides, keyed by [NormalizedRelayUrl.url]. A relay with nothing overridden has no entry. */
    val relays: Map<String, RelayOverrides> = emptyMap(),
) {
    /** Whether a post started from [relay]'s feed goes to that relay alone. */
    fun postsOnlyTo(relay: NormalizedRelayUrl): Boolean = relays[relay.url]?.postOnlyHere ?: defaults.postOnlyHere

    /** These settings with [relay]'s "only this relay" set to [onlyHere]; the override goes away when it matches the default. */
    fun withPostsOnlyTo(
        relay: NormalizedRelayUrl,
        onlyHere: Boolean,
    ): RelaySettings {
        val current = relays[relay.url] ?: RelayOverrides()
        val updated = current.copy(postOnlyHere = onlyHere.takeIf { it != defaults.postOnlyHere })
        return copy(relays = if (updated.isEmpty()) relays - relay.url else relays + (relay.url to updated))
    }
}

/** What every relay does unless [RelaySettings.relays] says otherwise. */
@Immutable
@Serializable
data class RelayDefaults(
    /** Posts started from a relay's feed go to that relay alone, not to the user's outbox too. */
    val postOnlyHere: Boolean = false,
)

/** One relay's departures from [RelayDefaults]; a null field follows the default. */
@Immutable
@Serializable
data class RelayOverrides(
    val postOnlyHere: Boolean? = null,
) {
    fun isEmpty() = postOnlyHere == null
}
