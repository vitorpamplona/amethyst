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
package com.vitorpamplona.amethyst.commons.ui.note

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip11RelayInfo.loadRelayInfo
import com.vitorpamplona.amethyst.commons.ui.screen.LocalDisplaySettings
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * The relay that signed [baseNote] with its NIP-11 `self` key (a Buzz notice such as "added you
 * to this channel"), when that key has no profile of its own; null otherwise. A card names that
 * relay instead of showing the key's bare npub.
 */
@Composable
fun rememberProfilelessRelaySigner(baseNote: Note): NormalizedRelayUrl? {
    val relayCount = baseNote.relays.size
    val signer = remember(baseNote, relayCount) { mutableStateOf(profilelessRelaySigner(baseNote)) }
    // The relay's `self` key comes from its NIP-11 document, which may not have loaded when the card
    // first composed: load the documents of the note's relays that have none yet, and look again as
    // each one arrives, so the card names the relay instead of staying a bare npub. Decided once, so
    // the first answer does not cancel the others; an author with a name needs none of it.
    val missing =
        remember(baseNote, relayCount) {
            if (signer.value != null || baseNote.author?.metadataOrNull()?.bestName() != null) {
                emptyList()
            } else {
                val nip11 = LocalCache.appHost.nip11Cache
                baseNote.relays.filter { nip11.peek(it) == null }
            }
        }
    if (missing.isEmpty()) return signer.value

    LaunchedEffect(baseNote, relayCount) {
        val nip11 = LocalCache.appHost.nip11Cache
        coroutineScope {
            missing.forEach { relay ->
                launch {
                    nip11.loadRelayInfo(
                        relay = relay,
                        onInfo = { signer.value = profilelessRelaySigner(baseNote) },
                        onError = { _, _, _ -> },
                    )
                }
            }
        }
    }
    return signer.value
}

private fun profilelessRelaySigner(baseNote: Note): NormalizedRelayUrl? = if (baseNote.author?.metadataOrNull()?.bestName() != null) null else LocalCache.relayThatSigned(baseNote)

/** [relay]'s NIP-11 name, or its address while that has not loaded. */
@Composable
fun RelaySignerName(
    relay: NormalizedRelayUrl,
    modifier: Modifier = Modifier,
    textColor: Color = Color.Unspecified,
) {
    val info by loadRelayInfo(relay)
    Text(
        text = info.name?.ifBlank { null } ?: relay.displayUrl(),
        modifier = modifier,
        color = textColor,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** [relay]'s NIP-11 icon, round, at the author picture's [size]. */
@Composable
fun RelaySignerPicture(
    relay: NormalizedRelayUrl,
    size: Dp,
) {
    val info by loadRelayInfo(relay)
    RenderRelayIcon(
        displayUrl = relay.displayUrl(),
        iconUrl = info.icon,
        loadProfilePicture = LocalDisplaySettings.current.showProfilePictures,
        loadRobohash = LocalDisplaySettings.current.loadRobohash,
        pingInMs = 0,
        iconModifier = Modifier.size(size).clip(CircleShape),
    )
}
