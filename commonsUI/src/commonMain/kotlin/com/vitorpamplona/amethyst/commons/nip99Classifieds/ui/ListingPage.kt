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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.navigation.routes.routeToMessage
import com.vitorpamplona.amethyst.commons.nip15Marketplace.ui.MarketFactLine
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ProductAction
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ProductState
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ProductViewModel
import com.vitorpamplona.amethyst.commons.nip99Classifieds.listingStatus
import com.vitorpamplona.amethyst.commons.nip99Classifieds.locationText
import com.vitorpamplona.amethyst.commons.nip99Classifieds.messageToSeller
import com.vitorpamplona.amethyst.commons.nip99Classifieds.normalized
import com.vitorpamplona.amethyst.commons.nip99Classifieds.shownImageMetas
import com.vitorpamplona.amethyst.commons.nip99Classifieds.summaryBesideDescription
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.browse.SameProductElsewhere
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.browse.SaveListingButton
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.checkout.LocalProductPage
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.checkout.ProductChoices
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.checkout.ProductMainButton
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.checkout.ShippingSummaryLine
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.checkout.buy
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.checkout.productActionHint
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.checkout.rememberProductPage
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.checkout.sellerGreeting
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.sell.OwnListingActions
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteEvent
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.market_continue_in_chat
import com.vitorpamplona.amethyst.commons.resources.market_continue_in_chat_hint
import com.vitorpamplona.amethyst.commons.resources.reply_here
import com.vitorpamplona.amethyst.commons.resources.send_the_seller_a_message
import com.vitorpamplona.amethyst.commons.richtext.MediaUrlImage
import com.vitorpamplona.amethyst.commons.ui.components.AutoNonlazyGrid
import com.vitorpamplona.amethyst.commons.ui.components.SpellCheckedTextField
import com.vitorpamplona.amethyst.commons.ui.layouts.LocalScreenLayout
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
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

/** [TextFieldValue.Saver] for a field nobody has typed in yet, which saves nothing. */
private val OptionalTextFieldSaver: Saver<TextFieldValue?, Any> =
    Saver(
        save = { value -> value?.let { with(TextFieldValue.Saver) { save(it) } } },
        restore = { TextFieldValue.Saver.restore(it) },
    )

/** A listing's pictures as the gallery opens them. */
fun ClassifiedsEvent.galleryImages(note: Note): ImmutableList<MediaUrlImage> =
    shownImageMetas()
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

/** How wide a listing's page may be: two columns of a phone's width each, and no more. */
val ListingPageMaxWidth = 1000.dp

private val TwoColumnsFrom = 700.dp

/**
 * The top of a listing's own page: its pictures, name, price, what to choose and the one thing to
 * do, how it ships, its facts and the box that writes to its seller. Wide enough, the pictures and
 * the facts stand beside the rest. The page draws the description under it.
 */
@Composable
fun ListingPageHeader(
    event: ClassifiedsEvent,
    note: Note,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val shared =
        LocalProductPage.current?.takeIf {
            it.state.value.listing
                .address() == event.address()
        }
    ListingPageHeader(shared ?: rememberProductPage(event, accountViewModel), note, accountViewModel, nav)
}

@Composable
fun ListingPageHeader(
    page: ProductViewModel,
    note: Note,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val state by page.state.collectAsStateWithLifecycle()
    // A phone has the button in the bar under the page.
    val hasButton = LocalScreenLayout.current.isLargeScreen || LocalProductPage.current == null

    BoxWithConstraints(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
        if (maxWidth >= TwoColumnsFrom) {
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Column(Modifier.weight(1f)) {
                    ListingGallery(state, note, accountViewModel)
                    ClassifiedsOpenMarketsDetails(state.shown, accountViewModel, nav)
                }
                Column(Modifier.weight(1f)) {
                    ListingOffer(state, page, note, hasButton, accountViewModel, nav)
                    ListingContact(state, note, hasButton, accountViewModel, nav)
                }
            }
        } else {
            Column {
                ListingGallery(state, note, accountViewModel)
                ListingOffer(state, page, note, hasButton, accountViewModel, nav, Modifier.padding(top = 10.dp))
                ClassifiedsOpenMarketsDetails(state.shown, accountViewModel, nav)
                ListingContact(state, note, hasButton, accountViewModel, nav)
            }
        }
    }
}

