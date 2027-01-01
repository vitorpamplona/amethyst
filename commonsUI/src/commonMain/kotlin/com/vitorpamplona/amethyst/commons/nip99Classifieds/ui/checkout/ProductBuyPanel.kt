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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.checkout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.navigation.routes.routeToMessage
import com.vitorpamplona.amethyst.commons.nip15Marketplace.ui.MarketFactLine
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.AskReason
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.PlacedCheckouts
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ProductAction
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ProductState
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ProductViewModel
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShippingSummary
import com.vitorpamplona.amethyst.commons.nip99Classifieds.countriesSummary
import com.vitorpamplona.amethyst.commons.nip99Classifieds.listingStatus
import com.vitorpamplona.amethyst.commons.nip99Classifieds.messageToSeller
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.ListingPrice
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteEvent
import com.vitorpamplona.amethyst.commons.relayClient.user.observeUserInfo
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.hi_seller_is_this_still_available
import com.vitorpamplona.amethyst.commons.resources.hi_there_is_this_still_available
import com.vitorpamplona.amethyst.commons.resources.market_ask_digital
import com.vitorpamplona.amethyst.commons.resources.market_ask_no_orders
import com.vitorpamplona.amethyst.commons.resources.market_ask_no_price
import com.vitorpamplona.amethyst.commons.resources.market_ask_not_for_sale
import com.vitorpamplona.amethyst.commons.resources.market_ask_seller
import com.vitorpamplona.amethyst.commons.resources.market_buy
import com.vitorpamplona.amethyst.commons.resources.market_checkout_try_again
import com.vitorpamplona.amethyst.commons.resources.market_choices_loading
import com.vitorpamplona.amethyst.commons.resources.market_choose_first
import com.vitorpamplona.amethyst.commons.resources.market_choose_options
import com.vitorpamplona.amethyst.commons.resources.market_hi_seller_question
import com.vitorpamplona.amethyst.commons.resources.market_hi_there_question
import com.vitorpamplona.amethyst.commons.resources.market_open_in_app
import com.vitorpamplona.amethyst.commons.resources.market_open_in_app_hint
import com.vitorpamplona.amethyst.commons.resources.market_open_in_app_unnamed
import com.vitorpamplona.amethyst.commons.resources.market_pickup_only
import com.vitorpamplona.amethyst.commons.resources.market_pickup_only_at
import com.vitorpamplona.amethyst.commons.resources.market_seller_loading
import com.vitorpamplona.amethyst.commons.resources.market_seller_not_loaded
import com.vitorpamplona.amethyst.commons.resources.market_ships_from
import com.vitorpamplona.amethyst.commons.resources.market_ships_to
import com.vitorpamplona.amethyst.commons.resources.market_ships_to_from
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionDialog
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppPlatform
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.util.countryDisplayName
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent

/** The product page being shown, shared by its header and the bar under it. */
val LocalProductPage = compositionLocalOf<ProductViewModel?> { null }

/** The page of the listing [noteId] names, once it has loaded; null for any other kind of thread. */
@Composable
fun rememberProductPage(
    noteId: String,
    accountViewModel: AccountViewModel,
): ProductViewModel? {
    val address = remember(noteId) { listingAddress(noteId) } ?: return null
    val note = remember(address) { accountViewModel.getOrCreateAddressableNote(address) }
    val listing by observeNoteEvent<ClassifiedsEvent>(note, accountViewModel)
    return rememberProductPage(listing ?: return null, accountViewModel)
}

@Composable
fun rememberProductPage(
    listing: ClassifiedsEvent,
    accountViewModel: AccountViewModel,
): ProductViewModel {
    val sellsDigitalGoods = LocalAppPlatform.current.sellsDigitalGoods
    val page: ProductViewModel =
        rememberViewModel(
            key = "ProductPage" + listing.address().toValue(),
            factory = ProductViewModel.Factory(accountViewModel.account, listing, sellsDigitalGoods),
        )
    LaunchedEffect(page, listing) { page.show(listing) }
    return page
}

