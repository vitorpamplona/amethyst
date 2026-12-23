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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.wallet

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.brand.PaymentBrandIcons
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.payments.PaymentOrder
import com.vitorpamplona.amethyst.commons.model.payments.PaymentRoute
import com.vitorpamplona.amethyst.commons.model.payments.PaymentRouteEntry
import com.vitorpamplona.amethyst.commons.model.payments.PaymentSource
import com.vitorpamplona.amethyst.commons.relays.ui.RelayDragState
import com.vitorpamplona.amethyst.commons.relays.ui.draggableRelayItem
import com.vitorpamplona.amethyst.commons.relays.ui.relayDragHandle
import com.vitorpamplona.amethyst.commons.relays.ui.rememberRelayDragState
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.back
import com.vitorpamplona.amethyst.commons.resources.pay_order_app_desc
import com.vitorpamplona.amethyst.commons.resources.pay_order_app_desc_none
import com.vitorpamplona.amethyst.commons.resources.pay_order_app_title
import com.vitorpamplona.amethyst.commons.resources.pay_order_app_title_named
import com.vitorpamplona.amethyst.commons.resources.pay_order_empty
import com.vitorpamplona.amethyst.commons.resources.pay_order_explainer
import com.vitorpamplona.amethyst.commons.resources.pay_order_move_down
import com.vitorpamplona.amethyst.commons.resources.pay_order_move_up
import com.vitorpamplona.amethyst.commons.resources.pay_order_onchain_note
import com.vitorpamplona.amethyst.commons.resources.pay_order_route_clink_desc
import com.vitorpamplona.amethyst.commons.resources.pay_order_route_melt
import com.vitorpamplona.amethyst.commons.resources.pay_order_route_melt_desc
import com.vitorpamplona.amethyst.commons.resources.pay_order_route_nutzap
import com.vitorpamplona.amethyst.commons.resources.pay_order_route_nutzap_desc
import com.vitorpamplona.amethyst.commons.resources.pay_order_route_nwc_desc
import com.vitorpamplona.amethyst.commons.resources.pay_order_summary_app
import com.vitorpamplona.amethyst.commons.resources.pay_order_summary_app_named
import com.vitorpamplona.amethyst.commons.resources.pay_order_summary_first
import com.vitorpamplona.amethyst.commons.resources.pay_order_summary_nothing
import com.vitorpamplona.amethyst.commons.resources.pay_order_summary_then
import com.vitorpamplona.amethyst.commons.resources.pay_order_use
import com.vitorpamplona.amethyst.commons.resources.wallet_how_amethyst_pays
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.CardSurfaces
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.ui.wallet.WalletAppInfo
import com.vitorpamplona.amethyst.commons.ui.wallet.rememberLightningWalletApp
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/**
 * The payment order: every way Amethyst can pay on its own, ranked. There is no default
 * wallet to pick. A payment takes the first route that can pay it (a nutzap only reaches a
 * recipient who accepts ecash at a mint the wallet holds), and when a Lightning payer refuses
 * before any money moved the next one pays the same invoice. A wallet app on the device comes
 * last, when the user allows it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaymentOrderScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val settings = accountViewModel.account.settings
    val routesFlow = remember(settings) { settings.paymentRoutesFlow() }
    val routes by routesFlow.collectAsState(settings.paymentRoutes())
    val fallbackFlow = remember(settings) { settings.walletAppFallbackFlow() }
    val walletAppFallback by fallbackFlow.collectAsState(settings.walletAppFallback())
    val walletApp = rememberLightningWalletApp()

    // Dragging reorders this working copy; the order is stored once, when the drag ends, as
    // the relay and media server lists do.
    var draft by remember { mutableStateOf(routes) }
    val dragState =
        rememberRelayDragState(
            onMove = { from, to -> draft = draft.toMutableList().apply { add(to, removeAt(from)) } },
            itemCount = { draft.size },
        )
    LaunchedEffect(routes) {
        if (!dragState.isDragging) draft = routes
    }
    LaunchedEffect(dragState.isDragging) {
        if (!dragState.isDragging && draft != routes) settings.updatePaymentOrder(draft)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringRes(Res.string.wallet_how_amethyst_pays)) },
                navigationIcon = {
                    if (nav.canPop()) {
                        IconButton(onClick = { nav.popBack() }) {
                            Icon(
                                symbol = MaterialSymbols.AutoMirrored.ArrowBack,
                                contentDescription = stringRes(Res.string.back),
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        val listState = rememberLazyListState()
        LazyColumn(
            state = listState,
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            userScrollEnabled = !dragState.isDragging,
        ) {
            item(key = "explainer") {
                Text(
                    text = stringRes(Res.string.pay_order_explainer),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
                )
            }

            if (draft.isEmpty()) {
                item(key = "empty") {
                    Text(
                        text = stringRes(Res.string.pay_order_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
            }

            itemsIndexed(draft, key = { _, entry -> entry.route.id }) { index, entry ->
                PaymentRouteRow(
                    index = index,
                    dragState = dragState,
                    // The place it is tried in: a route that is off is skipped, so it has none.
                    rank = if (entry.enabled) draft.take(index).count { it.enabled } + 1 else null,
                    entry = entry,
                    canMoveUp = index > 0,
                    canMoveDown = index < draft.lastIndex,
                    onMove = { by -> settings.updatePaymentOrder(PaymentOrder.move(draft, entry.route.id, by)) },
                    onEnabledChange = { enabled ->
                        settings.updatePaymentOrder(draft.map { if (it.route.id == entry.route.id) it.copy(enabled = enabled) else it })
                    },
                )
            }

            item(key = "walletApp") {
                WalletAppFallbackRow(
                    app = walletApp,
                    enabled = walletAppFallback,
                    onEnabledChange = { settings.changeWalletAppFallback(it) },
                )
            }

            item(key = "onchain") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 24.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        symbol = MaterialSymbols.CurrencyBitcoin,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringRes(Res.string.pay_order_onchain_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun PaymentRouteRow(
    index: Int,
    dragState: RelayDragState,
    rank: Int?,
    entry: PaymentRouteEntry,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMove: (Int) -> Unit,
    onEnabledChange: (Boolean) -> Unit,
) {
    val name = entry.route.displayName()
    val useDescription = stringRes(Res.string.pay_order_use, name)
    val moveUpLabel = stringRes(Res.string.pay_order_move_up, name)
    val moveDownLabel = stringRes(Res.string.pay_order_move_down, name)
    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .draggableRelayItem(index, dragState)
                .semantics {
                    // Screen readers reorder through these actions; the handle is for touch and mouse.
                    customActions =
                        buildList {
                            if (canMoveUp) {
                                add(
                                    CustomAccessibilityAction(moveUpLabel) {
                                        onMove(-1)
                                        true
                                    },
                                )
                            }
                            if (canMoveDown) {
                                add(
                                    CustomAccessibilityAction(moveDownLabel) {
                                        onMove(1)
                                        true
                                    },
                                )
                            }
                        }
                },
        shape = RoundedCornerShape(16.dp),
        border = CardSurfaces.border,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                symbol = MaterialSymbols.DragIndicator,
                contentDescription = null,
                modifier = Modifier.size(22.dp).relayDragHandle(index, dragState),
                tint = MaterialTheme.colorScheme.grayText,
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = rank?.toString() ?: "",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (entry.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(20.dp),
            )
            Icon(
                imageVector = entry.route.brandIcon(),
                contentDescription = null,
                tint = Color.Unspecified,
                modifier = Modifier.size(28.dp).alpha(if (entry.enabled) 1f else 0.5f),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = entry.route.description(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Switch(
                checked = entry.enabled,
                onCheckedChange = onEnabledChange,
                modifier = Modifier.semantics { contentDescription = useDescription },
            )
        }
    }
}

@Composable
private fun WalletAppFallbackRow(
    app: WalletAppInfo?,
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
) {
    val title =
        app?.label?.let { stringRes(Res.string.pay_order_app_title_named, it) }
            ?: stringRes(Res.string.pay_order_app_title)
    val description =
        if (app?.installed == false) {
            stringRes(Res.string.pay_order_app_desc_none)
        } else {
            stringRes(Res.string.pay_order_app_desc)
        }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        border = CardSurfaces.border,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(modifier = Modifier.width(20.dp))
            val icon = app?.icon
            if (icon != null) {
                Image(
                    bitmap = icon,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp).clip(CircleShape),
                )
            } else {
                Icon(
                    symbol = MaterialSymbols.AutoMirrored.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = onEnabledChange,
                modifier = Modifier.semantics { contentDescription = title },
            )
        }
    }
}

/**
 * The Wallet tab's way into [PaymentOrderScreen]: names who pays first, and second, so the
 * order shows without opening it.
 */
