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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.nip99Classifieds.normalized
import com.vitorpamplona.amethyst.commons.nip99Classifieds.reviews.ReviewActions
import com.vitorpamplona.amethyst.commons.nip99Classifieds.reviews.ReviewAverage
import com.vitorpamplona.amethyst.commons.nip99Classifieds.reviews.ReviewBoard
import com.vitorpamplona.amethyst.commons.nip99Classifieds.reviews.ReviewDraft
import com.vitorpamplona.amethyst.commons.nip99Classifieds.reviews.ReviewProblem
import com.vitorpamplona.amethyst.commons.nip99Classifieds.reviews.parseReviewSubject
import com.vitorpamplona.amethyst.commons.nip99Classifieds.reviews.seller
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.review.ProductReviewEvent
import com.vitorpamplona.quartz.nip99Classifieds.review.ReviewSubject

/** `amy review …` — Open Markets reviews (kind 31555), written and counted by commons' [ReviewActions] and [ReviewBoard]. */
internal object ReviewCommands {
    val USAGE =
        """
        |amy review — reviews of products and sellers (Open Markets, kind 31555)
        |
        |  review write SUBJECT --recommend yes|no [--quality N] [--value N] [--delivery N]
        |                       [--communication N] [--text T] [--relay URL]
        |      your review, in the place of the one you wrote before; what you leave out stays.
        |      Stars go from 1 to 5, and 0 takes them back.
        |  review list SUBJECT [--relay URL]     the reviews and their average
        |  review delete SUBJECT [--relay URL]   removes yours
        |
        |  SUBJECT is a listing (naddr or 30402:pubkey:d), or p:USER for a seller.
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "review",
            tail,
            "review <write|list|delete> …",
            help = USAGE,
            routes =
                mapOf(
                    "write" to { rest -> write(dataDir, rest) },
                    "list" to { rest -> list(dataDir, rest) },
                    "delete" to { rest -> delete(dataDir, rest) },
                ),
        )

    private suspend fun subject(
        ctx: Context,
        raw: String,
    ): ReviewSubject {
        if (raw.startsWith(ProductReviewEvent.MERCHANT_PREFIX)) return ReviewSubject.Merchant(ctx.requireUserHex(raw.removePrefix(ProductReviewEvent.MERCHANT_PREFIX)))
        val address =
            ActionSupport
                .address(raw)
                ?.address
                ?.normalized()
                ?.takeIf { it.kind == ClassifiedsEvent.KIND }
        return requireNotNull(address?.let { parseReviewSubject(it.toValue()) }) { "'$raw' is not a listing (naddr or 30402:pubkey:d) or a seller (p:USER)" }
    }

    private suspend fun own(
        ctx: Context,
        args: Args,
        subject: ReviewSubject,
    ): ProductReviewEvent? = ActionSupport.latestAddressable(ctx, args, ProductReviewEvent.KIND, ctx.identity.pubKeyHex, subject.toDTag()) as? ProductReviewEvent

    private fun Args.stars(category: String): Int? =
        flag(category)?.let { raw ->
            requireNotNull(raw.trim().toIntOrNull()?.takeIf { it in 0..ReviewDraft.MAX_STARS }) { "--$category expects 1 to ${ReviewDraft.MAX_STARS}, or 0 to take it back, got '$raw'" }
        }

    private suspend fun write(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "subject")
        val recommends =
            when (val raw = args.flag("recommend")?.trim()?.lowercase()) {
                null -> null
                "yes" -> true
                "no" -> false
                else -> throw IllegalArgumentException("--recommend expects yes or no, got '$raw'")
            }
        val stars = ReviewDraft.CATEGORIES.associateWith { args.stars(it) }
        val text = args.flag("text")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val subject = subject(ctx, ref)
            val previous = own(ctx, args, subject)
            val before = previous?.let { ReviewDraft.of(it) } ?: ReviewDraft()
            val draft =
                stars.entries
                    .fold(before) { draft, (category, count) -> if (count == null) draft else draft.withStars(category, count.takeIf { it > 0 }) }
                    .copy(isPositive = recommends ?: before.isPositive, text = text ?: before.text)
            val publisher = AmyShopPublisher(ctx, relays)
            val actions = ReviewActions(publisher, ctx.identity.pubKeyHex)
            when (actions.problemOf(subject, draft)) {
                ReviewProblem.OWN -> return@use Output.error("own_subject", "you can't review what you sell")
                ReviewProblem.NO_THUMB -> throw IllegalArgumentException("missing required flag: --recommend")
                null -> Unit
            }
            val sent =
                try {
                    actions.publish(subject, draft, previous)
                } catch (e: IllegalStateException) {
                    return@use Output.error("rejected", e.message)
                }
            Output.emit(describe(sent) + mapOf("replaced" to previous?.id, "accepted_by" to publisher.acceptedBy[sent.id].orEmpty()))
            0
        }
    }

    private suspend fun delete(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "subject")
        val relays = RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val review = own(ctx, args, subject(ctx, ref)) ?: return@use Output.error("not_found", "no review of yours for $ref")
            try {
                ReviewActions(AmyShopPublisher(ctx, relays), ctx.identity.pubKeyHex).delete(review)
            } catch (e: IllegalStateException) {
                return@use Output.error("rejected", e.message)
            }
            Output.emit(mapOf("deleted" to listOf(review.address().toValue())))
            0
        }
    }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "subject")
        RawEventSupport.relayFlag(args)
        args.rejectUnknown()
        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val subject = subject(ctx, ref)
            val earlier = (subject as? ReviewSubject.Product)?.let { earlierVersions(ctx, args, it.address) }.orEmpty()
            val dTags = (listOf(subject) + earlier.map { ReviewSubject.Product(it) }).map { it.toDTag() }
            val found =
                ActionSupport
                    .collectFrom<Event>(ctx, args, subject.seller(), Filter(kinds = listOf(ProductReviewEvent.KIND), tags = mapOf("d" to dTags)))
                    .filterIsInstance<ProductReviewEvent>()
            // Amy has no Web of Trust to split them by, so `trusted` is left out rather than guessed.
            val board = ReviewBoard.of(found, subject, earlier, isTrusted = { false })
            Output.emit(
                mapOf(
                    "subject" to subject.toDTag(),
                    "count" to board.reviews.size,
                    "average" to board.everyone?.let { describe(it) },
                    "reviews" to board.reviews.map { describe(it.event) + mapOf("earlier_version" to it.isEarlierVersion) },
                    "skipped" to found.size - board.reviews.size,
                ),
            )
            0
        }
    }

    /** Followed through the store only: [ReviewBoard.earlierVersions] is not a suspend walk. */
    private suspend fun earlierVersions(
        ctx: Context,
        args: Args,
        address: Address,
    ): List<Address> {
        val seller = address.pubKeyHex
        val listings =
            ActionSupport
                .collectFrom<Event>(ctx, args, seller, Filter(kinds = listOf(ClassifiedsEvent.KIND), authors = listOf(seller)))
                .filterIsInstance<ClassifiedsEvent>()
                .associateBy { it.address().normalized() }
        return listings[address]?.let { ReviewBoard.earlierVersions(it, listings::get) }.orEmpty()
    }

    private fun describe(average: ReviewAverage) = mapOf("count" to average.count, "stars" to average.stars)

    private fun describe(review: ProductReviewEvent): Map<String, Any?> =
        mapOf(
            "event_id" to review.id,
            "address" to review.address().toValue(),
            "pubkey" to review.pubKey,
            "recommends" to review.thumb()?.let { it >= 0.5 },
            "stars" to review.score()?.let { it * ReviewDraft.MAX_STARS },
            "ratings" to review.ratings().filterNot { it.isThumb() }.associate { it.category to it.score * ReviewDraft.MAX_STARS },
            "text" to review.content,
            "created_at" to review.createdAt,
        )
}
