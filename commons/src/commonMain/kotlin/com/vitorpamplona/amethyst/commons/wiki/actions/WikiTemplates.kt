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
package com.vitorpamplona.amethyst.commons.wiki.actions

import com.vitorpamplona.quartz.experimental.forks.forkOf
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtags
import com.vitorpamplona.quartz.nip01Core.tags.references.references
import com.vitorpamplona.quartz.nip10Notes.content.findHashtags
import com.vitorpamplona.quartz.nip10Notes.content.findNostrUris
import com.vitorpamplona.quartz.nip10Notes.content.findURLs
import com.vitorpamplona.quartz.nip18Reposts.quotes.quotes
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip30CustomEmoji.emojis
import com.vitorpamplona.quartz.nip54Wiki.WikiArticleEvent
import com.vitorpamplona.quartz.nip54Wiki.WikiMergeRequestEvent
import com.vitorpamplona.quartz.nip54Wiki.WikiRedirectEvent

/**
 * NIP-54 wiki articles (kind 30818) as the app's wiki editor and `amy wiki` build them: the slug
 * normalized into the `d`, the body's hashtags, links and `nostr:` quotes as tags, and a fork
 * naming the article it forks. Pure: the callers sign and send.
 */
object WikiTemplates {
    /** Null when the title, the normalized slug or the body is blank. */
    fun article(
        title: String,
        slug: String,
        body: String,
        summary: String? = null,
        image: String? = null,
        emojis: List<EmojiUrlTag> = emptyList(),
        forkOf: WikiArticleEvent? = null,
    ): EventTemplate<WikiArticleEvent>? {
        val dTag = WikiRedirectEvent.normalizeSlug(slug)
        if (title.isBlank() || dTag.isEmpty() || body.isBlank()) return null
        return WikiArticleEvent.build(
            description = body,
            title = title.trim(),
            summary = summary?.trim()?.ifBlank { null },
            image = image,
            dTag = dTag,
        ) {
            hashtags(findHashtags(body))
            references(findURLs(body))
            quotes(findNostrUris(body))
            emojis(emojis)
            forkOf?.let { forkOf(it) }
        }
    }

    /** [fromSlug] points to [target]: a topic's other name leads to the article (kind 30819). */
    fun redirect(
        fromSlug: String,
        target: Address,
        relay: NormalizedRelayUrl? = null,
    ): EventTemplate<WikiRedirectEvent>? = if (WikiRedirectEvent.normalizeSlug(fromSlug).isEmpty()) null else WikiRedirectEvent.build(fromSlug, target, relay)

    /** Asks [target]'s author to merge [source], another version of their article, made from [target] as it is now (kind 818). */
    fun mergeRequest(
        source: WikiArticleEvent,
        target: WikiArticleEvent,
        explanation: String = "",
        relay: NormalizedRelayUrl? = null,
    ): EventTemplate<WikiMergeRequestEvent> = WikiMergeRequestEvent.build(target.address(), target.pubKey, source.id, explanation, target.id, relay)
}
