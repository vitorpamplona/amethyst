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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.reviews

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.nip99Classifieds.normalized
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.review.ProductReviewEvent
import com.vitorpamplona.quartz.nip99Classifieds.review.ReviewSubject

/** A review counted for a product or a seller. Nobody checks that its author bought anything. */
@Immutable
data class ListedReview(
    val event: ProductReviewEvent,
    /** 0 to 1, over the thumb and the categories. */
    val score: Double,
    /** Written by somebody the reader trusts. */
    val isTrusted: Boolean,
    /** Of a listing this one replaced, so it may describe something else. */
    val isEarlierVersion: Boolean,
    /** The reader's own: listed first, and no evidence of what others think. */
    val isOwn: Boolean = false,
) {
    val isPositive: Boolean get() = (event.thumb() ?: 0.0) >= 0.5
}

/** [count] reviews and their mean score, 0 to 1. */
@Immutable
data class ReviewAverage(
    val count: Int,
    val score: Double,
) {
    /** Out of five, for stars. */
    val stars: Double get() = score * 5

    companion object {
        fun of(reviews: List<ListedReview>): ReviewAverage? = if (reviews.isEmpty()) null else ReviewAverage(reviews.size, reviews.sumOf { it.score } / reviews.size)
    }
}

/** The reviews of one subject, the reader's own and then the ones from people they trust first, each newest first. */
@Immutable
data class ReviewBoard(
    val reviews: List<ListedReview>,
    /** Without the reviews of earlier versions, as [trusted] is. */
    val everyone: ReviewAverage?,
    val trusted: ReviewAverage?,
) {
    companion object {
        val EMPTY = ReviewBoard(emptyList(), null, null)

        /** A chain of replaced listings is a claim, and following it can loop. */
        private const val MAX_VERSIONS = 10

        /**
         * The listings [product] replaced, newest first. Only its own seller's count: anybody can
         * say their product replaces a well reviewed one.
         */
        fun earlierVersions(
            product: ClassifiedsEvent,
            find: (Address) -> ClassifiedsEvent?,
        ): List<Address> {
            val seen = linkedSetOf(product.address().normalized())
            var current: ClassifiedsEvent? = product
            while (current != null && seen.size <= MAX_VERSIONS) {
                val older = current.supersedes()?.normalized() ?: break
                if (older.pubKeyHex != product.pubKey || !seen.add(older)) break
                current = find(older)
            }
            return seen.drop(1)
        }

        /**
         * The board of [subject]. Left out: reviews of anything else, in another app's format or
         * without a score, the seller's own, and those of [isHidden] authors. A person counts once:
         * their review of this version hides the one they wrote of an earlier one.
         */
        fun of(
            events: Collection<ProductReviewEvent>,
            subject: ReviewSubject,
            earlier: List<Address> = emptyList(),
            isTrusted: (HexKey) -> Boolean,
            isHidden: (HexKey) -> Boolean = { false },
            reader: HexKey? = null,
        ): ReviewBoard {
            val seller = subject.seller()
            val older = earlier.mapTo(HashSet()) { ReviewSubject.Product(it) }
            val found =
                events.mapNotNull { event ->
                    val about = event.subject()?.normalized() ?: return@mapNotNull null
                    val isEarlier = about in older
                    if (about != subject.normalized() && !isEarlier) return@mapNotNull null
                    if (event.pubKey == seller || isHidden(event.pubKey)) return@mapNotNull null
                    ListedReview(event, event.score() ?: return@mapNotNull null, event.pubKey != reader && isTrusted(event.pubKey), isEarlier, event.pubKey == reader)
                }
            val perAuthor = found.groupBy { it.event.pubKey }.values.map { own -> own.minWith(compareBy<ListedReview> { it.isEarlierVersion }.thenByDescending { it.event.createdAt }) }
            val current = perAuthor.filterNot { it.isEarlierVersion }
            return ReviewBoard(
                reviews =
                    perAuthor.sortedWith(
                        compareByDescending<ListedReview> { it.isOwn }
                            .thenByDescending { it.isTrusted }
                            .thenBy { it.isEarlierVersion }
                            .thenByDescending { it.event.createdAt }
                            .thenBy { it.event.id },
                    ),
                everyone = ReviewAverage.of(current),
                trusted = ReviewAverage.of(current.filter { it.isTrusted }),
            )
        }
    }
}

/** Whoever sells what is reviewed. */
fun ReviewSubject.seller(): HexKey =
    when (this) {
        is ReviewSubject.Product -> address.pubKeyHex.lowercase()
        is ReviewSubject.Merchant -> pubKey.lowercase()
    }

internal fun ReviewSubject.normalized(): ReviewSubject =
    when (this) {
        is ReviewSubject.Product -> ReviewSubject.Product(address.normalized())
        is ReviewSubject.Merchant -> this
    }

/** What a route or a command names: a product's address, or `p:<merchant>`; also a review's own `d`. */
fun parseReviewSubject(text: String): ReviewSubject? {
    val trimmed = text.trim()
    val isPrefixed = trimmed.startsWith(ProductReviewEvent.PRODUCT_PREFIX) || trimmed.startsWith(ProductReviewEvent.MERCHANT_PREFIX)
    return ReviewSubject.parse(if (isPrefixed) trimmed else ProductReviewEvent.PRODUCT_PREFIX + trimmed)
}
