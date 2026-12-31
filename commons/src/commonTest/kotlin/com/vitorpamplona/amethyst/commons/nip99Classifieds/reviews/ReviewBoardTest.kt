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

import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ShopPublisher
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.review.ProductReviewEvent
import com.vitorpamplona.quartz.nip99Classifieds.review.ReviewSubject
import com.vitorpamplona.quartz.nip99Classifieds.review.tags.ReviewRatingTag
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReviewBoardTest {
    private val seller = "aa".repeat(32)
    private val friend = "bb".repeat(32)
    private val stranger = "cc".repeat(32)
    private val mug = Address(ClassifiedsEvent.KIND, seller, "mug")
    private val oldMug = Address(ClassifiedsEvent.KIND, seller, "mug-v1")
    private val subject = ReviewSubject.Product(mug)
    private var ids = 0

    private fun review(
        by: String,
        thumb: String,
        of: Address = mug,
        at: Long = 100,
        vararg tags: Array<String>,
    ) = raw(by, "a:${of.toValue()}", at, arrayOf("a", of.toValue()), arrayOf("rating", thumb, "thumb"), *tags)

    private fun raw(
        by: String,
        d: String,
        at: Long,
        vararg tags: Array<String>,
    ) = ProductReviewEvent((++ids).toString(16).padStart(64, '0'), by, at, arrayOf(arrayOf("d", d), *tags), "Nice", "22".repeat(64))

    private fun board(
        vararg events: ProductReviewEvent,
        earlier: List<Address> = emptyList(),
        hidden: Set<String> = emptySet(),
    ) = ReviewBoard.of(events.toList(), subject, earlier, { it == friend }, { it in hidden })

    @Test
    fun aBusySellersReviewsLeaveRoomForTheProducts() {
        val merchant = ReviewSubject.Merchant(seller)
        val events =
            List(300) { raw(it.toString(16).padStart(64, '0'), "p:$seller", 1_000L + it, arrayOf("rating", "1", "thumb")) } +
                List(300) { review(it.toString(16).padStart(64, '0'), "1", oldMug, at = 500L + it) } +
                review(friend, "1", at = 1)
        // What a relay sends: the newest of each filter.
        val sent = ReviewLoader.filters(subject, listOf(ReviewSubject.Product(oldMug)), merchant).flatMapTo(HashSet()) { filter -> events.filter { filter.copy(limit = null).match(it) }.sortedByDescending { it.createdAt }.take(filter.limit!!) }
        assertEquals(1, ReviewBoard.of(sent, subject, isTrusted = { false }).everyone?.count)
        assertTrue(ReviewBoard.of(sent, merchant, isTrusted = { false }).reviews.isNotEmpty())
    }

    @Test
    fun peopleTheReaderTrustsAreAveragedApartAndComeFirst() {
        val board = board(review(stranger, "0", at = 900), review(friend, "1", at = 100, tags = arrayOf(arrayOf("rating", "0.6", "quality"))))
        assertEquals(listOf(friend, stranger), board.reviews.map { it.event.pubKey })
        assertEquals(ReviewAverage(1, 0.8), board.trusted)
        assertEquals(ReviewAverage(2, 0.4), board.everyone)
        assertTrue(board.reviews[0].isPositive && !board.reviews[1].isPositive)
    }

    @Test
    fun theReadersOwnReviewComesFirstAndIsNotFromSomebodyTheyTrust() {
        val events = listOf(review(friend, "1"), review(stranger, "0"))
        val board = ReviewBoard.of(events, subject, isTrusted = { true }, reader = stranger)
        assertEquals(listOf(stranger, friend), board.reviews.map { it.event.pubKey })
        assertEquals(1, board.trusted?.count)
        assertEquals(2, board.everyone?.count)
    }

    @Test
    fun reviewsThatDoNotFitAreSkipped() {
        val shopstr = raw(stranger, "$stranger:mug", 1, arrayOf("rating", "5", "quality"))
        val old = raw(friend, "g:30402:$seller:mug", 1, arrayOf("rating", "1"))
        val noThumb = raw("dd".repeat(32), "a:${mug.toValue()}", 1, arrayOf("rating", "1", "quality"))
        val other = review("ee".repeat(32), "1", of = Address(ClassifiedsEvent.KIND, seller, "lamp"))
        assertEquals(ReviewBoard.EMPTY, board(shopstr, old, noThumb, other, review(seller, "1"), review("ff".repeat(32), "1", at = 1), hidden = setOf("ff".repeat(32))))
    }

    @Test
    fun reviewsOfAnEarlierListingAreListedButNotAveraged() {
        val board = board(review(friend, "1", of = oldMug, at = 5), review(friend, "0", at = 6), review(stranger, "1", of = oldMug), earlier = listOf(oldMug))
        assertEquals(listOf(friend to false, stranger to true), board.reviews.map { it.event.pubKey to it.isEarlierVersion })
        assertEquals(ReviewAverage(1, 0.0), board.everyone)
    }

    @Test
    fun aChainOfEarlierListingsStopsAtLoopsAndStrangers() {
        fun listing(
            address: Address,
            replaces: Address?,
        ) = ClassifiedsEvent("1".repeat(64), address.pubKeyHex, 1, listOfNotNull(arrayOf("d", address.dTag), replaces?.let { arrayOf("supersedes", it.toValue()) }).toTypedArray(), "", "22".repeat(64))

        val loop = mapOf(mug to listing(mug, oldMug), oldMug to listing(oldMug, mug))
        assertEquals(listOf(oldMug), ReviewBoard.earlierVersions(loop.getValue(mug), loop::get))

        val famous = Address(ClassifiedsEvent.KIND, stranger, "famous")
        assertEquals(emptyList(), ReviewBoard.earlierVersions(listing(mug, famous)) { null })

        val long = (0..50).map { Address(ClassifiedsEvent.KIND, seller, "v$it") }
        val chain = long.mapIndexed { i, address -> address to listing(address, long.getOrNull(i + 1)) }.toMap()
        assertEquals(10, ReviewBoard.earlierVersions(chain.getValue(long[0]), chain::get).size)
    }

    @Test
    fun aSubjectIsReadFromARouteOrACommand() {
        assertEquals(subject, parseReviewSubject(mug.toValue()))
        assertEquals(subject, parseReviewSubject("a:${mug.toValue()}"))
        assertEquals(ReviewSubject.Merchant(seller), parseReviewSubject("p:$seller"))
        assertNull(parseReviewSubject("30023:$seller:post"))
        assertNull(parseReviewSubject("nonsense"))
    }
}

