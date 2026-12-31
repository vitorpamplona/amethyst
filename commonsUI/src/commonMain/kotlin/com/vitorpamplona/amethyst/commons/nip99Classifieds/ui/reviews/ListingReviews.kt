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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.reviews

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.nip99Classifieds.reviews.ListedReview
import com.vitorpamplona.amethyst.commons.nip99Classifieds.reviews.ReviewAverage
import com.vitorpamplona.amethyst.commons.nip99Classifieds.reviews.ReviewBoard
import com.vitorpamplona.amethyst.commons.nip99Classifieds.reviews.ReviewsViewModel
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.AspectBar
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.ReviewAspect
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.ThumbChip
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.market_review_count
import com.vitorpamplona.amethyst.commons.resources.market_review_earlier_version
import com.vitorpamplona.amethyst.commons.resources.market_reviews
import com.vitorpamplona.amethyst.commons.resources.market_reviews_edit
import com.vitorpamplona.amethyst.commons.resources.market_reviews_everyone
import com.vitorpamplona.amethyst.commons.resources.market_reviews_none
import com.vitorpamplona.amethyst.commons.resources.market_reviews_none_trusted
import com.vitorpamplona.amethyst.commons.resources.market_reviews_note
import com.vitorpamplona.amethyst.commons.resources.market_reviews_of_seller
import com.vitorpamplona.amethyst.commons.resources.market_reviews_offline
import com.vitorpamplona.amethyst.commons.resources.market_reviews_show_all
import com.vitorpamplona.amethyst.commons.resources.market_reviews_trusted
import com.vitorpamplona.amethyst.commons.resources.market_reviews_write
import com.vitorpamplona.amethyst.commons.resources.market_reviews_write_seller
import com.vitorpamplona.amethyst.commons.resources.retry
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.LoadUser
import com.vitorpamplona.amethyst.commons.ui.note.UserPicture
import com.vitorpamplona.amethyst.commons.ui.note.UsernameDisplay
import com.vitorpamplona.amethyst.commons.ui.note.elements.TimeAgo
import com.vitorpamplona.amethyst.commons.ui.note.types.PRODUCT_RATING_MARK
import com.vitorpamplona.amethyst.commons.ui.note.types.RatingStars
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.review.ReviewSubject

/** Reviews a product page lists before "Show all". */
private const val SHOWN_AT_FIRST = 3

/** The reviews of a listing and of its seller, at the end of the listing's page. */
@Composable
fun ListingReviews(
    event: ClassifiedsEvent,
    accountViewModel: AccountViewModel,
    nav: INav,
    modifier: Modifier = Modifier,
) {
    val subject = remember(event) { ReviewSubject.Product(event.address()) }
    val model = rememberViewModel(key = "reviews-" + subject.toDTag()) { ReviewsViewModel(accountViewModel.account, subject) }
    val board by model.board.collectAsStateWithLifecycle()
    val sellerBoard by model.merchantBoard.collectAsStateWithLifecycle()
    val canWrite = !model.isMine && accountViewModel.isWriteable()

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HorizontalDivider()
        if (model.isLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (model.isOffline) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringRes(Res.string.market_reviews_offline), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                TextButton(onClick = model::reload) { Text(stringRes(Res.string.retry)) }
            }
        }
        ReviewSection(
            title = stringRes(Res.string.market_reviews),
            write = stringRes(Res.string.market_reviews_write),
            board = board,
            isLoading = model.isLoading,
            onWrite = if (canWrite) ({ nav.nav(Route.WriteProductReview(subject.toDTag())) }) else null,
            accountViewModel = accountViewModel,
            nav = nav,
        )
        ReviewSection(
            title = stringRes(Res.string.market_reviews_of_seller),
            write = stringRes(Res.string.market_reviews_write_seller),
            board = sellerBoard,
            isLoading = model.isLoading,
            onWrite = if (canWrite) ({ nav.nav(Route.WriteProductReview(model.merchant.toDTag())) }) else null,
            accountViewModel = accountViewModel,
            nav = nav,
        )
        if (board.reviews.isNotEmpty() || sellerBoard.reviews.isNotEmpty()) {
            Text(stringRes(Res.string.market_reviews_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** One subject's averages and reviews. */
@Composable
fun ReviewSection(
    title: String,
    write: String,
    board: ReviewBoard,
    isLoading: Boolean,
    onWrite: (() -> Unit)?,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    var showsAll by remember { mutableStateOf(false) }
    val mine = remember(board) { board.reviews.any { accountViewModel.isLoggedUser(it.event.pubKey) && !it.isEarlierVersion } }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
        val everyone = board.everyone
        if (everyone != null) {
            val trusted = board.trusted
            if (trusted != null) {
                AverageRow(stringRes(Res.string.market_reviews_trusted), trusted)
            } else {
                Text(stringRes(Res.string.market_reviews_none_trusted), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            AverageRow(stringRes(Res.string.market_reviews_everyone), everyone)
        } else if (!isLoading && board.reviews.isEmpty()) {
            Text(stringRes(Res.string.market_reviews_none), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        val shown = if (showsAll) board.reviews else board.reviews.take(SHOWN_AT_FIRST)
        shown.forEach { ReviewRow(it, accountViewModel, nav) }
        if (board.reviews.size > shown.size) {
            TextButton(onClick = { showsAll = true }) { Text(pluralStringRes(Res.plurals.market_reviews_show_all, board.reviews.size, board.reviews.size)) }
        }
        onWrite?.let { OutlinedButton(onClick = it) { Text(if (mine) stringRes(Res.string.market_reviews_edit) else write) } }
    }
}

/** "People you trust ★★★★☆ 3 reviews". */
@Composable
private fun AverageRow(
    label: String,
    average: ReviewAverage,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        RatingStars(average.stars, PRODUCT_RATING_MARK)
        Text(
            pluralStringRes(Res.plurals.market_review_count, average.count, average.count),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ReviewRow(
    review: ListedReview,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val aspects =
        remember(review) {
            review.event
                .ratings()
                .filterNot { it.isThumb() }
                .map { ReviewAspect(it.category, it.score) }
        }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LoadUser(review.event.pubKey) { author ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (author != null) {
                    UserPicture(author, 32.dp, accountViewModel = accountViewModel, nav = nav)
                    UsernameDisplay(author, Modifier.weight(1f), accountViewModel = accountViewModel)
                }
                TimeAgo(review.event.createdAt)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ThumbChip(review.isPositive)
            RatingStars(review.score * 5, PRODUCT_RATING_MARK)
        }
        if (review.isEarlierVersion) {
            Text(stringRes(Res.string.market_review_earlier_version), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        aspects.forEach { AspectBar(it) }
        val text = review.event.content.trim()
        if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
