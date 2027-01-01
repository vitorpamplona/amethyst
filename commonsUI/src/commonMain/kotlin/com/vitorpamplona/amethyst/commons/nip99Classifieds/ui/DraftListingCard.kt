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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.nip99Classifieds.listingLinkIn
import com.vitorpamplona.amethyst.commons.nip99Classifieds.shownImages
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.sell.MarketThumbnail
import com.vitorpamplona.amethyst.commons.nip99Classifieds.withoutListingLink
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteEvent
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.market_draft_product
import com.vitorpamplona.amethyst.commons.resources.market_draft_product_remove
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent

/**
 * The product a message being written links to, above its text: the text has only the link. The
 * link stays in [text] (read here, so that the caller is not redrawn at every key) and goes out with it; the button takes it out through [onTextChange].
 */
@Composable
fun DraftListingCard(
    text: () -> String,
    accountViewModel: AccountViewModel,
    onTextChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val found by remember { derivedStateOf { listingLinkIn(text()) } }
    val link = found ?: return
    val note = remember(link.address) { accountViewModel.getOrCreateAddressableNote(link.address) }
    val listing by observeNoteEvent<ClassifiedsEvent>(note, accountViewModel)
    val product = listing ?: return
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MarketThumbnail(remember(product) { product.shownImages().firstOrNull() }, 40.dp)
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(product.title().orEmpty(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val price = product.price()?.let { listingPriceText(it) }
                Text(
                    listOfNotNull(price, stringRes(Res.string.market_draft_product)).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = { onTextChange(withoutListingLink(text(), link)) }, modifier = Modifier.size(48.dp)) {
                Icon(MaterialSymbols.Close, contentDescription = stringRes(Res.string.market_draft_product_remove), modifier = Modifier.size(20.dp))
            }
        }
    }
}
