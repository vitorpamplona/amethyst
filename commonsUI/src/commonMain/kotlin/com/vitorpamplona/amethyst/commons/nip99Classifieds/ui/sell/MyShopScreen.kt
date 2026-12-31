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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.sell

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.nip15Marketplace.ui.MarketBadge
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ListingStatus
import com.vitorpamplona.amethyst.commons.nip99Classifieds.listingStatus
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.MyShopViewModel
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ShopProduct
import com.vitorpamplona.amethyst.commons.nip99Classifieds.shippingCost
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.ListingStatusBadge
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.NewProductButton
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.shippingCostText
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.market_actions_for
import com.vitorpamplona.amethyst.commons.resources.market_collections
import com.vitorpamplona.amethyst.commons.resources.market_collections_help
import com.vitorpamplona.amethyst.commons.resources.market_loading_shop
import com.vitorpamplona.amethyst.commons.resources.market_my_shop
import com.vitorpamplona.amethyst.commons.resources.market_needs_fix
import com.vitorpamplona.amethyst.commons.resources.market_new_collection
import com.vitorpamplona.amethyst.commons.resources.market_new_shipping_option
import com.vitorpamplona.amethyst.commons.resources.market_no_products
import com.vitorpamplona.amethyst.commons.resources.market_open_messages
import com.vitorpamplona.amethyst.commons.resources.market_orders
import com.vitorpamplona.amethyst.commons.resources.market_orders_help
import com.vitorpamplona.amethyst.commons.resources.market_orders_in_messages
import com.vitorpamplona.amethyst.commons.resources.market_payment
import com.vitorpamplona.amethyst.commons.resources.market_payment_ecash
import com.vitorpamplona.amethyst.commons.resources.market_payment_ecash_help
import com.vitorpamplona.amethyst.commons.resources.market_payment_help
import com.vitorpamplona.amethyst.commons.resources.market_payment_lightning
import com.vitorpamplona.amethyst.commons.resources.market_payment_lightning_help
import com.vitorpamplona.amethyst.commons.resources.market_payment_manual
import com.vitorpamplona.amethyst.commons.resources.market_payment_manual_help
import com.vitorpamplona.amethyst.commons.resources.market_payment_needs_profile
import com.vitorpamplona.amethyst.commons.resources.market_product_count
import com.vitorpamplona.amethyst.commons.resources.market_products
import com.vitorpamplona.amethyst.commons.resources.market_shipping_options
import com.vitorpamplona.amethyst.commons.resources.market_shipping_options_help
import com.vitorpamplona.amethyst.commons.resources.market_shop_offline
import com.vitorpamplona.amethyst.commons.resources.market_stock_left
import com.vitorpamplona.amethyst.commons.resources.market_unnamed_product
import com.vitorpamplona.amethyst.commons.resources.market_variations
import com.vitorpamplona.amethyst.commons.resources.open_markets_collection
import com.vitorpamplona.amethyst.commons.resources.open_markets_unnamed_shipping_option
import com.vitorpamplona.amethyst.commons.resources.retry
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormControlRow
import com.vitorpamplona.amethyst.commons.ui.components.FormDivider
import com.vitorpamplona.amethyst.commons.ui.components.FormDividerIconIndent
import com.vitorpamplona.amethyst.commons.ui.components.FormRadioRow
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenColumn
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenPadding
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.metadata.tags.PaymentPreference

/** The user's own shop: what they sell and in what state, and what it is sold with. */
@Composable
fun MyShopScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val shop = rememberViewModel { MyShopViewModel(accountViewModel.account) }
    Scaffold(
        topBar = {
            TopBarWithBackButton(stringRes(Res.string.market_my_shop), nav)
        },
        floatingActionButton = { NewProductButton(nav) },
    ) { pad ->
        MyShopBody(shop, accountViewModel, nav, Modifier.padding(pad))
    }
}

