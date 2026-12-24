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
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip10Notes.threadRootIdOrSelf
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip19Bech32.entities.NProfile
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.EventTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.HashtagTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.MuteTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.UserTag
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent

/**
 * What a mute set hides besides its words: people (`p`), hashtags (`t`, lowercase) and threads
 * (`e`, the id of the thread's root), each without repeats, in the set's order.
 */
@Immutable
data class MuteSetEntries(
    val users: Set<HexKey> = emptySet(),
    val hashtags: Set<String> = emptySet(),
    val threads: Set<HexKey> = emptySet(),
) {
    val size: Int get() = users.size + hashtags.size + threads.size

    fun isEmpty() = users.isEmpty() && hashtags.isEmpty() && threads.isEmpty()

    operator fun plus(other: MuteSetEntries) =
        when {
            other.isEmpty() -> this
            isEmpty() -> other
            else -> MuteSetEntries(users + other.users, hashtags + other.hashtags, threads + other.threads)
        }

    companion object {
        val EMPTY = MuteSetEntries()

        fun of(event: MuteSetEvent): MuteSetEntries {
            val users = event.mutedUserIds()
            val hashtags = event.mutedHashtags()
            val threads = event.mutedThreadIds()
            if (users.isEmpty() && hashtags.isEmpty() && threads.isEmpty()) return EMPTY
            return MuteSetEntries(users.toSet(), hashtags.mapTo(LinkedHashSet()) { it.lowercase() }, threads.toSet())
        }

        /**
         * The entry [text] names when it is not a word: `#hashtag`, a person (`npub`, `nprofile`)
         * or a thread (`note`, `nevent`), with or without `nostr:`. Null for anything else, a
         * longer text that only contains one of them included.
         */
        fun parse(text: String): MuteTag? {
            val input = text.trim()
            if (input.isEmpty() || input.any { it.isWhitespace() }) return null
            if (input.startsWith("#")) {
                return input
                    .drop(1)
                    .lowercase()
                    .takeIf { it.isNotEmpty() && '#' !in it }
                    ?.let(::HashtagTag)
            }
            val bech32 = input.removePrefix("nostr:").lowercase()
            if (BECH32_PREFIXES.none { bech32.startsWith(it) }) return null
            return when (val entity = Nip19Parser.uriToRoute(bech32)?.entity) {
                is NPub -> UserTag(entity.hex)
                is NProfile -> UserTag(entity.hex, entity.relay.firstOrNull())
                is NNote -> EventTag(entity.hex)
                is NEvent -> EventTag(entity.hex, entity.relay.firstOrNull())
                else -> null
            }
        }

        /**
         * [text] naming its thread's root when it is a reply: hiding looks at the root only, so a
         * reply's own id would hide nothing. As it is when [eventOf] doesn't know the event.
         */
        inline fun atThreadRoot(
            text: String,
            eventOf: (HexKey) -> Event?,
        ): String {
            val thread = parse(text) as? EventTag ?: return text
            val root = eventOf(thread.eventId)?.threadRootIdOrSelf() ?: return text
            return if (root == thread.eventId) text else NNote.create(root)
        }

        private val BECH32_PREFIXES = listOf("npub1", "nprofile1", "note1", "nevent1")
    }
}
