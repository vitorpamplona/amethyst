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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.orders

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.MarketOrder
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.MyOrders
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderGroups
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.needsMe
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.market_browse_products
import com.vitorpamplona.amethyst.commons.resources.market_group_closed
import com.vitorpamplona.amethyst.commons.resources.market_group_in_progress
import com.vitorpamplona.amethyst.commons.resources.market_group_needs_you
import com.vitorpamplona.amethyst.commons.resources.market_load_older_orders
import com.vitorpamplona.amethyst.commons.resources.market_my_orders
import com.vitorpamplona.amethyst.commons.resources.market_my_orders_waiting
import com.vitorpamplona.amethyst.commons.resources.market_my_shop
import com.vitorpamplona.amethyst.commons.resources.market_no_older_orders
import com.vitorpamplona.amethyst.commons.resources.market_no_orders
import com.vitorpamplona.amethyst.commons.resources.market_no_orders_help
import com.vitorpamplona.amethyst.commons.resources.market_no_sales
import com.vitorpamplona.amethyst.commons.resources.market_no_sales_help
import com.vitorpamplona.amethyst.commons.resources.market_tab_buying
import com.vitorpamplona.amethyst.commons.resources.market_tab_selling
import com.vitorpamplona.amethyst.commons.resources.market_tab_with_count
import com.vitorpamplona.amethyst.commons.ui.components.EmptyState
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormCardShape
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenPadding
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.note.LoadUser
import com.vitorpamplona.amethyst.commons.ui.note.UsernameDisplay
import com.vitorpamplona.amethyst.commons.ui.note.timeAgoNoDot
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.Size22Modifier
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText
import com.vitorpamplona.amethyst.commons.util.formatGrouped
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import org.jetbrains.compose.resources.StringResource

/** Every order the user is part of, what needs them first. */
@Composable
fun MyOrdersScreen(
    openSelling: Boolean,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val orders by accountViewModel.myOrders.collectAsStateWithLifecycle()
    val hasListings by accountViewModel.sellsSomething.collectAsStateWithLifecycle()
    val history = accountViewModel.dataSources().account.giftWrapsHistory
    val isLoading by history.loadingMore.collectAsStateWithLifecycle()
    val status by history.status.collectAsStateWithLifecycle()

    MyOrdersContent(
        orders = orders,
        showSelling = openSelling || hasListings || !orders.selling.isEmpty,
        openSelling = openSelling,
        older = OlderOrders(isLoading, status.exhausted, history::advanceAll),
        accountViewModel = accountViewModel,
        nav = nav,
    )
}

