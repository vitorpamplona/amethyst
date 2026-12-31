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

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * What the user's taps asked for, from the tap on. A like, boost, bookmark or follow takes a
 * signature, and with a remote signer that is seconds; the button shows what the user asked for
 * from the tap instead, and goes back if the action fails.
 *
 * An entry is written synchronously on the tap, before any work starts. While its work runs it
 * wins over what the cache says; once the work is done it still wins until the cache agrees, so a
 * button does not flick back for the moment between the event's consume and its observer's update.
 * A failed action removes its entry: the button shows the cache again, which never changed.
 *
 * A second tap on a target whose work is still running is refused, so nothing is signed twice.
 */
@Stable
class PendingActions {
    /** One action on one target. */
    sealed interface Key {
        /** The user's reaction to a note. The target is the reaction's content, or null for none. */
        data class React(
            val noteId: HexKey,
        ) : Key

        /** Whether the user boosted a note. */
        data class Boost(
            val noteId: HexKey,
        ) : Key

        /** Whether a note is in the user's bookmarks, public or private. */
        data class Bookmark(
            val noteId: HexKey,
            val private: Boolean,
        ) : Key

        /** Whether the user follows a person. */
        data class Follow(
            val pubkey: HexKey,
        ) : Key

        /**
         * The user's answer to [subject]: an RSVP, a poll vote, a status. The target is the
         * answer: an RSVP status, the chosen options, the status text.
         */
        data class Answer(
            val subject: String,
        ) : Key

        /** Whether [item] is in one of the user's lists of things followed, joined or saved. */
        data class InList(
            val list: ListKind,
            val item: String,
        ) : Key
    }

    /** The user's lists that a follow, join or save button edits. */
    enum class ListKind {
        HASHTAG,
        GEOHASH,
        RELAY_FEED,
        TRUSTED_RELAY,
        COMMUNITY,
        PUBLIC_CHAT,
        EPHEMERAL_CHAT,
        ALGO_FEED,
        FOLLOW_SET,
        SLASH_COMMAND,
        EMOJI_PACK,

        /** A person in one of the user's people lists or follow packs: the item is the list's address, the side and the person. */
        PEOPLE_LIST,
    }

    /** What a tap asked for: [target] is the state the button shows. */
    class Entry(
        val target: Any?,
        val done: Boolean,
    )

    private val _state = MutableStateFlow<Map<Key, Entry>>(emptyMap())
    val state: StateFlow<Map<Key, Entry>> = _state.asStateFlow()

    /** [state] as snapshot state, so a composable reads a key without a coroutine to collect it. */
    private var entries: Map<Key, Entry> by mutableStateOf(emptyMap())
    private val lock = KmpLock()

    /** Every write goes through here: under the lock, so [entries] never ends behind [state]. */
    private fun change(transform: (Map<Key, Entry>) -> Map<Key, Entry>) =
        lock.withLock {
            val next = transform(_state.value)
            _state.value = next
            entries = next
        }

    /**
     * Records that the user asked for [target] on [key]. Returns the entry to settle with
     * [succeeded] or [failed], or null when an action on [key] is still running: the tap is
     * refused, not queued. With [replaceRunning] the new entry takes the running one's place
     * instead, for actions that queue behind each other: the older one then settles nothing.
     */
    fun begin(
        key: Key,
        target: Any?,
        replaceRunning: Boolean = false,
    ): Entry? {
        var created: Entry? = null
        change { current ->
            if (!replaceRunning && current[key]?.done == false) {
                created = null
                current
            } else {
                val entry = Entry(target, done = false)
                created = entry
                current + (key to entry)
            }
        }
        return created
    }

    /**
     * The work of [entry] is done: it is kept until the cache agrees, or [forget] drops it. Returns
     * the finished entry to hand to [forget], or null when a newer tap already replaced it.
     */
    fun succeeded(
        key: Key,
        entry: Entry,
    ): Entry? {
        var finished: Entry? = null
        change { current ->
            if (current[key] === entry) {
                val done = Entry(entry.target, done = true)
                finished = done
                current + (key to done)
            } else {
                finished = null
                current
            }
        }
        return finished
    }

    /** The work of [entry] failed: the button goes back to what the cache says. */
    fun failed(
        key: Key,
        entry: Entry,
    ) = change { current -> if (current[key] === entry) current - key else current }

    /** Drops [finished] once its time to wait for the cache is up, unless a newer tap replaced it. */
    fun forget(
        key: Key,
        finished: Entry,
    ) = change { current -> if (current[key] === finished) current - key else current }

    fun entryFlow(key: Key): Flow<Entry?> = state.map { it[key] }.distinctUntilChanged()

    fun entryNow(key: Key): Entry? = state.value[key]

    /** [entryNow] for composition: what reads it runs again when the entries change. */
    fun entryShown(key: Key): Entry? = entries[key]

    companion object {
        /** How long a finished action may wait for the cache to agree before the cache wins. */
        const val AGREEMENT_TIMEOUT_MS = 3_000L

        /** How long a tap whose event is being mined keeps showing before the cache wins anyway. */
        const val MINED_AGREEMENT_TIMEOUT_MS = 10 * 60_000L

        /** What a button shows for [entry] when the cache says [observed]. */
        @Suppress("UNCHECKED_CAST")
        fun <T> shown(
            observed: T,
            entry: Entry?,
        ): T =
            when {
                entry == null -> observed
                !entry.done -> entry.target as T
                observed != entry.target -> entry.target as T
                else -> observed
            }

        /**
         * How much a counter moves while [shown] differs from [observed]: +1 for an action the
         * cache does not count yet, -1 for an undo it still counts, 0 once it agrees.
         */
        fun countDelta(
            observedOn: Boolean,
            shownOn: Boolean,
        ): Int =
            when {
                shownOn && !observedOn -> 1
                !shownOn && observedOn -> -1
                else -> 0
            }
    }
}
