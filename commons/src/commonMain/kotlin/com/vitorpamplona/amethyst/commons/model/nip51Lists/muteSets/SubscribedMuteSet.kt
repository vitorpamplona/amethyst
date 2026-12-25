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
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent

/**
 * A mute set ([MuteSetEvent.KIND]) the account subscribes to, as the cache has it, with the words
 * that apply after [MuteSetWordRules.wordsThatApply] and whether they apply under
 * [MuteSetWordRules.MAX_SUBSCRIBED_WORDS_TOTAL] ([state]).
 */
@Immutable
data class SubscribedMuteSet(
    val address: Address,
    /** Where the subscription list says the set was seen; null when it does not say. */
    val relayHint: NormalizedRelayUrl?,
    /** Null when the set has no title tag, or no version of it is known. */
    val title: String?,
    val description: String?,
    /** The set's words after the per-set rules, whether or not they apply; empty when no version is known. */
    val words: List<String>,
    /** How many `word` tags the set holds, before the per-set rules; more than [MuteSetWordRules.MAX_WORDS_PER_SET] means it is too long to apply in full. */
    val rawWordCount: Int,
    /** When the known version was signed, in seconds; null when no version is known. */
    val createdAt: Long?,
    val state: State,
    /** The people, hashtags and threads the set holds, whether or not they apply. */
    val entries: MuteSetEntries = MuteSetEntries.EMPTY,
) {
    /** The set's author. */
    val curator: HexKey get() = address.pubKeyHex

    /** [words] when [state] lets them apply, else none. */
    val appliedWords: List<String> get() = if (state.applies) words else emptyList()

    /** [entries] when [state] lets them apply, else none. */
    val appliedEntries: MuteSetEntries get() = if (state.applies) entries else MuteSetEntries.EMPTY

    enum class State(
        /** Whether the set's words hide anything. */
        val applies: Boolean,
    ) {
        /** The set's event is in the cache, from a relay or signed here. */
        Loaded(true),

        /** The version saved on this device, restored at start; no relay has delivered it this session. */
        Remembered(true),

        /** No version of the set is known: never loaded, or deleted by its curator. */
        Unavailable(false),

        /** A version is known, but the total limit was reached at this set or one before it. */
        OverLimit(false),
    }

    companion object {
        /**
         * The rows for [sets], each subscription entry with the version of its set that was found
         * (null when none). Walking in order, a set that would take the applied words past
         * [MuteSetWordRules.MAX_SUBSCRIBED_WORDS_TOTAL] is over the limit, and so is every set
         * after it, however small. A set with no version counts as zero and does not stop the walk.
         * A set whose version is in [remembered] (event ids) and within the limit is
         * [State.Remembered].
         */
        fun fromSubscriptions(
            sets: List<Pair<AddressBookmark, MuteSetEvent?>>,
            remembered: Set<HexKey> = emptySet(),
        ): List<SubscribedMuteSet> {
            var total = 0
            var limitReached = false
            return sets.map { (entry, event) ->
                if (event == null) {
                    SubscribedMuteSet(
                        address = entry.address,
                        relayHint = entry.relayHint,
                        title = null,
                        description = null,
                        words = emptyList(),
                        rawWordCount = 0,
                        createdAt = null,
                        state = State.Unavailable,
                    )
                } else {
                    val rawWords = event.words()
                    val words = MuteSetWordRules.wordsThatApply(rawWords)
                    limitReached = limitReached || total + words.size > MuteSetWordRules.MAX_SUBSCRIBED_WORDS_TOTAL
                    if (!limitReached) total += words.size
                    SubscribedMuteSet(
                        address = entry.address,
                        relayHint = entry.relayHint,
                        title = event.title(),
                        description = event.description(),
                        words = words,
                        rawWordCount = rawWords.size,
                        createdAt = event.createdAt,
                        state =
                            when {
                                // The limit is on words: a set of only people, hashtags or threads still applies.
                                limitReached && words.isNotEmpty() -> State.OverLimit

                                event.id in remembered -> State.Remembered

                                else -> State.Loaded
                            },
                        entries = MuteSetEntries.of(event),
                    )
                }
            }
        }
    }
}
