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

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.nip15Marketplace.formatMarketPrice
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.CheckoutAction
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.CheckoutLine
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.CheckoutMissing
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.CheckoutState
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.CheckoutStep
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.CheckoutViewModel
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.DeliveryNeed
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ExchangeRate
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ExchangeRateLookup
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.LineProblem
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ListingVariants
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ProductAction
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShippingCharge
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShippingRefusal
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.UncheckedLimit
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.DeliveryDetails
import com.vitorpamplona.amethyst.commons.nip99Classifieds.shownImages
import com.vitorpamplona.amethyst.commons.nip99Classifieds.toShippingDuration
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.ListingPrice
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.listingPriceText
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.orders.pay.PayOrderDialog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.sell.CountryPickerDialog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.sell.MarketThumbnail
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.shippingDurationText
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.shippingServiceText
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteEvent
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.market_ask_no_price
import com.vitorpamplona.amethyst.commons.resources.market_checkout
import com.vitorpamplona.amethyst.commons.resources.market_checkout_address_optional
import com.vitorpamplona.amethyst.commons.resources.market_checkout_city
import com.vitorpamplona.amethyst.commons.resources.market_checkout_contact
import com.vitorpamplona.amethyst.commons.resources.market_checkout_contact_help
import com.vitorpamplona.amethyst.commons.resources.market_checkout_country
import com.vitorpamplona.amethyst.commons.resources.market_checkout_country_choose
import com.vitorpamplona.amethyst.commons.resources.market_checkout_courier_note
import com.vitorpamplona.amethyst.commons.resources.market_checkout_deliver_to
import com.vitorpamplona.amethyst.commons.resources.market_checkout_email
import com.vitorpamplona.amethyst.commons.resources.market_checkout_fix
import com.vitorpamplona.amethyst.commons.resources.market_checkout_go_back
import com.vitorpamplona.amethyst.commons.resources.market_checkout_items
import com.vitorpamplona.amethyst.commons.resources.market_checkout_line_not_for_sale
import com.vitorpamplona.amethyst.commons.resources.market_checkout_line_problem
import com.vitorpamplona.amethyst.commons.resources.market_checkout_name
import com.vitorpamplona.amethyst.commons.resources.market_checkout_no_relays
import com.vitorpamplona.amethyst.commons.resources.market_checkout_not_enough
import com.vitorpamplona.amethyst.commons.resources.market_checkout_not_found
import com.vitorpamplona.amethyst.commons.resources.market_checkout_not_shipped
import com.vitorpamplona.amethyst.commons.resources.market_checkout_not_shipped_there
import com.vitorpamplona.amethyst.commons.resources.market_checkout_note
import com.vitorpamplona.amethyst.commons.resources.market_checkout_nothing_paid
import com.vitorpamplona.amethyst.commons.resources.market_checkout_pay_now
import com.vitorpamplona.amethyst.commons.resources.market_checkout_phone
import com.vitorpamplona.amethyst.commons.resources.market_checkout_place
import com.vitorpamplona.amethyst.commons.resources.market_checkout_placed
import com.vitorpamplona.amethyst.commons.resources.market_checkout_placed_direct
import com.vitorpamplona.amethyst.commons.resources.market_checkout_placed_wait
import com.vitorpamplona.amethyst.commons.resources.market_checkout_postal
import com.vitorpamplona.amethyst.commons.resources.market_checkout_privacy
import com.vitorpamplona.amethyst.commons.resources.market_checkout_rate
import com.vitorpamplona.amethyst.commons.resources.market_checkout_rate_loading
import com.vitorpamplona.amethyst.commons.resources.market_checkout_rate_refresh
import com.vitorpamplona.amethyst.commons.resources.market_checkout_rate_unavailable
import com.vitorpamplona.amethyst.commons.resources.market_checkout_rate_unsupported
import com.vitorpamplona.amethyst.commons.resources.market_checkout_recurring
import com.vitorpamplona.amethyst.commons.resources.market_checkout_region
import com.vitorpamplona.amethyst.commons.resources.market_checkout_remember
import com.vitorpamplona.amethyst.commons.resources.market_checkout_remember_help
import com.vitorpamplona.amethyst.commons.resources.market_checkout_required
import com.vitorpamplona.amethyst.commons.resources.market_checkout_see_order
import com.vitorpamplona.amethyst.commons.resources.market_checkout_send_again
import com.vitorpamplona.amethyst.commons.resources.market_checkout_sending
import com.vitorpamplona.amethyst.commons.resources.market_checkout_shipping
import com.vitorpamplona.amethyst.commons.resources.market_checkout_shipping_by_seller
import com.vitorpamplona.amethyst.commons.resources.market_checkout_shipping_choose
import com.vitorpamplona.amethyst.commons.resources.market_checkout_shipping_loading
import com.vitorpamplona.amethyst.commons.resources.market_checkout_shipping_not_loaded
import com.vitorpamplona.amethyst.commons.resources.market_checkout_shipping_unchecked
import com.vitorpamplona.amethyst.commons.resources.market_checkout_street
import com.vitorpamplona.amethyst.commons.resources.market_checkout_street_more
import com.vitorpamplona.amethyst.commons.resources.market_checkout_subtotal
import com.vitorpamplona.amethyst.commons.resources.market_checkout_total
import com.vitorpamplona.amethyst.commons.resources.market_checkout_total_before_shipping
import com.vitorpamplona.amethyst.commons.resources.market_checkout_try_again
import com.vitorpamplona.amethyst.commons.resources.market_choose_options
import com.vitorpamplona.amethyst.commons.resources.market_notice_own_listing
import com.vitorpamplona.amethyst.commons.resources.market_shipping_cost_by_seller
import com.vitorpamplona.amethyst.commons.resources.market_shipping_not_loaded
import com.vitorpamplona.amethyst.commons.resources.marketplace_shipping_free
import com.vitorpamplona.amethyst.commons.resources.open_markets_unnamed_shipping_option
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormDivider
import com.vitorpamplona.amethyst.commons.ui.components.FormRadioRow
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.FormSwitchRow
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.note.rememberTimeOfDayFormatter
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppPlatform
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.util.countryDisplayName
import com.vitorpamplona.amethyst.commons.util.deviceCountry
import com.vitorpamplona.amethyst.commons.util.formatGrouped
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.utils.toPlainStringValue
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.StringResource