class ReviewActionsTest {
    private val signer = NostrSignerSync(KeyPair())
    private val seller = "aa".repeat(32)
    private val mug = ReviewSubject.Product(Address(ClassifiedsEvent.KIND, seller, "mug"))

    private class Publisher(
        private val signer: NostrSignerSync,
    ) : ShopPublisher {
        val deleted = mutableListOf<Event>()

        override suspend fun <T : Event> send(template: EventTemplate<T>): T = signer.sign(template)

        override suspend fun delete(events: List<Event>) {
            deleted.addAll(events)
        }
    }

    private val publisher = Publisher(signer)
    private val actions = ReviewActions(publisher, signer.pubKey)

    @Test
    fun aReviewIsWrittenEditedAndDeleted() =
        runTest {
            val draft = ReviewDraft(isPositive = true, stars = mapOf(ReviewRatingTag.QUALITY to 4), text = " Good glaze ")
            val first = actions.publish(mug, draft)
            assertEquals(emptyList(), first.problems())
            assertEquals(mug, first.subject())
            assertEquals("Good glaze", first.content)
            assertEquals(0.9, assertNotNull(first.score()), 0.0001)

            val opened = ReviewDraft.of(first)
            assertEquals(mapOf(ReviewRatingTag.QUALITY to 4), opened.stars)
            val second = actions.publish(mug, opened.copy(isPositive = false).withStars(ReviewRatingTag.QUALITY, null), first)
            assertEquals(first.dTag(), second.dTag())
            assertTrue(second.createdAt > first.createdAt, "an edit in the same second still wins")
            assertEquals(0.0, second.score())

            actions.delete(second)
            assertEquals(listOf<Event>(second), publisher.deleted)
        }

    @Test
    fun aMerchantReviewNamesTheMerchant() =
        runTest {
            val review = actions.publish(ReviewSubject.Merchant(seller), ReviewDraft(isPositive = false))
            assertEquals(ReviewSubject.Merchant(seller), review.subject())
            assertEquals(emptyList(), review.problems())
        }

    @Test
    fun scoresTheFormDoesNotShowAreKept() =
        runTest {
            val review = signer.sign(ProductReviewEvent.build(mug.address, 1.0, "", mapOf("packaging" to 0.5, "quality" to 1.0)))
            val edited = actions.publish(mug, ReviewDraft.of(review), review)
            assertEquals(0.5, edited.ratings().first { it.category == "packaging" }.score)
        }

    @Test
    fun ownThingsAndNoThumbAreRefused() =
        runTest {
            val own = ReviewSubject.Merchant(signer.pubKey)
            assertEquals(ReviewProblem.OWN, actions.problemOf(own, ReviewDraft(isPositive = true)))
            assertEquals(ReviewProblem.NO_THUMB, actions.problemOf(mug, ReviewDraft()))
            assertFailsWith<IllegalArgumentException> { actions.publish(own, ReviewDraft(isPositive = true)) }
        }
}