/** The listing a thread's id names, or null when the thread is about something else. */
fun listingAddress(noteId: String): Address? = Address.parse(noteId)?.takeIf { it.kind == ClassifiedsEvent.KIND }

/** What the shopper chooses before buying, and why they can't when they can't. */
@Composable
fun ProductChoices(
    state: ProductState,
    onPick: (option: String?, value: String) -> Unit,
    onQuantity: (Long) -> Unit,
    onRetrySeller: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (state.choices.isNotEmpty()) {
            VariantPicker(state.choices, onPick)
        } else if (state.isLoadingVariants) {
            MarketBusyRow(stringRes(Res.string.market_choices_loading))
        }
        if (state.action is ProductAction.Buy && state.maxQuantity != 1L) {
            QuantityStepper(state.quantity, state.maxQuantity, onQuantity)
        }
        val ended = ProductAction.Ask(AskReason.NOT_FOR_SALE)
        if (state.seller?.isLoaded == false && state.action != ProductAction.Own && state.action != ended) SellerNotLoaded(onRetrySeller)
    }
}

/** What the page offers may not be how this seller sells: their profile didn't come. */
@Composable
fun SellerNotLoaded(onRetry: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringRes(Res.string.market_seller_not_loaded),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringRes(Res.string.market_checkout_try_again)) }
    }
}

/** The sentence that goes with [ProductMainButton]; null when the button says it all. */
@Composable
fun productActionHint(action: ProductAction): String? =
    when (action) {
        ProductAction.Loading, ProductAction.Own, is ProductAction.Buy -> {
            null
        }

        is ProductAction.ChooseVariant -> {
            if (action.missing.isEmpty()) null else stringRes(Res.string.market_choose_first, action.missing.map { variantName(it) }.joinToString(", "))
        }

        is ProductAction.OpenApp -> {
            stringRes(Res.string.market_open_in_app_hint, action.app.host)
        }

        is ProductAction.Ask -> {
            when (action.reason) {
                AskReason.NO_PRICE -> stringRes(Res.string.market_ask_no_price)

                AskReason.NOT_FOR_SALE -> stringRes(Res.string.market_ask_not_for_sale)

                AskReason.DOES_NOT_TAKE_ORDERS -> stringRes(Res.string.market_ask_no_orders)

                AskReason.NO_DIGITAL_SALES_HERE -> stringRes(Res.string.market_ask_digital)

                // SellerNotLoaded says it, with the way to try again.
                AskReason.SELLER_NOT_LOADED -> null
            }
        }
    }

