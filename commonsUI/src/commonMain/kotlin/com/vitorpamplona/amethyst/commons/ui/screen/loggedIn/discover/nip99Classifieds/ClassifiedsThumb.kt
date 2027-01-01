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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.discover.nip99Classifieds

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ListingStatus
import com.vitorpamplona.amethyst.commons.nip99Classifieds.listingStatus
import com.vitorpamplona.amethyst.commons.nip99Classifieds.shownImages
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.ListingPhoto
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.ListingPrice
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.ListingStatusBadge
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteAndMap
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.BaseUserPicture
import com.vitorpamplona.amethyst.commons.ui.note.UsernameDisplay
import com.vitorpamplona.amethyst.commons.ui.note.WatchAuthor
import com.vitorpamplona.amethyst.commons.ui.theme.SmallBorder
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.tags.PriceTag

@Immutable
data class ClassifiedsThumb(
    val image: String?,
    val title: String?,
    val price: PriceTag?,
    val status: ListingStatus? = null,
)

@Composable
fun RenderClassifiedsThumb(
    baseNote: Note,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    if (baseNote.event !is ClassifiedsEvent) return

    val card by observeNoteAndMap(baseNote, accountViewModel) {
        val noteEvent = it.event as? ClassifiedsEvent
        ClassifiedsThumb(
            image = noteEvent?.shownImages()?.firstOrNull(),
            title = noteEvent?.title()?.trim(),
            price = noteEvent?.price(),
            status = noteEvent?.listingStatus(),
        )
    }

    InnerRenderClassifiedsThumb(card, baseNote, accountViewModel)
}

@Preview
@Composable
fun RenderClassifiedsThumbPreview() {
    Surface(Modifier.width(180.dp)) {
        InnerRenderClassifiedsThumb(
            card =
                ClassifiedsThumb(
                    image = null,
                    title = "Like New",
                    price = PriceTag("800000", "SATS", null),
                    status = ListingStatus.PRE_ORDER,
                ),
            note = Note("hex"),
            mockAccountViewModel(),
        )
    }
}

/**
 * One product in the marketplace grid: its picture with its status on it, what it costs, what it
 * is, and who sells it, with the reader's trust score on their picture.
 */
@Composable
fun InnerRenderClassifiedsThumb(
    card: ClassifiedsThumb,
    note: Note,
    accountViewModel: AccountViewModel,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(SmallBorder)) {
            ListingPhoto(card.image, Modifier.fillMaxSize())
            card.status?.let {
                Box(Modifier.align(Alignment.TopStart).padding(6.dp)) { ListingStatusBadge(it) }
            }
        }

        card.price?.let { ListingPrice(it, Modifier.padding(top = 2.dp)) }

        card.title?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        WatchAuthor(note, accountViewModel) { seller ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(top = 2.dp),
            ) {
                BaseUserPicture(seller, SELLER_PICTURE, accountViewModel)
                ProvideTextStyle(MaterialTheme.typography.bodySmall) {
                    UsernameDisplay(
                        baseUser = seller,
                        weight = Modifier.weight(1f),
                        fontWeight = FontWeight.Normal,
                        textColor = MaterialTheme.colorScheme.grayText,
                        accountViewModel = accountViewModel,
                    )
                }
            }
        }
    }
}

private val SELLER_PICTURE = 24.dp
