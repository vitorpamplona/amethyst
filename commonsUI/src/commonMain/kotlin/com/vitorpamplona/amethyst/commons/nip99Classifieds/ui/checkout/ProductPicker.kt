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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.CheckoutQuote
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.VariantChoice
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.VariantUnavailable
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.VariantValue
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.market_choice_not_offered
import com.vitorpamplona.amethyst.commons.resources.market_choice_sold_out
import com.vitorpamplona.amethyst.commons.resources.market_choices_not_offered
import com.vitorpamplona.amethyst.commons.resources.market_choices_sold_out
import com.vitorpamplona.amethyst.commons.resources.market_choose_option
import com.vitorpamplona.amethyst.commons.resources.market_choose_version
import com.vitorpamplona.amethyst.commons.resources.market_quantity
import com.vitorpamplona.amethyst.commons.resources.market_quantity_available
import com.vitorpamplona.amethyst.commons.resources.market_quantity_less
import com.vitorpamplona.amethyst.commons.resources.market_quantity_more
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.util.formatGrouped
import org.jetbrains.compose.resources.StringResource

/** What a choice is called: the seller's own word, or "Version" when the variations go by their titles. */
@Composable
fun variantName(name: String?): String = name ?: stringRes(Res.string.market_choose_version)

/**
 * The options of a product with variations, a chip per value. A value that doesn't go with the
 * others can't be picked, and a line under the chips says why. A second tap puts a choice back.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VariantPicker(
    choices: List<VariantChoice>,
    onPick: (option: String?, value: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        choices.forEach { choice ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val name = variantName(choice.name)
                Text(
                    text = choice.picked?.let { "$name: $it" } ?: stringRes(Res.string.market_choose_option, name),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    choice.values.forEach { VariantChip(it) { onPick(choice.name, it.value) } }
                }
                Unavailable(choice, VariantUnavailable.SOLD_OUT, Res.string.market_choices_sold_out)
                Unavailable(choice, VariantUnavailable.NOT_OFFERED, Res.string.market_choices_not_offered)
            }
        }
    }
}

@Composable
private fun VariantChip(
    value: VariantValue,
    onClick: () -> Unit,
) {
    val spoken =
        when (value.unavailable) {
            null -> null
            VariantUnavailable.SOLD_OUT -> stringRes(Res.string.market_choice_sold_out, value.value)
            VariantUnavailable.NOT_OFFERED -> stringRes(Res.string.market_choice_not_offered, value.value)
        }
    FilterChip(
        selected = value.isPicked,
        // One that is picked can always be put back.
        enabled = value.unavailable == null || value.isPicked,
        onClick = onClick,
        label = {
            Text(
                value.value,
                textDecoration = if (value.unavailable != null) TextDecoration.LineThrough else null,
                modifier = if (spoken != null) Modifier.semantics { contentDescription = spoken } else Modifier,
            )
        },
        leadingIcon =
            if (value.isPicked) {
                { Icon(MaterialSymbols.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
            } else {
                null
            },
        modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp),
    )
}

@Composable
private fun Unavailable(
    choice: VariantChoice,
    why: VariantUnavailable,
    text: StringResource,
) {
    val values = choice.values.filter { it.unavailable == why }
    if (values.isEmpty()) return
    Text(
        text = stringRes(text, values.joinToString(", ") { it.value }),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** "− 2 +", no further than [max]. */
@Composable
fun QuantityStepper(
    quantity: Long,
    max: Long?,
    onChange: (Long) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringRes(Res.string.market_quantity), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            if (max != null) {
                Text(
                    text = pluralStringRes(Res.plurals.market_quantity_available, max.toInt(), max.toInt()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        IconButton(onClick = { onChange(quantity - 1) }, enabled = enabled && quantity > 1, modifier = Modifier.size(48.dp)) {
            Icon(MaterialSymbols.Remove, contentDescription = stringRes(Res.string.market_quantity_less), modifier = Modifier.size(24.dp))
        }
        Text(
            text = formatGrouped(quantity),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 32.dp).semantics { liveRegion = LiveRegionMode.Polite },
        )
        IconButton(onClick = { onChange(quantity + 1) }, enabled = enabled && quantity < (max ?: CheckoutQuote.MAX_QUANTITY), modifier = Modifier.size(48.dp)) {
            Icon(MaterialSymbols.Add, contentDescription = stringRes(Res.string.market_quantity_more), modifier = Modifier.size(24.dp))
        }
    }
}