/** The one main button of a product. Nothing on the user's own listing. */
@Composable
fun ProductMainButton(
    state: ProductState,
    onBuy: (ClassifiedsEvent, Long) -> Unit,
    onChoose: () -> Unit,
    onAsk: () -> Unit,
    modifier: Modifier = Modifier,
    /** False where the options are already in front of the shopper: then it only waits for them. */
    canChoose: Boolean = true,
) {
    val uriHandler = LocalUriHandler.current
    val height = modifier.heightIn(min = 48.dp)
    when (val action = state.action) {
        ProductAction.Own -> {}

        ProductAction.Loading -> {
            Button(onClick = {}, enabled = false, modifier = height) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(stringRes(Res.string.market_seller_loading))
            }
        }

        is ProductAction.Buy -> {
            Button(onClick = { onBuy(action.product, state.quantity) }, modifier = height) { Text(stringRes(Res.string.market_buy)) }
        }

        is ProductAction.ChooseVariant -> {
            Button(onClick = onChoose, enabled = canChoose, modifier = height) { Text(stringRes(Res.string.market_choose_options)) }
        }

        is ProductAction.OpenApp -> {
            Button(onClick = { uriHandler.openUri(action.app.url) }, modifier = height) {
                Icon(MaterialSymbols.AutoMirrored.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(action.app.name?.let { stringRes(Res.string.market_open_in_app, it) } ?: stringRes(Res.string.market_open_in_app_unnamed), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        is ProductAction.Ask -> {
            Button(onClick = onAsk, modifier = height) {
                Icon(MaterialSymbols.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringRes(Res.string.market_ask_seller))
            }
        }
    }
}

fun INav.buy(
    product: ClassifiedsEvent,
    quantity: Long,
) = nav(Route.Checkout(product.address().toValue(), quantity, PlacedCheckouts.of(product.address())))

/**
 * The main button of a product page on a phone, always within reach: price, ask, buy. With options
 * still to choose it opens them over the page.
 */
@Composable
fun ProductBottomBar(
    page: ProductViewModel,
    note: Note,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val state by page.state.collectAsStateWithLifecycle()
    if (state.action == ProductAction.Own) return
    var isChoosing by remember { mutableStateOf(false) }
    val greeting = sellerGreeting(note, accountViewModel)

    fun ask() {
        val seller = note.author ?: return
        nav.nav { routeToMessage(seller, draftMessage = messageToSeller(note, greeting), accountViewModel = accountViewModel) }
    }

    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(
            Modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (state.action !is ProductAction.ChooseVariant) {
                productActionHint(state.action)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.shown.price()?.let { ListingPrice(it, Modifier.weight(1f), MaterialTheme.typography.titleMedium, maxLines = 2) }
                if (state.action !is ProductAction.Ask) {
                    IconButton(onClick = ::ask, modifier = Modifier.size(48.dp)) {
                        Icon(MaterialSymbols.Chat, contentDescription = stringRes(Res.string.market_ask_seller), modifier = Modifier.size(24.dp))
                    }
                }
                ProductMainButton(state, onBuy = nav::buy, onChoose = { isChoosing = true }, onAsk = ::ask, modifier = Modifier.widthIn(max = 220.dp))
            }
        }
    }

    if (isChoosing) {
        M3ActionDialog(title = stringRes(Res.string.market_choose_options), onDismiss = { isChoosing = false }) {
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                state.shown.price()?.let { ListingPrice(it, style = MaterialTheme.typography.titleMedium) }
                ProductChoices(state, page::pick, page::setQuantity, page::retrySeller)
                productActionHint(state.action)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (state.action !is ProductAction.ChooseVariant) {
                    ProductMainButton(
                        state,
                        onBuy = { product, quantity ->
                            isChoosing = false
                            nav.buy(product, quantity)
                        },
                        onChoose = {},
                        onAsk = {
                            isChoosing = false
                            ask()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/** What the box to the seller starts with. A product that is gone is not asked after. */
@Composable
fun sellerGreeting(
    note: Note,
    accountViewModel: AccountViewModel,
): String {
    val seller = note.author ?: return ""
    val info by observeUserInfo(seller, accountViewModel)
    val name =
        info
            ?.info
            ?.bestName()
            ?.trim()
            ?.ifEmpty { null }
    val isGone = (note.event as? ClassifiedsEvent)?.listingStatus()?.gone == true
    return when {
        isGone && name != null -> stringRes(Res.string.market_hi_seller_question, name)
        isGone -> stringRes(Res.string.market_hi_there_question)
        name != null -> stringRes(Res.string.hi_seller_is_this_still_available, name)
        else -> stringRes(Res.string.hi_there_is_this_still_available)
    }
}

/** "Ships to Spain, Portugal +3, from Lisbon". */
@Composable
fun ShippingSummaryLine(
    summary: ShippingSummary,
    modifier: Modifier = Modifier,
) {
    val places = remember(summary) { countriesSummary(summary.countries.map { countryDisplayName(it) }) }
    val from = summary.from
    val text =
        when {
            summary.isPickupOnly && from != null -> stringRes(Res.string.market_pickup_only_at, from)
            summary.isPickupOnly -> stringRes(Res.string.market_pickup_only)
            places != null && from != null -> stringRes(Res.string.market_ships_to_from, places, from)
            places != null -> stringRes(Res.string.market_ships_to, places)
            from != null -> stringRes(Res.string.market_ships_from, from)
            else -> return
        }
    MarketFactLine(MaterialSymbols.Public, text, modifier = modifier)
}