/** From here the summary stands beside the form instead of under it. */
private val TwoColumnsFrom = 760.dp
private val CheckoutMaxWidth = 1040.dp

/** Past this a listing that hasn't loaded is likely not coming. */
private const val GIVE_UP_AFTER_MS = 10_000L

/** Orders the listing [address] (a simple product, a variation, or a `variable` parent to choose from). */
@Composable
fun CheckoutScreen(
    address: Address,
    quantity: Long,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val note = remember(address) { accountViewModel.getOrCreateAddressableNote(address) }
    val listing by observeNoteEvent<ClassifiedsEvent>(note, accountViewModel)
    val product = listing
    if (product == null) {
        CheckoutNotLoaded(nav)
        return
    }
    val sellsDigitalGoods = LocalAppPlatform.current.sellsDigitalGoods
    val checkout: CheckoutViewModel =
        rememberViewModel(
            key = "Checkout" + address.toValue(),
            factory = CheckoutViewModel.Factory(accountViewModel.account, product, accountViewModel.exchangeRates, accountViewModel.host.lnurlTransport, quantity, sellsDigitalGoods),
        )
    LaunchedEffect(checkout, product) { checkout.follow(product) }
    val state by checkout.state.collectAsStateWithLifecycle()
    if (state.canChange) state.dependsOn.forEach { key(it) { FollowVersions(it, checkout, accountViewModel) } }
    CheckoutScreen(checkout, accountViewModel, nav)
}

/** Hands [checkout] what the seller publishes at [address] while the form is open. */
@Composable
private fun FollowVersions(
    address: Address,
    checkout: CheckoutViewModel,
    accountViewModel: AccountViewModel,
) {
    val note = remember(address) { accountViewModel.getOrCreateAddressableNote(address) }
    val event by observeNoteEvent<Event>(note, accountViewModel)
    LaunchedEffect(checkout, event) { event?.let(checkout::follow) }
}