@Composable
private fun MyShopBody(
    shop: MyShopViewModel,
    accountViewModel: AccountViewModel,
    nav: INav,
    modifier: Modifier,
) {
    val products by shop.products.collectAsStateWithLifecycle()
    val collections by shop.collections.collectAsStateWithLifecycle()
    val shipping by shop.shippingOptions.collectAsStateWithLifecycle()

    FormScreenColumn(modifier) {
        if (shop.isLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (shop.isOffline) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringRes(Res.string.market_shop_offline), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = shop::reload) { Text(stringRes(Res.string.retry)) }
            }
        }

        FormCard {
            ShopRow(
                icon = MaterialSymbols.MoveToInbox,
                title = stringRes(Res.string.market_orders),
                subtitle = stringRes(Res.string.market_orders_help),
                onClick = { nav.nav(Route.ShopOrders) },
            )
        }

        FormSection(Res.string.market_products) {
            if (products.isEmpty()) {
                Text(
                    stringRes(if (shop.isLoading) Res.string.market_loading_shop else Res.string.market_no_products),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                FormCard {
                    products.forEachIndexed { index, product ->
                        if (index > 0) FormDivider(FormDividerIconIndent)
                        ProductRow(product, accountViewModel, nav)
                    }
                }
            }
        }

        FormSection(Res.string.market_collections, Res.string.market_collections_help) {
            FormCard {
                collections.forEach { collection ->
                    ShopRow(
                        icon = MaterialSymbols.CollectionsBookmark,
                        title = collection.title().orEmpty().ifBlank { stringRes(Res.string.open_markets_collection) },
                        subtitle = collection.products().size.let { pluralStringRes(Res.plurals.market_product_count, it, it) },
                        onClick = { nav.nav(Route.EditProductCollection(collection.dTag())) },
                    )
                    FormDivider(FormDividerIconIndent)
                }
                ShopRow(MaterialSymbols.Add, stringRes(Res.string.market_new_collection), null) { nav.nav(Route.EditProductCollection()) }
            }
        }

        FormSection(Res.string.market_shipping_options, Res.string.market_shipping_options_help) {
            FormCard {
                shipping.forEach { option ->
                    ShopRow(
                        icon = MaterialSymbols.Public,
                        title = option.title().orEmpty().ifBlank { stringRes(Res.string.open_markets_unnamed_shipping_option) },
                        subtitle = shippingSummary(option),
                        onClick = { nav.nav(Route.EditShippingOption(option.dTag())) },
                    )
                    FormDivider(FormDividerIconIndent)
                }
                ShopRow(MaterialSymbols.Add, stringRes(Res.string.market_new_shipping_option), null) { nav.nav(Route.EditShippingOption()) }
            }
        }

        PaymentPreferenceSection(shop, accountViewModel)
        // Keeps the last row out from under the "new product" button.
        Spacer(Modifier.height(72.dp))
    }
}

@Composable
private fun ProductRow(
    product: ShopProduct,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val listing = product.listing
    var isMenuOpen by remember { mutableStateOf(false) }
    val name = listing.title().orEmpty().ifBlank { stringRes(Res.string.market_unnamed_product) }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = product.isPublished) { nav.nav(Route.Note(listing.address().toValue())) }
            .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MarketThumbnail(listing.images().firstOrNull(), 52.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val price = listing.price()?.let { shippingCost(it, null, null) }?.let { shippingCostText(it) }
            val variations =
                product.variations.size
                    .takeIf { it > 0 }
                    ?.let { pluralStringRes(Res.plurals.market_variations, it, it) }
            val stock = product.stock()?.let { stringRes(Res.string.market_stock_left, it.toString()) }
            Text(
                listOfNotNull(price, variations, stock).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        when {
            product.isInactive -> ListingStatusBadge(ListingStatus.INACTIVE)
            product.needsFix() -> MarketBadge(stringRes(Res.string.market_needs_fix), warning = true)
            else -> listing.listingStatus()?.let { ListingStatusBadge(it) }
        }
        IconButton(onClick = { isMenuOpen = true }) {
            Icon(MaterialSymbols.MoreVert, contentDescription = stringRes(Res.string.market_actions_for, name), modifier = Modifier.size(22.dp))
        }
    }
    if (isMenuOpen) ListingActionsDialog(listing, accountViewModel, nav) { isMenuOpen = false }
}

@Composable
private fun ShopRow(
    icon: MaterialSymbol,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
) {
    FormControlRow(
        title = title,
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
        subtitle = subtitle,
        icon = icon,
    ) {
        Icon(MaterialSymbols.ChevronRight, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** How the seller is paid: a tag of their profile that buyers' apps read at checkout. */
@Composable
private fun PaymentPreferenceSection(
    shop: MyShopViewModel,
    accountViewModel: AccountViewModel,
) {
    val current by shop.paymentPreference.collectAsStateWithLifecycle()
    FormSection(Res.string.market_payment, Res.string.market_payment_help) {
        if (current == null) {
            Text(stringRes(Res.string.market_payment_needs_profile), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            FormCard(Modifier.selectableGroup()) {
                PaymentPreference.entries.forEach { choice ->
                    val (title, help) =
                        when (choice) {
                            PaymentPreference.MANUAL -> Res.string.market_payment_manual to Res.string.market_payment_manual_help
                            PaymentPreference.LUD16 -> Res.string.market_payment_lightning to Res.string.market_payment_lightning_help
                            PaymentPreference.ECASH -> Res.string.market_payment_ecash to Res.string.market_payment_ecash_help
                        }
                    FormRadioRow(
                        title = stringRes(title),
                        subtitle = stringRes(help),
                        selected = current == choice,
                        onClick = {
                            accountViewModel.launchSigner {
                                if (!shop.setPaymentPreference(choice)) accountViewModel.toastManager.toast(Res.string.market_payment, Res.string.market_payment_needs_profile)
                            }
                        },
                    )
                }
            }
        }
    }
}

/** Where the orders of the user's shop go. */
@Composable
fun ShopOrdersScreen(nav: INav) {
    Scaffold(topBar = { TopBarWithBackButton(stringRes(Res.string.market_orders), nav) }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).padding(FormScreenPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringRes(Res.string.market_orders_in_messages), style = MaterialTheme.typography.bodyLarge)
            FilledTonalButton(onClick = { nav.nav(Route.Message) }) { Text(stringRes(Res.string.market_open_messages)) }
        }
    }
}