/** The orders in messages that aren't on this device yet. */
@Immutable
class OlderOrders(
    val isLoading: Boolean,
    val isExhausted: Boolean,
    val load: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyOrdersContent(
    orders: MyOrders,
    showSelling: Boolean,
    openSelling: Boolean,
    older: OlderOrders,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    var isSelling by rememberSaveable { mutableStateOf(openSelling) }
    val selling = isSelling && showSelling
    Scaffold(
        topBar = {
            Column {
                TopBarWithBackButton(stringRes(Res.string.market_my_orders), nav)
                if (showSelling) {
                    PrimaryTabRow(selectedTabIndex = if (selling) 1 else 0, containerColor = MaterialTheme.colorScheme.background) {
                        OrdersTab(Res.string.market_tab_buying, orders.buying.needsMe.size, !selling) { isSelling = false }
                        OrdersTab(Res.string.market_tab_selling, orders.selling.needsMe.size, selling) { isSelling = true }
                    }
                }
            }
        },
    ) { pad ->
        val groups = if (selling) orders.selling else orders.buying
        if (groups.isEmpty) {
            NoOrders(selling, older, nav, Modifier.padding(pad))
        } else {
            OrderList(groups, older, accountViewModel, nav, Modifier.padding(pad))
        }
    }
}

@Composable
private fun OrdersTab(
    label: StringResource,
    count: Int,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    Tab(
        selected = isSelected,
        onClick = onClick,
        text = {
            val text = stringRes(label)
            Text(if (count > 0) stringRes(Res.string.market_tab_with_count, text, formatGrouped(count.toLong())) else text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
    )
}

@Composable
private fun NoOrders(
    isSelling: Boolean,
    older: OlderOrders,
    nav: INav,
    modifier: Modifier,
) {
    Column(modifier.fillMaxSize()) {
        EmptyState(
            title = stringRes(if (isSelling) Res.string.market_no_sales else Res.string.market_no_orders),
            description = stringRes(if (isSelling) Res.string.market_no_sales_help else Res.string.market_no_orders_help),
            onRefresh = { nav.nav(if (isSelling) Route.MyShop else Route.Products) },
            refreshLabel = stringRes(if (isSelling) Res.string.market_my_shop else Res.string.market_browse_products),
            modifier = Modifier.weight(1f),
        )
        LoadOlder(older)
    }
}

@Composable
private fun OrderList(
    groups: OrderGroups,
    older: OlderOrders,
    accountViewModel: AccountViewModel,
    nav: INav,
    modifier: Modifier,
) {
    val now = rememberOrderNow()
    LazyColumn(modifier.fillMaxSize(), contentPadding = FormScreenPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        group(Res.string.market_group_needs_you, groups.needsMe, now, accountViewModel, nav)
        group(Res.string.market_group_in_progress, groups.inProgress, now, accountViewModel, nav)
        group(Res.string.market_group_closed, groups.closed, now, accountViewModel, nav)
        item(key = "older") { LoadOlder(older) }
    }
}

private fun LazyListScope.group(
    title: StringResource,
    orders: List<MarketOrder>,
    now: Long,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    if (orders.isEmpty()) return
    item(key = title.key) {
        Text(
            stringRes(title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp, start = 4.dp).semantics { heading() },
        )
    }
    items(orders, key = { it.key.toValue() }) { order ->
        OrderRow(order, now, accountViewModel) { nav.nav(Route.MarketOrder(order.key.toValue())) }
    }
}

@Composable
private fun OrderRow(
    order: MarketOrder,
    now: Long,
    accountViewModel: AccountViewModel,
    onClick: () -> Unit,
) {
    val standing = remember(order, now) { OrderStanding.of(order, now) }
    FormCard(Modifier.clip(FormCardShape).clickable(role = Role.Button, onClick = onClick)) {
        Column(Modifier.padding(12.dp)) {
            OrderHeadline(order.items, order.key.merchant, accountViewModel, 64.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringRes(standing.title),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (standing.isMyTurn && standing.turn != null) {
                        Spacer(Modifier.width(8.dp))
                        TurnChip(stringRes(standing.turn), isMine = true)
                    }
                }
                LoadUser(order.counterpart) { user ->
                    val amount = (order.requestedSats ?: order.proposedSats)?.let { satsText(it) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (user != null) ProvideTextStyle(MaterialTheme.typography.bodySmall) { UsernameDisplay(user, Modifier.weight(1f, fill = false), fontWeight = FontWeight.Normal, textColor = MaterialTheme.colorScheme.onSurfaceVariant, accountViewModel = accountViewModel) }
                        Text(
                            listOfNotNull(amount, timeAgoNoDot(order.lastActivityAt)).joinToString(" · ", prefix = if (user != null) " · " else ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LoadOlder(older: OlderOrders) {
    Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
        when {
            older.isLoading -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            older.isExhausted -> Text(stringRes(Res.string.market_no_older_orders), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> TextButton(onClick = older.load) { Text(stringRes(Res.string.market_load_older_orders)) }
        }
    }
}

/** The way to the user's orders from the Marketplace, with how many wait for them. */
@Composable
fun MyOrdersButton(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val orders by accountViewModel.myOrders.collectAsStateWithLifecycle()
    val count = orders.needsMe
    val description = if (count > 0) pluralStringRes(Res.plurals.market_my_orders_waiting, count, formatGrouped(count.toLong())) else stringRes(Res.string.market_my_orders)
    IconButton(onClick = { nav.nav(Route.MyOrders) }) {
        BadgedBox(badge = { if (count > 0) Badge { Text(if (count > 99) "99+" else count.toString()) } }) {
            Icon(MaterialSymbols.MoveToInbox, contentDescription = description, modifier = Size22Modifier, tint = MaterialTheme.colorScheme.placeholderText)
        }
    }
}