@Composable
private fun CheckoutNotLoaded(nav: INav) {
    var hasGivenUp by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(GIVE_UP_AFTER_MS)
        hasGivenUp = true
    }
    Scaffold(topBar = { TopBarWithBackButton(stringRes(Res.string.market_checkout), nav) }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (hasGivenUp) {
                Text(stringRes(Res.string.market_checkout_not_found), textAlign = TextAlign.Center)
                OutlinedButton(onClick = { nav.popBack() }) { Text(stringRes(Res.string.market_checkout_go_back)) }
            } else {
                CircularProgressIndicator()
            }
        }
    }
}

@Composable
fun CheckoutScreen(
    checkout: CheckoutViewModel,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val state by checkout.state.collectAsStateWithLifecycle()
    // Errors wait for the first try: an empty form is not a mistake yet.
    var showsErrors by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(checkout) {
        val delivery = checkout.state.value.delivery
        // The country decides what shipping costs, and most buyers are at home.
        if (delivery == DeliveryDetails()) deviceCountry()?.let { checkout.setDelivery(delivery.copy(country = it)) }
    }

    val isPlaced = state.step == CheckoutStep.PLACED || state.step == CheckoutStep.PAYING || state.step == CheckoutStep.PAID_OR_NOT
    val place = {
        showsErrors = true
        checkout.submit(seen = state.quote)
    }

    Scaffold(topBar = { TopBarWithBackButton(stringRes(Res.string.market_checkout), nav) }) { pad ->
        Surface(Modifier.padding(pad).consumeWindowInsets(pad).imePaddingSafe()) {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                when {
                    isPlaced -> {
                        OrderPlaced(state, accountViewModel, nav)
                    }

                    maxWidth >= TwoColumnsFrom -> {
                        Row(
                            Modifier.widthIn(max = CheckoutMaxWidth).fillMaxSize().padding(horizontal = 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(32.dp),
                        ) {
                            CheckoutForm(state, checkout, showsErrors, accountViewModel, nav, Modifier.weight(3f))
                            Column(
                                Modifier.weight(2f).keyboardVerticalScroll(rememberScrollState()).padding(vertical = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                CheckoutLines(state, checkout)
                                FormCard { Column(Modifier.padding(16.dp)) { CheckoutTotals(state, checkout) } }
                                PlaceOrder(state, showsErrors, place)
                            }
                        }
                    }

                    else -> {
                        Column(Modifier.fillMaxSize()) {
                            CheckoutForm(state, checkout, showsErrors, accountViewModel, nav, Modifier.weight(1f)) {
                                CheckoutLines(state, checkout)
                            }
                            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    CheckoutTotals(state, checkout)
                                    PlaceOrder(state, showsErrors, place)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** What is ordered: the product, its variation when it still has to be chosen, and how many. */
@Composable
private fun CheckoutLines(
    state: CheckoutState,
    checkout: CheckoutViewModel,
) {
    val product = state.selected ?: state.listing
    val line = state.quote.lines.firstOrNull()
    FormSection(stringRes(Res.string.market_checkout_items)) {
        FormCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    MarketThumbnail(remember(product) { product.shownImages().ifEmpty { state.listing.shownImages() }.firstOrNull() }, 64.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(product.title().orEmpty(), style = MaterialTheme.typography.titleSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        variantLabel(product)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        product.price()?.let { ListingPrice(it) }
                    }
                }
                CheckoutVariants(state, checkout)
                if (state.selected != null) {
                    QuantityStepper(state.quantity, line?.stock?.takeIf { it > 0 }, checkout::setQuantity, enabled = state.canChange)
                }
                line?.problems?.firstOrNull()?.let { Text(lineProblemText(it, line), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                if (line?.recurrence != null) {
                    product.price()?.let { Text(stringRes(Res.string.market_checkout_recurring, listingPriceText(it)), style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
}

/** "M / Red", when the listing says what sets it apart from its siblings. */
@Composable
private fun variantLabel(product: ClassifiedsEvent): String? = remember(product) { if (product.parentProduct() == null) null else product.specs().joinToString(" · ") { "${it.key}: ${it.value}" }.ifEmpty { null } }

@Composable
private fun CheckoutVariants(
    state: CheckoutState,
    checkout: CheckoutViewModel,
) {
    if (state.variations.isEmpty() || !state.canChange) return
    val variants = remember(state.listing, state.variations) { ListingVariants(state.listing, state.variations) }
    var picks by remember(variants) { mutableStateOf(state.selected?.let { variants.picksOf(it) } ?: variants.initialPicks()) }
    LaunchedEffect(variants) { if (state.selected == null) checkout.selectVariation(variants.find(picks)) }
    VariantPicker(
        variants.choices(picks),
        onPick = { option, value ->
            picks = variants.pick(picks, option, value)
            checkout.selectVariation(variants.find(picks))
        },
    )
}

@Composable
private fun lineProblemText(
    problem: LineProblem,
    line: CheckoutLine,
): String =
    when (problem) {
        LineProblem.NOT_ENOUGH_STOCK -> stringRes(Res.string.market_checkout_not_enough, formatGrouped(line.stock ?: 0))
        LineProblem.NOT_FOR_SALE -> stringRes(Res.string.market_checkout_line_not_for_sale)
        LineProblem.CHOOSE_A_VARIATION -> stringRes(Res.string.market_choose_options)
        LineProblem.NO_PRICE -> stringRes(Res.string.market_ask_no_price)
        LineProblem.BAD_QUANTITY, LineProblem.ANOTHER_SELLER -> stringRes(Res.string.market_checkout_line_problem)
    }

@Composable
private fun CheckoutForm(
    state: CheckoutState,
    checkout: CheckoutViewModel,
    showsErrors: Boolean,
    accountViewModel: AccountViewModel,
    nav: INav,
    modifier: Modifier = Modifier,
    top: (@Composable () -> Unit)? = null,
) {
    val isEnabled = state.canChange
    Column(
        modifier.fillMaxWidth().keyboardVerticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        top?.invoke()
        CannotBuy(state)
        val seller = state.seller?.seller
        if (seller?.isLoaded == false) {
            SellerNotLoaded(checkout::reload)
        } else if (seller?.hasMessageRelays == false) {
            MarketNoteCard(stringRes(Res.string.market_checkout_no_relays), isWarning = true)
        }
        if (state.shipping.need != DeliveryNeed.NONE) ShippingChoices(state, checkout, showsErrors, isEnabled)
        if (state.showsAddress) AddressFields(state, checkout, showsErrors, isEnabled)
        ContactFields(state, checkout, isEnabled)
        FormSection {
            LabeledField(Res.string.market_checkout_note) {
                FormTextField(
                    value = state.note,
                    onValueChange = checkout::setNote,
                    singleLine = false,
                    minLines = 2,
                    maxLines = 6,
                    enabled = isEnabled,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
            }
        }
        FormCard {
            FormSwitchRow(
                title = stringRes(Res.string.market_checkout_remember),
                subtitle = stringRes(Res.string.market_checkout_remember_help),
                checked = state.rememberDelivery,
                enabled = isEnabled,
                onCheckedChange = checkout::setRememberDelivery,
            )
        }
        MarketNoteCard(stringRes(Res.string.market_checkout_privacy), icon = MaterialSymbols.Lock)
    }
}

/** Somebody opened the checkout of a product that isn't sold here. */
@Composable
private fun CannotBuy(state: CheckoutState) {
    val reason =
        when (val action = state.seller?.action) {
            null, CheckoutAction.Buy -> null
            CheckoutAction.Own -> stringRes(Res.string.market_notice_own_listing)
            is CheckoutAction.OpenApp -> productActionHint(ProductAction.OpenApp(action.app))
            is CheckoutAction.Ask -> productActionHint(ProductAction.Ask(action.reason))
        }
    reason?.let { MarketNoteCard(it, isWarning = true) }
}

@Composable
private fun ShippingChoices(
    state: CheckoutState,
    checkout: CheckoutViewModel,
    showsErrors: Boolean,
    isEnabled: Boolean,
) {
    val choices = state.shipping.choices
    FormSection(stringRes(Res.string.market_checkout_shipping)) {
        when {
            choices.isNotEmpty() -> {
                FormCard {
                    Column(Modifier.selectableGroup()) {
                        choices.forEachIndexed { index, choice ->
                            // Before a country is chosen there is nothing to check it against.
                            val isUnchecked = choice.unchecked.any { it != UncheckedLimit.COUNTRY || state.delivery.country.isNotBlank() }
                            if (index > 0) FormDivider()
                            FormRadioRow(
                                title = choice.title?.trim()?.ifEmpty { null } ?: stringRes(Res.string.open_markets_unnamed_shipping_option),
                                subtitle =
                                    listOfNotNull(
                                        shippingChargeText(choice.charge),
                                        shippingServiceText(choice.option.service()),
                                        choice.option
                                            .duration()
                                            ?.toShippingDuration()
                                            ?.let { shippingDurationText(it) },
                                        if (isUnchecked) stringRes(Res.string.market_checkout_shipping_unchecked) else null,
                                    ).joinToString(" · "),
                                selected = state.quote.shippingChoice?.address == choice.address,
                                enabled = isEnabled,
                                onClick = { checkout.selectShipping(choice.address) },
                            )
                        }
                    }
                }
                if (showsErrors && CheckoutMissing.SHIPPING_OPTION in state.missing) FieldError(stringRes(Res.string.market_checkout_shipping_choose))
            }

            state.isShippingPending -> {
                MarketBusyRow(stringRes(Res.string.market_checkout_shipping_loading))
            }

            state.quote.isShippingNotLoaded -> {
                MarketNoteCard(stringRes(Res.string.market_checkout_shipping_not_loaded), isWarning = true)
                TextButton(onClick = checkout::reload, enabled = isEnabled, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringRes(Res.string.market_checkout_try_again)) }
            }

            CheckoutMissing.DOES_NOT_SHIP_THERE in state.missing -> {
                val country = state.delivery.country
                val isThePlace = state.shipping.refused.any { it.reason == ShippingRefusal.COUNTRY || it.reason == ShippingRefusal.REGION }
                MarketNoteCard(
                    if (isThePlace && country.isNotBlank()) stringRes(Res.string.market_checkout_not_shipped_there, countryDisplayName(country)) else stringRes(Res.string.market_checkout_not_shipped),
                    isWarning = true,
                )
            }

            else -> {
                Text(stringRes(Res.string.market_checkout_shipping_by_seller), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** The shipping line of the totals while no way to send it is chosen. */
@Composable
private fun noShippingText(state: CheckoutState): String =
    when {
        state.quote.isShippingNotLoaded && !state.isShippingPending -> stringRes(Res.string.market_shipping_not_loaded)
        state.isShippingPending || state.shipping.choices.isNotEmpty() || CheckoutMissing.DOES_NOT_SHIP_THERE in state.missing -> "—"
        else -> stringRes(Res.string.market_shipping_cost_by_seller)
    }

/** "5 USD", "Free", "Cost set by the seller". */
@Composable
private fun shippingChargeText(charge: ShippingCharge): String =
    when (charge) {
        is ShippingCharge.SetBySeller -> {
            stringRes(Res.string.market_shipping_cost_by_seller)
        }

        is ShippingCharge.Known -> {
            if (charge.isFree) {
                stringRes(Res.string.marketplace_shipping_free)
            } else {
                charge.amounts
                    .filterNot { it.isZero }
                    .map { it.exactText() }
                    .joinToString(" + ")
            }
        }
    }

@Composable
private fun FieldError(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)

@Composable
private fun AddressFields(
    state: CheckoutState,
    checkout: CheckoutViewModel,
    showsErrors: Boolean,
    isEnabled: Boolean,
) {
    val delivery = state.delivery
    val isNeeded = state.shipping.need == DeliveryNeed.SHIPPED
    val marksEmpty = showsErrors && isNeeded
    val change = { details: DeliveryDetails -> checkout.setDelivery(details) }
    FormSection(
        stringRes(Res.string.market_checkout_deliver_to),
        subtitle = if (isNeeded) null else stringRes(Res.string.market_checkout_address_optional),
    ) {
        CountryField(delivery.country, marksEmpty && delivery.country.isBlank(), isEnabled) { change(delivery.copy(country = it)) }
        CheckoutField(Res.string.market_checkout_name, delivery.name, ContentType.PersonFullName, marksEmpty, isEnabled) { change(delivery.copy(name = it)) }
        CheckoutField(Res.string.market_checkout_street, delivery.line1, ContentType.AddressStreet, marksEmpty, isEnabled) { change(delivery.copy(line1 = it)) }
        CheckoutField(Res.string.market_checkout_street_more, delivery.line2, ContentType.AddressAuxiliaryDetails, false, isEnabled) { change(delivery.copy(line2 = it)) }
        CheckoutField(Res.string.market_checkout_city, delivery.city, ContentType.AddressLocality, marksEmpty, isEnabled) { change(delivery.copy(city = it)) }
        CheckoutField(Res.string.market_checkout_region, delivery.region, ContentType.AddressRegion, false, isEnabled) { change(delivery.copy(region = it)) }
        CheckoutField(Res.string.market_checkout_postal, delivery.postal, ContentType.PostalCode, false, isEnabled, KeyboardCapitalization.Characters) { change(delivery.copy(postal = it)) }
        CheckoutField(Res.string.market_checkout_courier_note, delivery.note, null, false, isEnabled, KeyboardCapitalization.Sentences) { change(delivery.copy(note = it)) }
    }
}

@Composable
private fun ContactFields(
    state: CheckoutState,
    checkout: CheckoutViewModel,
    isEnabled: Boolean,
) {
    val delivery = state.delivery
    FormSection(stringRes(Res.string.market_checkout_contact), subtitle = stringRes(Res.string.market_checkout_contact_help)) {
        CheckoutField(Res.string.market_checkout_email, delivery.email, ContentType.EmailAddress, false, isEnabled, KeyboardCapitalization.None, KeyboardType.Email) { checkout.setDelivery(delivery.copy(email = it)) }
        CheckoutField(Res.string.market_checkout_phone, delivery.phone, ContentType.PhoneNumber, false, isEnabled, KeyboardCapitalization.None, KeyboardType.Phone) { checkout.setDelivery(delivery.copy(phone = it)) }
    }
}

/** One line of the form. [isRequired] marks it when it is empty. */
@Composable
private fun CheckoutField(
    label: StringResource,
    value: String,
    fills: ContentType?,
    isRequired: Boolean,
    isEnabled: Boolean,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Words,
    keyboardType: KeyboardType = KeyboardType.Text,
    onChange: (String) -> Unit,
) {
    val isMissing = isRequired && value.isBlank()
    LabeledField(label, helper = if (isMissing) stringRes(Res.string.market_checkout_required) else null, isError = isMissing) {
        FormTextField(
            value = value,
            onValueChange = onChange,
            enabled = isEnabled,
            isError = isMissing,
            keyboardOptions = KeyboardOptions(capitalization = capitalization, keyboardType = keyboardType, imeAction = ImeAction.Next, autoCorrectEnabled = false),
            modifier = if (fills == null) Modifier else Modifier.semantics { contentType = fills },
        )
    }
}

@Composable
private fun CountryField(
    code: String,
    isMissing: Boolean,
    isEnabled: Boolean,
    onChange: (String) -> Unit,
) {
    var isPicking by remember { mutableStateOf(false) }
    LabeledField(Res.string.market_checkout_country, helper = if (isMissing) stringRes(Res.string.market_checkout_required) else null, isError = isMissing) {
        Surface(
            onClick = { isPicking = true },
            enabled = isEnabled,
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            // As the text fields of a locked form.
            contentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (isEnabled) 1f else 0.38f),
            border = if (isMissing) BorderStroke(1.dp, MaterialTheme.colorScheme.error) else null,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (code.isBlank()) stringRes(Res.string.market_checkout_country_choose) else remember(code) { countryDisplayName(code) },
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Icon(MaterialSymbols.ExpandMore, contentDescription = null, modifier = Modifier.size(20.dp))
            }
        }
    }
    if (isPicking) {
        CountryPickerDialog(
            selected = listOfNotNull(code.ifBlank { null }),
            onToggle = {
                onChange(it)
                isPicking = false
            },
            onDismiss = { isPicking = false },
            title = Res.string.market_checkout_country,
            isSingle = true,
        )
    }
}

/** Items, shipping and the total, exact, with the bitcoin price a total in another currency was made with. */
@Composable
private fun CheckoutTotals(
    state: CheckoutState,
    checkout: CheckoutViewModel,
) {
    val quote = state.quote
    val sats = quote.totalInSats
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        quote.lines
            .firstOrNull()
            ?.total
            ?.let { MarketTotalRow(stringRes(Res.string.market_checkout_subtotal), it.exactText()) }
        if (quote.shipping.need != DeliveryNeed.NONE) {
            MarketTotalRow(
                stringRes(Res.string.market_checkout_shipping),
                quote.shippingChoice?.let { shippingChargeText(it.charge) } ?: noShippingText(state),
            )
        }
        if (quote.lines.isEmpty()) return@Column
        MarketTotalRow(
            stringRes(if (quote.isBeforeShipping) Res.string.market_checkout_total_before_shipping else Res.string.market_checkout_total),
            sats?.let { satsText(it) } ?: quote.totals.map { it.exactText() }.joinToString(" + "),
            isMain = true,
        )
        quote.rates.values.forEach { RateRow(it, checkout::refreshRates) }
        quote.withoutRate.forEach { currency ->
            when (state.rates[currency]) {
                null, is ExchangeRateLookup.Found -> {
                    MarketBusyRow(stringRes(Res.string.market_checkout_rate_loading))
                }

                ExchangeRateLookup.Unsupported -> {
                    FieldError(stringRes(Res.string.market_checkout_rate_unsupported, currency))
                }

                ExchangeRateLookup.Unavailable -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { FieldError(stringRes(Res.string.market_checkout_rate_unavailable, currency)) }
                        TextButton(onClick = checkout::reload) { Text(stringRes(Res.string.market_checkout_try_again)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RateRow(
    rate: ExchangeRate,
    onRefresh: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringRes(Res.string.market_checkout_rate, formatMarketPrice(rate.pricePerBtc.toPlainStringValue(), rate.currency), rate.source, rememberTimeOfDayFormatter()(rate.time * 1000)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onRefresh, modifier = Modifier.size(48.dp)) {
            Icon(MaterialSymbols.Refresh, contentDescription = stringRes(Res.string.market_checkout_rate_refresh), modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun PlaceOrder(
    state: CheckoutState,
    showsErrors: Boolean,
    onPlace: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        state.notice?.let { MarketNoticeCard(it) }
        if (showsErrors && state.step == CheckoutStep.FILLING && state.missing.any { it != CheckoutMissing.RATE && it != CheckoutMissing.CANNOT_BE_BOUGHT_HERE }) {
            FieldError(stringRes(Res.string.market_checkout_fix))
        }
        val isSending = state.step != CheckoutStep.FILLING
        val canTry = !isSending && state.seller != null && !state.isShippingPending && CheckoutMissing.CANNOT_BE_BOUGHT_HERE !in state.missing && CheckoutMissing.RATE !in state.missing
        Button(onClick = onPlace, enabled = canTry, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            if (isSending) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text(
                stringRes(
                    when {
                        isSending -> Res.string.market_checkout_sending
                        state.order != null -> Res.string.market_checkout_send_again
                        else -> Res.string.market_checkout_place
                    },
                ),
            )
        }
        Text(
            stringRes(Res.string.market_checkout_nothing_paid),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** The order went out. What happens to the money next is the seller's choice, and said here. */
@Composable
private fun OrderPlaced(
    state: CheckoutState,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val key = state.order ?: return
    val direct = state.directPayment
    var isPaying by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier
            .widthIn(max = 480.dp)
            .fillMaxSize()
            .keyboardVerticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(MaterialSymbols.CheckCircle, contentDescription = null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Text(
            stringRes(Res.string.market_checkout_placed),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        Text(
            stringRes(if (direct == null) Res.string.market_checkout_placed_wait else Res.string.market_checkout_placed_direct),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
        )
        val seeOrder = { nav.nav(Route.MarketOrder(key.toValue())) }
        if (direct != null) {
            Button(onClick = { isPaying = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringRes(Res.string.market_checkout_pay_now)) }
            OutlinedButton(onClick = seeOrder, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringRes(Res.string.market_checkout_see_order)) }
        } else {
            Button(onClick = seeOrder, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringRes(Res.string.market_checkout_see_order)) }
        }
    }
    if (isPaying) PayOrderDialog(key, null, accountViewModel, nav, onDismiss = { isPaying = false }, direct = direct)
}