@Composable
fun PaymentOrderSummaryRow(
    accountViewModel: AccountViewModel,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val settings = accountViewModel.account.settings
    val routesFlow = remember(settings) { settings.paymentRoutesFlow() }
    val routes by routesFlow.collectAsState(settings.paymentRoutes())
    val fallbackFlow = remember(settings) { settings.walletAppFallbackFlow() }
    val walletAppFallback by fallbackFlow.collectAsState(settings.walletAppFallback())
    val walletApp = if (walletAppFallback) rememberLightningWalletApp() else null

    val on = routes.filter { it.enabled }
    val summary =
        when {
            on.size >= 2 -> stringRes(Res.string.pay_order_summary_then, on[0].route.displayName(), on[1].route.displayName())
            on.size == 1 -> stringRes(Res.string.pay_order_summary_first, on[0].route.displayName())
            walletAppFallback && walletApp?.installed == false -> stringRes(Res.string.pay_order_summary_nothing)
            walletAppFallback && walletApp?.label != null -> stringRes(Res.string.pay_order_summary_app_named, walletApp.label)
            walletAppFallback -> stringRes(Res.string.pay_order_summary_app)
            else -> stringRes(Res.string.pay_order_summary_nothing)
        }

    Card(
        modifier = modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        border = CardSurfaces.border,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                symbol = MaterialSymbols.SwapVert,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringRes(Res.string.wallet_how_amethyst_pays),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                symbol = MaterialSymbols.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PaymentRoute.displayName(): String =
    when (this) {
        PaymentRoute.Nutzap -> {
            stringRes(Res.string.pay_order_route_nutzap)
        }

        is PaymentRoute.Lightning -> {
            when (source) {
                PaymentSource.Cashu -> stringRes(Res.string.pay_order_route_melt)
                else -> source.name
            }
        }
    }

@Composable
private fun PaymentRoute.description(): String =
    when (this) {
        PaymentRoute.Nutzap -> {
            stringRes(Res.string.pay_order_route_nutzap_desc)
        }

        is PaymentRoute.Lightning -> {
            when (source) {
                PaymentSource.Cashu -> stringRes(Res.string.pay_order_route_melt_desc)
                is PaymentSource.Nwc -> stringRes(Res.string.pay_order_route_nwc_desc)
                is PaymentSource.ClinkDebit -> stringRes(Res.string.pay_order_route_clink_desc)
            }
        }
    }

private fun PaymentRoute.brandIcon() =
    when (this) {
        PaymentRoute.Nutzap -> {
            PaymentBrandIcons.Cashu
        }

        is PaymentRoute.Lightning -> {
            when (source) {
                PaymentSource.Cashu -> PaymentBrandIcons.Cashu
                is PaymentSource.Nwc -> PaymentBrandIcons.Nwc
                is PaymentSource.ClinkDebit -> PaymentBrandIcons.Clink
            }
        }
    }
