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
package com.vitorpamplona.amethyst.commons.articles.actions

import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.geohash.geohash
import com.vitorpamplona.quartz.nip01Core.tags.geohash.getGeoHash
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtags
import com.vitorpamplona.quartz.nip01Core.tags.references.references
import com.vitorpamplona.quartz.nip10Notes.content.findHashtags
import com.vitorpamplona.quartz.nip10Notes.content.findNostrUris
import com.vitorpamplona.quartz.nip10Notes.content.findURLs
import com.vitorpamplona.quartz.nip18Reposts.quotes.quotes
import com.vitorpamplona.quartz.nip23LongContent.LongFormContentEvent
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip30CustomEmoji.emojis
import com.vitorpamplona.quartz.nip36SensitiveContent.contentWarning
import com.vitorpamplona.quartz.nip36SensitiveContent.contentWarningReason
import com.vitorpamplona.quartz.nip36SensitiveContent.isSensitive
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nip57Zaps.splits.BaseZapSplitSetup
import com.vitorpamplona.quartz.nip57Zaps.splits.zapSplitSetup
import com.vitorpamplona.quartz.nip57Zaps.splits.zapSplits
import com.vitorpamplona.quartz.nip57Zaps.zapraiser.zapraiser
import com.vitorpamplona.quartz.nip57Zaps.zapraiser.zapraiserAmount
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag
import com.vitorpamplona.quartz.nip92IMeta.imetas
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * NIP-23 long-form articles (kind 30023) as the app's article composer and `amy article` build
 * them: the body's hashtags, links and `nostr:` quotes become tags, an edit keeps the article's
 * `d`. Pure: the callers sign and send (or wrap it as a NIP-37 draft, [com.vitorpamplona.amethyst.commons.drafts.actions.DraftTemplates]).
 */
object ArticleTemplates {
    data class Draft(
        val title: String,
        val body: String,
        val summary: String? = null,
        val image: String? = null,
        val publishedAt: Long = TimeUtils.now(),
        /** The `d` of the article being edited; else [slug], else a random one. */
        val existingDTag: String? = null,
        val slug: String = "",
        /** Topics picked outside the body (the composer's tag field, `--topic`). */
        val topics: List<String> = emptyList(),
        val geohash: String? = null,
        val zapRaiserAmount: Long? = null,
        val zapSplits: List<BaseZapSplitSetup>? = null,
        val contentWarning: String? = null,
        val expiration: Long? = null,
        val emojis: List<EmojiUrlTag> = emptyList(),
        val imetas: List<IMetaTag> = emptyList(),
    )

    /**
     * Every field of [article] the composer edits: title, summary, cover, body, `published_at`,
     * topics and the `d` it keeps, and its location, zap goal, zap splits, content warning,
     * expiration, custom emoji and file metadata, so an edit that touches none of them keeps them.
     */
    fun draftOf(article: LongFormContentEvent): Draft =
        Draft(
            title = article.title().orEmpty(),
            body = article.content,
            summary = article.summary(),
            image = article.image(),
            publishedAt = article.publishedAt() ?: article.createdAt,
            existingDTag = article.dTag(),
            topics = article.topics(),
            geohash = article.getGeoHash(),
            zapRaiserAmount = article.zapraiserAmount(),
            zapSplits = article.zapSplitSetup().ifEmpty { null },
            contentWarning = if (article.isSensitive()) article.contentWarningReason().orEmpty() else null,
            expiration = article.tags.expiration(),
            emojis = article.tags.emojis(),
            imetas = article.imetas(),
        )

    /** [draft] with a new [body]: the emoji and file metadata it no longer uses are dropped. */
    fun withBody(
        draft: Draft,
        body: String,
    ): Draft {
        val urls = findURLs(body).toSet()
        return draft.copy(
            body = body,
            emojis = draft.emojis.filter { ":${it.code}:" in body },
            imetas = draft.imetas.filter { it.url in urls },
        )
    }

    /** The article's `d`: the one it already has, else the slug, else 16 random characters. */
    fun dTagOf(draft: Draft): String = draft.existingDTag ?: draft.slug.trim().ifBlank { RandomInstance.randomChars(16) }

    /** Null when the title is blank: an article needs one. */
    fun article(draft: Draft): EventTemplate<LongFormContentEvent>? {
        if (draft.title.isBlank()) return null
        val body = draft.body
        return LongFormContentEvent.build(
            description = body,
            title = draft.title.trim(),
            summary = draft.summary?.trim()?.ifBlank { null },
            image = draft.image?.trim()?.ifBlank { null },
            publishedAt = draft.publishedAt,
            dTag = dTagOf(draft),
        ) {
            hashtags(findHashtags(body) + draft.topics)
            references(findURLs(body))
            quotes(findNostrUris(body))

            draft.geohash?.let { geohash(it) }
            draft.zapRaiserAmount?.let { zapraiser(it) }
            draft.zapSplits?.let { zapSplits(it) }
            draft.contentWarning?.let { contentWarning(it) }
            draft.expiration?.let { expiration(it) }

            emojis(draft.emojis)
            imetas(draft.imetas)
        }
    }
}