@Composable
private fun ListingGallery(
    state: ProductState,
    note: Note,
    accountViewModel: AccountViewModel,
) {
    // A variation without pictures of its own looks like its family.
    val images =
        remember(state.shown, state.family) {
            state.shown
                .galleryImages(note)
                .ifEmpty { state.family?.galleryImages(note) ?: persistentListOf() }
                .toImmutableList()
        }
    if (images.isEmpty()) {
        NoListingPhoto()
        return
    }
    AutoNonlazyGrid(images.size) {
        ZoomableContentView(
            content = images[it],
            images = images,
            roundedCorner = false,
            contentScale = ContentScale.Crop,
            accountViewModel = accountViewModel,
        )
    }
}

/** Name, price, choices and the main button. */
@Composable
private fun ListingOffer(
    state: ProductState,
    page: ProductViewModel,
    note: Note,
    hasButton: Boolean,
    accountViewModel: AccountViewModel,
    nav: INav,
    modifier: Modifier = Modifier,
) {
    val event = state.shown
    val title = remember(event, state.family) { listOfNotNull(event.title(), state.family?.title()).firstNotNullOfOrNull { it.trim().ifEmpty { null } } }
    val summary = remember(event) { event.summaryBesideDescription() }
    val status = remember(event) { event.listingStatus() }

    Column(modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            title?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f),
                )
            }
            status?.let { ListingStatusBadge(it) }
        }

        event.price()?.let { ListingPrice(it, Modifier.padding(top = 5.dp), MaterialTheme.typography.titleLarge, maxLines = 3) }

        ListingLocation(event, accountViewModel, Modifier.padding(top = 5.dp))
        state.shipping?.let { ShippingSummaryLine(it, Modifier.padding(top = 5.dp)) }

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

        if (state.action != ProductAction.Own) {
            ProductChoices(state, page::pick, page::setQuantity, page::retrySeller, Modifier.padding(top = 12.dp))
            // The bar under the page says why the seller has to be asked, or where the button leads.
            val hint = if (hasButton || state.action is ProductAction.ChooseVariant) productActionHint(state.action) else null
            hint?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            }
            // The box to the seller is the button when asking is all there is.
            if (hasButton && state.action !is ProductAction.Ask) {
                ProductMainButton(
                    state,
                    onBuy = nav::buy,
                    // The options are right above it.
                    onChoose = {},
                    onAsk = {},
                    canChoose = false,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                )
            }
        }
    }
}

/** The owner's actions, or the box a shopper asks in. */
@Composable
private fun ListingContact(
    state: ProductState,
    note: Note,
    hasButton: Boolean,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    if (accountViewModel.isLoggedUser(state.listing.pubKey)) {
        OwnListingActions(state.listing, accountViewModel, nav)
    }
    WriteToSeller(note, accountViewModel, nav, Modifier.padding(top = 15.dp), isMain = hasButton && state.action is ProductAction.Ask)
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
    /** Whether asking is the first thing to do here; beside a way to buy it steps back. */
    isMain: Boolean = true,
) {
    val seller = note.author ?: return
    if (accountViewModel.isLoggedUser(seller)) return

    val greeting = sellerGreeting(note, accountViewModel)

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
            val toChat = {
                val draft = messageToSeller(note, message.text)
                nav.nav { routeToMessage(seller, draftMessage = draft, accountViewModel = accountViewModel) }
            }
            val label: @Composable RowScope.() -> Unit = {
                Icon(symbol = MaterialSymbols.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringRes(Res.string.market_continue_in_chat))
            }
            if (isMain) {
                Button(onClick = toChat, enabled = message.text.isNotBlank(), content = label)
            } else {
                OutlinedButton(onClick = toChat, enabled = message.text.isNotBlank(), content = label)
            }
        }
    }
}
