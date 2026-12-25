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
package com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent

/**
 * One of the account's own mute sets ([MuteSetEvent.KIND]), as its latest version says. Every
 * field is read as the set holds it, including words another client wrote that this one would
 * refuse. A card or detail screen showing anyone's set reads it the same way, through [of].
 */
@Immutable
data class OwnedMuteSet(
    val address: Address,
    /** Null when the set has no title tag; this client never writes one without it. */
    val title: String?,
    val description: String?,
    /** The public words, in the set's order. */
    val words: List<String>,
    /** When the latest version was signed, in seconds. */
    val createdAt: Long,
    /** The people, hashtags and threads it holds. */
    val entries: MuteSetEntries = MuteSetEntries.EMPTY,
) {
    /** The set's `d` tag. */
    val identifier: String get() = address.dTag

    /**
     * [words] without exact repeats, in their first order: what every screen lists and counts. A
     * set another client wrote can repeat a word, and this client shows it once.
     */
    val distinctWords: List<String> by lazy(LazyThreadSafetyMode.PUBLICATION) { words.distinct() }

    companion object {
        /** The order sets are listed in: by title (case-insensitive), untitled ones last, then by identifier so the order holds still. */
        val LIST_ORDER: Comparator<OwnedMuteSet> = compareBy<OwnedMuteSet, String?>(nullsLast(String.CASE_INSENSITIVE_ORDER)) { it.title }.thenBy { it.identifier }

        /** The set [event] holds, whoever wrote it. */
        fun of(event: MuteSetEvent) =
            OwnedMuteSet(
                address = event.address(),
                title = event.title(),
                description = event.description(),
                words = event.words(),
                createdAt = event.createdAt,
                entries = MuteSetEntries.of(event),
            )
    }
}
