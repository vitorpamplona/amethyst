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
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.nip99Classifieds.reviews.ReviewDraft
import com.vitorpamplona.amethyst.commons.nip99Classifieds.reviews.ReviewProblem
import com.vitorpamplona.amethyst.commons.nip99Classifieds.reviews.WriteReviewViewModel
import com.vitorpamplona.amethyst.commons.nip99Classifieds.reviews.parseReviewSubject
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.aspectName
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.sell.MarketDeleteDialog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.sell.MarketEditorScaffold
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteEvent
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.market_review_about_seller
import com.vitorpamplona.amethyst.commons.resources.market_review_bad_link
import com.vitorpamplona.amethyst.commons.resources.market_review_delete
import com.vitorpamplona.amethyst.commons.resources.market_review_delete_help
import com.vitorpamplona.amethyst.commons.resources.market_review_failed
import com.vitorpamplona.amethyst.commons.resources.market_review_own
import com.vitorpamplona.amethyst.commons.resources.market_review_public
import com.vitorpamplona.amethyst.commons.resources.market_review_star
import com.vitorpamplona.amethyst.commons.resources.market_review_stars
import com.vitorpamplona.amethyst.commons.resources.market_review_stars_help
import com.vitorpamplona.amethyst.commons.resources.market_review_text
import com.vitorpamplona.amethyst.commons.resources.market_review_text_hint
import com.vitorpamplona.amethyst.commons.resources.market_review_title
import com.vitorpamplona.amethyst.commons.resources.market_review_verdict
import com.vitorpamplona.amethyst.commons.resources.no
import com.vitorpamplona.amethyst.commons.resources.open_markets_review_of
import com.vitorpamplona.amethyst.commons.resources.yes
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.LoadAddressableNote
import com.vitorpamplona.amethyst.commons.ui.note.LoadUser
import com.vitorpamplona.amethyst.commons.ui.note.UsernameDisplay
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.review.ReviewSubject
import kotlinx.coroutines.launch

/** The review form for a product or a seller; the reader's own earlier review opens in it. */
@Composable
fun WriteReviewScreen(
    subject: String,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val parsed = remember(subject) { parseReviewSubject(subject) }
    if (parsed == null) {
        MarketEditorScaffold(Res.string.market_review_title, { false }, { false }, {}, nav) { Text(stringRes(Res.string.market_review_bad_link)) }
        return
    }
    val model = rememberViewModel(key = "write-review-" + parsed.toDTag()) { WriteReviewViewModel(accountViewModel.account, parsed) }
    val scope = rememberCoroutineScope()
    var failed by remember { mutableStateOf(false) }

    fun run(action: suspend () -> Throwable?) {
        failed = false
        scope.launch { if (action() == null) nav.popBack() else failed = true }
    }

    MarketEditorScaffold(
        title = Res.string.market_review_title,
        canSave = { model.problem == null && !model.isLoading && !model.isPublishing },
        isBusy = { model.isPublishing },
        onSave = { run(model::publish) },
        nav = nav,
    ) {
        ReviewedThing(parsed, accountViewModel)
        if (model.problem == ReviewProblem.OWN) {
            Text(stringRes(Res.string.market_review_own), style = MaterialTheme.typography.bodyLarge)
            return@MarketEditorScaffold
        }
        // An earlier review of the same thing is still looked for: publishing now would replace it unseen.
        if (model.isLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (failed) Text(stringRes(Res.string.market_review_failed), color = MaterialTheme.colorScheme.error)
        ReviewForm(model.draft, model::edit)
        if (model.previous != null) DeleteReview { run(model::delete) }
    }
}

@Composable
private fun DeleteReview(onDelete: () -> Unit) {
    var asks by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { asks = true }) { Text(stringRes(Res.string.market_review_delete), color = MaterialTheme.colorScheme.error) }
    if (asks) MarketDeleteDialog(stringRes(Res.string.market_review_delete), stringRes(Res.string.market_review_delete_help), onDelete) { asks = false }
}

@Composable
private fun ReviewedThing(
    subject: ReviewSubject,
    accountViewModel: AccountViewModel,
) {
    when (subject) {
        is ReviewSubject.Product -> {
            LoadAddressableNote(subject.address) { note ->
                if (note == null) return@LoadAddressableNote
                val listing by observeNoteEvent<ClassifiedsEvent>(note, accountViewModel)
                listing?.title()?.let { Text(stringRes(Res.string.open_markets_review_of, it.trim()), style = MaterialTheme.typography.titleMedium) }
            }
        }

        is ReviewSubject.Merchant -> {
            LoadUser(subject.pubKey) { seller ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringRes(Res.string.market_review_about_seller), style = MaterialTheme.typography.titleMedium)
                    seller?.let { UsernameDisplay(it, Modifier.weight(1f), accountViewModel = accountViewModel) }
                }
            }
        }
    }
}

@Composable
fun ReviewForm(
    draft: ReviewDraft,
    onEdit: ((ReviewDraft) -> ReviewDraft) -> Unit,
) {
    FormSection(Res.string.market_review_verdict) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Thumb(true, draft.isPositive == true) { onEdit { it.copy(isPositive = true) } }
            Thumb(false, draft.isPositive == false) { onEdit { it.copy(isPositive = false) } }
        }
    }
    FormSection(Res.string.market_review_stars, Res.string.market_review_stars_help) {
        Column {
            ReviewDraft.CATEGORIES.forEach { category ->
                StarPicker(aspectName(category), draft.stars[category]) { count -> onEdit { it.withStars(category, count) } }
            }
        }
    }
    LabeledField(Res.string.market_review_text, helper = stringRes(Res.string.market_review_public)) {
        FormTextField(
            value = draft.text,
            onValueChange = { typed -> onEdit { it.copy(text = typed) } },
            placeholder = stringRes(Res.string.market_review_text_hint),
            singleLine = false,
            minLines = 4,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
    }
}

@Composable
private fun Thumb(
    recommends: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(stringRes(if (recommends) Res.string.yes else Res.string.no)) },
        leadingIcon = {
            Icon(
                if (selected) MaterialSymbols.Check else MaterialSymbols.ThumbUp,
                contentDescription = null,
                // The bundled font carries thumb_up only; upside down it is the thumb down.
                modifier = Modifier.size(18.dp).then(if (recommends || selected) Modifier else Modifier.rotate(180f)),
            )
        },
    )
}

/** Five stars to tap; the one already chosen takes them away again. */
@Composable
private fun StarPicker(
    label: String,
    stars: Int?,
    onPick: (Int?) -> Unit,
) {
    // A name too long to stand beside the stars goes above them instead of breaking.
    FlowRow(itemVerticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.widthIn(min = 120.dp))
        Row {
            (1..ReviewDraft.MAX_STARS).forEach { count ->
                val isOn = stars != null && count <= stars
                IconButton(onClick = { onPick(if (stars == count) null else count) }, modifier = Modifier.size(48.dp).semantics { selected = stars == count }) {
                    Icon(
                        symbol = if (isOn) MaterialSymbols.Star else MaterialSymbols.StarBorder,
                        contentDescription = pluralStringRes(Res.plurals.market_review_star, count, label, count),
                        filled = isOn,
                        tint = if (isOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }
}
