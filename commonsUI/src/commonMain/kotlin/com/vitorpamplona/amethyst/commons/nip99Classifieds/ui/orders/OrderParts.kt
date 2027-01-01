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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.nip99Classifieds.shownImages
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.sell.MarketThumbnail
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteEvent
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.market_carrier_is
import com.vitorpamplona.amethyst.commons.resources.market_copied
import com.vitorpamplona.amethyst.commons.resources.market_copy_tracking
import com.vitorpamplona.amethyst.commons.resources.market_expected_on
import com.vitorpamplona.amethyst.commons.resources.market_item_quantity
import com.vitorpamplona.amethyst.commons.resources.market_link_from_seller
import com.vitorpamplona.amethyst.commons.resources.market_more_products
import com.vitorpamplona.amethyst.commons.resources.market_open_tracking
import com.vitorpamplona.amethyst.commons.resources.market_order_without_items
import com.vitorpamplona.amethyst.commons.resources.market_product_not_loaded
import com.vitorpamplona.amethyst.commons.resources.market_tracking
import com.vitorpamplona.amethyst.commons.resources.market_unnamed_product
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.isRemoteMediaHeld
import com.vitorpamplona.amethyst.commons.ui.components.util.setText
import com.vitorpamplona.amethyst.commons.ui.note.DateTimeStyle
import com.vitorpamplona.amethyst.commons.ui.note.LoadAddressableNote
import com.vitorpamplona.amethyst.commons.ui.note.formatDateTime
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.util.formatGrouped
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.InactiveClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.ShippingUpdateEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderItemTag
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.launch

/**
 * The product of an order's line, loaded from relays when it isn't here. Only a listing of [seller],
 * the order's own, is looked up: an order could name any event, and asking for it tells the relays of
 * its author who reads the order. Its picture stays away while the reader holds a stranger's media back.
 */
@Composable
fun OrderedProduct(
    address: Address,
    seller: HexKey?,
    accountViewModel: AccountViewModel,
    content: @Composable (title: String, imageUrl: String?) -> Unit,
) {
    if (address.pubKeyHex != seller) {
        content(stringRes(Res.string.market_product_not_loaded), null)
        return
    }
    LoadAddressableNote(address) { note ->
        val listing = note?.let { observeNoteEvent<Event>(it, accountViewModel).value }
        val title =
            when (listing) {
                is ClassifiedsEvent -> listing.title()
                is InactiveClassifiedsEvent -> listing.title()
                else -> null
            }
        val image =
            when {
                isRemoteMediaHeld() -> null
                listing is ClassifiedsEvent -> listing.shownImages().firstOrNull()
                listing is InactiveClassifiedsEvent -> listing.listing().shownImages().firstOrNull()
                else -> null
            }
        content(title?.ifBlank { null } ?: stringRes(if (listing == null) Res.string.market_product_not_loaded else Res.string.market_unnamed_product), image)
    }
}

/** The order's first product as a picture and a name, with how many more there are. */
@Composable
fun OrderHeadline(
    items: List<OrderItemTag>,
    seller: HexKey?,
    accountViewModel: AccountViewModel,
    pictureSize: Dp,
    below: @Composable ColumnScope.() -> Unit,
) {
    val first = items.firstOrNull()
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (first == null) {
            MarketThumbnail(null, pictureSize)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringRes(Res.string.market_order_without_items), style = MaterialTheme.typography.titleSmall)
                below()
            }
        } else {
            OrderedProduct(first.address, seller, accountViewModel) { title, image ->
                MarketThumbnail(image, pictureSize)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val quantity = if (first.quantity > 1) stringRes(Res.string.market_item_quantity, formatGrouped(first.quantity), title) else title
                    Text(quantity, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (items.size > 1) {
                        Text(
                            pluralStringRes(Res.plurals.market_more_products, items.size - 1, formatGrouped(items.size - 1L)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    below()
                }
            }
        }
    }
}

/** "Your turn": filled when it is, quiet when the order waits for the other side. */
@Composable
fun TurnChip(
    text: String,
    isMine: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = if (isMine) FontWeight.Bold else FontWeight.Medium,
        color = if (isMine) colors.onPrimary else colors.onSurfaceVariant,
        maxLines = 1,
        modifier =
            Modifier
                .background(if (isMine) colors.primary else colors.surfaceContainerHighest, RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

/** An icon and a sentence that has to be read: an ignored message, a cancellation after a payment. */
@Composable
fun OrderNote(
    text: String,
    icon: MaterialSymbol = MaterialSymbols.Info,
    isWarning: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val color = if (isWarning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(icon, contentDescription = null, modifier = Modifier.padding(top = 1.dp).size(16.dp), tint = color)
        Text(text, style = MaterialTheme.typography.bodySmall, color = color)
    }
}

/** A button that copies [text]; what it copies is in its description. */
@Composable
fun CopyOrderText(
    text: String,
    description: String,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var wasCopied by remember(text) { mutableStateOf(false) }
    val copied = stringRes(Res.string.market_copied)
    IconButton(
        onClick = {
            scope.launch {
                clipboard.setText(text)
                wasCopied = true
            }
        },
    ) {
        Icon(
            if (wasCopied) MaterialSymbols.Done else MaterialSymbols.ContentCopy,
            contentDescription = if (wasCopied) copied else description,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Carrier, tracking and the expected date of a shipping update. The code is copied, never guessed into a link. */
@Composable
fun ShippingFacts(
    update: ShippingUpdateEvent,
    isMine: Boolean,
) {
    val carrier = update.carrier()?.trim()?.ifEmpty { null }
    val tracking = update.tracking()?.trim()?.ifEmpty { null }
    val eta = update.eta()
    Column {
        if (carrier != null) {
            Text(stringRes(Res.string.market_carrier_is, carrier), style = MaterialTheme.typography.bodyMedium)
        }
        if (tracking != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f, fill = false)) {
                    Text(stringRes(Res.string.market_tracking), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SelectionContainer { Text(tracking, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                }
                CopyOrderText(tracking, stringRes(Res.string.market_copy_tracking))
            }
            trackingLink(tracking)?.let { TrackingLink(it, isMine) }
        }
        if (eta != null) {
            Text(
                stringRes(Res.string.market_expected_on, formatDateTime(eta * 1000, DateTimeStyle.MEDIUM, DateTimeStyle.NONE)),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun TrackingLink(
    url: String,
    isMine: Boolean,
) {
    val uriHandler = LocalUriHandler.current
    if (!isMine) OrderNote(stringRes(Res.string.market_link_from_seller))
    TextButton(onClick = { runCatching { uriHandler.openUri(url) }.onFailure { Log.w("OrderParts", "No app opens the tracking page", it) } }, contentPadding = PaddingValues(horizontal = 0.dp)) {
        Icon(MaterialSymbols.AutoMirrored.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringRes(Res.string.market_open_tracking))
    }
}
