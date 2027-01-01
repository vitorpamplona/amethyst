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
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ShopPublisher
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip99Classifieds.review.ProductReviewEvent
import com.vitorpamplona.quartz.nip99Classifieds.review.ReviewSubject
import com.vitorpamplona.quartz.nip99Classifieds.review.tags.ReviewRatingTag
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlin.math.roundToInt

/** A review as the form holds it. */
@Immutable
data class ReviewDraft(
    /** The thumb the spec asks for; null until chosen. */
    val isPositive: Boolean? = null,
    /** One to five stars by category; a category without any is left out. */
    val stars: Map<String, Int> = emptyMap(),
    val text: String = "",
    /** Categories another app scored that the form doesn't show, kept as they are. */
    val otherScores: Map<String, Double> = emptyMap(),
) {
    val isReady: Boolean get() = isPositive != null

    fun withStars(
        category: String,
        count: Int?,
    ) = copy(stars = if (count == null) stars - category else stars + (category to count))

    companion object {
        /** What the form asks about: a product's delivery and the talk with its seller are part of buying it. */
        val CATEGORIES = listOf(ReviewRatingTag.QUALITY, ReviewRatingTag.VALUE, ReviewRatingTag.DELIVERY, ReviewRatingTag.COMMUNICATION)

        const val MAX_STARS = 5

        fun of(review: ProductReviewEvent): ReviewDraft {
            val scores = review.ratings().filterNot { it.isThumb() }.associate { it.category to it.score }
            return ReviewDraft(
                isPositive = review.thumb()?.let { it >= 0.5 },
                stars = scores.filterKeys { it in CATEGORIES }.mapValues { (_, score) -> starsOf(score) }.filterValues { it > 0 },
                text = review.content,
                otherScores = scores.filterKeys { it !in CATEGORIES },
            )
        }

        fun starsOf(score: Double): Int = (score * MAX_STARS).roundToInt()
    }
}

/** Why a review can't be written. */
enum class ReviewProblem {
    /** Reviewing one's own product or shop. */
    OWN,

    /** No thumb chosen. */
    NO_THUMB,
}

/** Writing, changing and removing Open Markets reviews, for the form and `amy review`. */
class ReviewActions(
    private val publisher: ShopPublisher,
    private val me: HexKey,
) {
    fun problemOf(
        subject: ReviewSubject,
        draft: ReviewDraft,
    ): ReviewProblem? =
        when {
            subject.seller() == me -> ReviewProblem.OWN
            !draft.isReady -> ReviewProblem.NO_THUMB
            else -> null
        }

    /** Publishes [draft] in the place of [previous], the reviewer's own review of [subject] if there is one. */
    suspend fun publish(
        subject: ReviewSubject,
        draft: ReviewDraft,
        previous: ProductReviewEvent? = null,
    ): ProductReviewEvent {
        problemOf(subject, draft)?.let { throw IllegalArgumentException("This review can't be published: $it") }
        return publisher.send(template(subject, draft, previous))
    }

    suspend fun delete(review: ProductReviewEvent) {
        require(review.pubKey == me) { "Only its author can delete a review" }
        publisher.delete(listOf(review))
    }

    companion object {
        fun template(
            subject: ReviewSubject,
            draft: ReviewDraft,
            previous: ProductReviewEvent? = null,
        ): EventTemplate<ProductReviewEvent> {
            val thumb = if (draft.isPositive == true) 1.0 else 0.0
            val scores = draft.stars.filterValues { it > 0 }.mapValues { (_, count) -> count.coerceAtMost(ReviewDraft.MAX_STARS) / ReviewDraft.MAX_STARS.toDouble() } + draft.otherScores
            val createdAt = TimeUtils.nextCreatedAt(previous?.createdAt)
            val text = draft.text.trim()
            return when (subject) {
                is ReviewSubject.Product -> ProductReviewEvent.build(subject.address, thumb, text, scores, createdAt)
                is ReviewSubject.Merchant -> ProductReviewEvent.buildForMerchant(PTag(subject.pubKey), thumb, text, scores, createdAt)
            }
        }
    }
}
