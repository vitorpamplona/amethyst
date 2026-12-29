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
package com.vitorpamplona.amethyst.commons.highlights.actions

import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtags
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip01Core.tags.references.ReferenceTag
import com.vitorpamplona.quartz.nip10Notes.content.findHashtags
import com.vitorpamplona.quartz.nip10Notes.content.findNostrUris
import com.vitorpamplona.quartz.nip10Notes.content.findURLs
import com.vitorpamplona.quartz.nip18Reposts.quotes.quotes
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip30CustomEmoji.emojis
import com.vitorpamplona.quartz.nip36SensitiveContent.contentWarning
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nip84Highlights.HighlightEvent

/**
 * NIP-84 highlights (kind 9802) as the app's highlight composer and `amy highlight` build them:
 * the quote and where it came from, plus an optional comment whose mentions, links, hashtags,
 * `nostr:` quotes and emoji become tags like any note's. Pure: the callers sign and send.
 */
object HighlightTemplates {
    /** What was highlighted: the quote and its source (a web page, an article or a note). */
    data class Source(
        val quote: String,
        val url: String? = null,
        val prefix: String? = null,
        val suffix: String? = null,
        val context: String? = null,
        /** `<kind>:<pubkey>:<d>` of an addressable source. */
        val address: String? = null,
        val eventId: String? = null,
        val author: String? = null,
    )

    /**
     * Null when the quote is blank. [comment] is the already-tagged comment text (mentions as `nostr:`).
     * A non-null [contentWarning] marks it sensitive (NIP-36; blank for no reason) and a non-null
     * [expiration] asks relays to drop it at that unix time (NIP-40).
     */
    fun highlight(
        source: Source,
        comment: String? = null,
        mentions: List<PTag> = emptyList(),
        emojis: List<EmojiUrlTag> = emptyList(),
        contentWarning: String? = null,
        expiration: Long? = null,
    ): EventTemplate<HighlightEvent>? {
        val quote = source.quote.trim()
        if (quote.isEmpty()) return null
        val text = comment?.trim().orEmpty()
        return HighlightEvent.build(
            quote = quote,
            url = source.url?.trim()?.ifBlank { null },
            prefix = source.prefix,
            suffix = source.suffix,
            comment = text.ifBlank { null },
            context = source.context,
            address = source.address,
            event = source.eventId,
            author = source.author,
        ) {
            // NIP-84: what the comment cites is a `mention`, so it is never read as the source or its author.
            mentions.forEach { add(arrayOf(PTag.TAG_NAME, it.pubKey, it.relayHint?.url.orEmpty(), HighlightEvent.MENTION_MARKER)) }
            findURLs(text).distinct().forEach { add(ReferenceTag.assemble(it) + HighlightEvent.MENTION_MARKER) }
            hashtags(findHashtags(text))
            quotes(findNostrUris(text))
            emojis(emojis)
            contentWarning?.let { contentWarning(it) }
            expiration?.let { expiration(it) }
        }
    }
}
