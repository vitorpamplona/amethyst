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
package com.vitorpamplona.amethyst.commons.frontpage

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.ICacheProvider
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote

/**
 * What an edition cites: the posts behind its Source links and the people its bylines name, read
 * from the checked page ([PaperLinkSet.cited], [PaperLinkSet.profiled]). The screen loads them
 * while the edition shows, so a tapped Source opens at once and its author is already named.
 *
 * A link's relays are dropped: the paper writes none ([PaperLinkSet.citation]), and one that did
 * must not choose where the app connects. The posts are found the app's usual way, on their
 * authors' outbox relays and the hints the app already holds.
 */
@Immutable
class PaperSources(
    /** Cited posts with no address, by id, with their author when the link names one. */
    val events: List<CitedEvent>,
    /** Cited addressable posts (a stream, a listing, a long-form post). */
    val addresses: List<NAddress>,
    /** Everyone the edition names: the bylines and every cited post's author. */
    val people: List<HexKey>,
) {
    class CitedEvent(
        val id: HexKey,
        val author: HexKey?,
    )

    fun isEmpty() = events.isEmpty() && addresses.isEmpty() && people.isEmpty()

    /** The cache's notes for the cited posts; a post known only by id takes its author from the link. */
    fun notes(cache: ICacheProvider): List<Note> =
        events.mapNotNull { cited ->
            cache.checkGetOrCreateNote(cited.id)?.also { note ->
                if (note.author == null) cited.author?.let { note.author = cache.checkGetOrCreateUser(it) }
            }
        } + addresses.map { cache.getOrCreateAddressableNote(it.address()) }

    /** The cache's users for [people]. */
    fun users(cache: ICacheProvider): List<User> = people.mapNotNull { cache.checkGetOrCreateUser(it) }

    companion object {
        val EMPTY = PaperSources(emptyList(), emptyList(), emptyList())

        private val HREF = Regex("""href\s*=\s*(["'])(.*?)\1""", RegexOption.IGNORE_CASE)

        /** The sources [html]'s links in any of [linkSets] name, each once, in page order. */
        fun of(
            html: String,
            linkSets: List<PaperLinkSet> = PaperLinkSet.KNOWN,
        ): PaperSources {
            val events = LinkedHashMap<HexKey, CitedEvent>()
            val addresses = LinkedHashMap<String, NAddress>()
            val people = LinkedHashSet<HexKey>()
            HREF.findAll(html).forEach { match ->
                val href = match.groupValues[2].trim()
                val links = linkSets.firstOrNull { href.startsWith(it.citeBase) || href.startsWith(it.profileBase) } ?: return@forEach
                when (val entity = links.cited(href)) {
                    is NEvent -> {
                        val id = entity.hex.lowercase()
                        if (!isEventIdHex(id)) return@forEach
                        val author = entity.author?.lowercase()?.takeIf(::isEventIdHex)
                        if (events[id]?.author == null) events[id] = CitedEvent(id, author)
                        author?.let(people::add)
                    }

                    is NNote -> {
                        val id = entity.hex.lowercase()
                        if (isEventIdHex(id) && id !in events) events[id] = CitedEvent(id, null)
                    }

                    is NAddress -> {
                        if (!isEventIdHex(entity.author.lowercase())) return@forEach
                        val aTag = entity.aTag()
                        if (aTag !in addresses) addresses[aTag] = NAddress(entity.kind, entity.author, entity.dTag, emptyList())
                        people.add(entity.author.lowercase())
                    }

                    else -> {
                        links.profiled(href)?.let { people.add(it.lowercase()) }
                    }
                }
            }
            if (events.isEmpty() && addresses.isEmpty() && people.isEmpty()) return EMPTY
            return PaperSources(events.values.toList(), addresses.values.toList(), people.toList())
        }
    }
}
