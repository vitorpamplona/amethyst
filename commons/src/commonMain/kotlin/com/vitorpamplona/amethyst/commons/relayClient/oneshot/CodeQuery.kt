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
package com.vitorpamplona.amethyst.commons.relayClient.oneshot

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

/** What a shared code asks for: the event or address it names, or something of the person it names. */
class CodeQuery(
    val filter: Filter,
    val author: HexKey?,
    /** Relays the code itself names. */
    val hints: Set<NormalizedRelayUrl>,
) {
    constructor(ref: EventRef) : this(ref.filter, ref.author, ref.hints)

    constructor(person: NamedUser) : this(Filter(authors = listOf(person.pubKey)), person.pubKey, person.relays)

    /**
     * This query with [flags] on top. A person's code asks for their profile until a kind (or an
     * event id) says otherwise. An event's or address's own limit of one stays. A field the code
     * already fills can't be asked for twice: that is an [IllegalArgumentException].
     */
    fun narrowedBy(flags: Filter): CodeQuery {
        val kinds = only("--kind", filter.kinds, flags.kinds)
        val ids = only("--id", filter.ids, flags.ids)
        val profile = kinds == null && ids == null
        val identifiers = only("--tag d=", filter.tags?.get("d"), flags.tags?.get("d"))
        return CodeQuery(
            filter =
                Filter(
                    ids = ids,
                    authors = only("--author", filter.authors, flags.authors),
                    kinds = if (profile) listOf(MetadataEvent.KIND) else kinds,
                    tags = (flags.tags.orEmpty() + if (identifiers == null) emptyMap() else mapOf("d" to identifiers)).ifEmpty { null },
                    since = flags.since,
                    until = flags.until,
                    limit = if (profile) 1 else filter.limit ?: flags.limit,
                    search = flags.search,
                ),
            author = author,
            hints = hints,
        )
    }

    private fun <T : Any> only(
        flag: String,
        code: T?,
        given: T?,
    ): T? {
        require(code == null || given == null) { "$flag can't be combined with this code, which already says it" }
        return code ?: given
    }
}
