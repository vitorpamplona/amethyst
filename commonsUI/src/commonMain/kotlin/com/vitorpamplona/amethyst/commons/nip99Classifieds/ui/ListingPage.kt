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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.navigation.routes.routeToMessage
import com.vitorpamplona.amethyst.commons.nip15Marketplace.ui.MarketFactLine
import com.vitorpamplona.amethyst.commons.nip99Classifieds.listingStatus
import com.vitorpamplona.amethyst.commons.nip99Classifieds.locationText
import com.vitorpamplona.amethyst.commons.nip99Classifieds.messageToSeller
import com.vitorpamplona.amethyst.commons.nip99Classifieds.normalized
import com.vitorpamplona.amethyst.commons.nip99Classifieds.summaryBesideDescription
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.browse.SameProductElsewhere
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.browse.SaveListingButton
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.sell.OwnListingActions
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteEvent
import com.vitorpamplona.amethyst.commons.relayClient.user.observeUserInfo
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.hi_seller_is_this_still_available
import com.vitorpamplona.amethyst.commons.resources.hi_there_is_this_still_available
import com.vitorpamplona.amethyst.commons.resources.market_continue_in_chat
import com.vitorpamplona.amethyst.commons.resources.market_continue_in_chat_hint
import com.vitorpamplona.amethyst.commons.resources.reply_here
import com.vitorpamplona.amethyst.commons.resources.send_the_seller_a_message
import com.vitorpamplona.amethyst.commons.richtext.MediaUrlImage
import com.vitorpamplona.amethyst.commons.ui.components.AutoNonlazyGrid
import com.vitorpamplona.amethyst.commons.ui.components.SpellCheckedTextField
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.LoadAddressableNote
import com.vitorpamplona.amethyst.commons.ui.note.platform.ZoomableContentView
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.EditFieldBorder
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

/** [TextFieldValue.Saver] for a field nobody has typed in yet, which saves nothing. */
private val OptionalTextFieldSaver: Saver<TextFieldValue?, Any> =
    Saver(
        save = { value -> value?.let { with(TextFieldValue.Saver) { save(it) } } },
        restore = { TextFieldValue.Saver.restore(it) },
    )

/** A listing's pictures as the gallery opens them. */
fun ClassifiedsEvent.galleryImages(note: Note): ImmutableList<MediaUrlImage> =
    imageMetas()
        .map {
            MediaUrlImage(
                url = it.url,
                description = it.alt,
                hash = it.hash,
                blurhash = it.blurhash,
                dim = it.dimension,
                uri = note.toNostrUri(),
                mimeType = it.mimeType,
                thumbhash = it.thumbhash,
            )
        }.toImmutableList()

/**
 * The top of a listing's own page: its pictures, name, price and facts, how it ships, and the box
 * that writes to its seller. The page draws the description under it.
 */
@Composable
fun ListingPageHeader(
    event: ClassifiedsEvent,
    note: Note,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val images = remember(event) { event.galleryImages(note) }
    val title = remember(event) { event.title()?.trim()?.ifEmpty { null } }
    val summary = remember(event) { event.summaryBesideDescription() }
    val price = remember(event) { event.price() }
    val status = remember(event) { event.listingStatus() }

    Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
        if (images.isNotEmpty()) {
            AutoNonlazyGrid(images.size) {
                ZoomableContentView(
                    content = images[it],
                    images = images,
                    roundedCorner = false,
                    contentScale = ContentScale.Crop,
                    accountViewModel = accountViewModel,
                )
            }
        } else {
            NoListingPhoto()
        }

        Row(
            modifier = Modifier.padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            title?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f),
                )
            }
            status?.let { ListingStatusBadge(it) }
        }

        price?.let { ListingPrice(it, Modifier.padding(top = 5.dp), MaterialTheme.typography.titleLarge, maxLines = 3) }

        ListingLocation(event, accountViewModel, Modifier.padding(top = 5.dp))

        SaveListingButton(note, accountViewModel, Modifier.padding(top = 5.dp))
        SameProductElsewhere(event, note, accountViewModel, nav)

        summary?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.grayText,
                modifier = Modifier.padding(top = 5.dp),
            )
        }

        ClassifiedsOpenMarketsDetails(event, accountViewModel, nav)

        if (accountViewModel.isLoggedUser(event.pubKey)) {
            OwnListingActions(event, accountViewModel, nav)
        }

        WriteToSeller(note, accountViewModel, nav, Modifier.padding(top = 15.dp))
    }
}

/**
 * Where a listing is. A listing may point at a collection to take its location: that is read from
 * the collection once it loads, and the address itself is never shown.
 */
@Composable
fun ListingLocation(
    event: ClassifiedsEvent,
    accountViewModel: AccountViewModel,
    modifier: Modifier = Modifier,
) {
    val text = remember(event) { event.locationText() }
    if (text != null) {
        MarketFactLine(MaterialSymbols.LocationOn, text, modifier = modifier)
        return
    }
    val source = remember(event) { event.locationCollection()?.normalized() } ?: return
    LoadAddressableNote(source) { collectionNote ->
        if (collectionNote == null) return@LoadAddressableNote
        val collection by observeNoteEvent<ProductCollectionEvent>(collectionNote, accountViewModel)
        val place = remember(collection) { collection?.locationText() }
        place?.let { MarketFactLine(MaterialSymbols.LocationOn, it, modifier = modifier) }
    }
}

/**
 * The box a shopper writes to the seller in. Its button carries the text, with the listing's link,
 * into the private chat with them, where it is sent; so it says that, and never "send". Nothing
 * on the reader's own listing.
 */
@Composable
fun WriteToSeller(
    note: Note,
    accountViewModel: AccountViewModel,
    nav: INav,
    modifier: Modifier = Modifier,
) {
    val seller = note.author ?: return
    if (accountViewModel.isLoggedUser(seller)) return

    val info by observeUserInfo(seller, accountViewModel)
    val name =
        info
            ?.info
            ?.bestName()
            ?.trim()
            ?.ifEmpty { null }
    val greeting =
        if (name != null) {
            stringRes(Res.string.hi_seller_is_this_still_available, name)
        } else {
            stringRes(Res.string.hi_there_is_this_still_available)
        }

    // Null until the shopper types, so the greeting picks up a name that loads after the page.
    var edited by rememberSaveable(note.idHex, stateSaver = OptionalTextFieldSaver) { mutableStateOf<TextFieldValue?>(null) }
    val message = edited ?: TextFieldValue(greeting)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringRes(Res.string.send_the_seller_a_message),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        SpellCheckedTextField(
            value = message,
            onValueChange = { edited = it },
            keyboardOptions = KeyboardOptions.Default.copy(capitalization = KeyboardCapitalization.Sentences),
            shape = EditFieldBorder,
            modifier = Modifier.fillMaxWidth(),
            placeholder = {
                Text(
                    text = stringRes(Res.string.reply_here),
                    color = MaterialTheme.colorScheme.placeholderText,
                )
            },
            textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Content),
            colors =
                TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringRes(Res.string.market_continue_in_chat_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.grayText,
                modifier = Modifier.weight(1f),
            )
            Button(
                enabled = message.text.isNotBlank(),
                onClick = {
                    val draft = messageToSeller(note, message.text)
                    nav.nav { routeToMessage(seller, draftMessage = draft, accountViewModel = accountViewModel) }
                },
            ) {
                Icon(symbol = MaterialSymbols.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringRes(Res.string.market_continue_in_chat))
            }
        }
    }
}
