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
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.nip15Marketplace.marketCurrencyLabel
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.PriceInput
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.VariantMatrix
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.VariantOption
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.VariantRow
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.market_add_option
import com.vitorpamplona.amethyst.commons.resources.market_group_options
import com.vitorpamplona.amethyst.commons.resources.market_group_options_help
import com.vitorpamplona.amethyst.commons.resources.market_has_options
import com.vitorpamplona.amethyst.commons.resources.market_has_options_help
import com.vitorpamplona.amethyst.commons.resources.market_option_name
import com.vitorpamplona.amethyst.commons.resources.market_option_name_example
import com.vitorpamplona.amethyst.commons.resources.market_option_needs_name
import com.vitorpamplona.amethyst.commons.resources.market_option_values
import com.vitorpamplona.amethyst.commons.resources.market_option_values_example
import com.vitorpamplona.amethyst.commons.resources.market_option_values_help
import com.vitorpamplona.amethyst.commons.resources.market_price
import com.vitorpamplona.amethyst.commons.resources.market_remove_option
import com.vitorpamplona.amethyst.commons.resources.market_remove_value
import com.vitorpamplona.amethyst.commons.resources.market_stock
import com.vitorpamplona.amethyst.commons.resources.market_too_many_variations
import com.vitorpamplona.amethyst.commons.resources.market_variation_picture
import com.vitorpamplona.amethyst.commons.resources.market_variation_product_pictures
import com.vitorpamplona.amethyst.commons.resources.market_variations
import com.vitorpamplona.amethyst.commons.resources.market_variations_not_loaded
import com.vitorpamplona.amethyst.commons.ui.components.ChipsInputField
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionDialog
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerButton
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerHelpText
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerSwitchTile
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.discover.nip99Classifieds.NewProductViewModel
import com.vitorpamplona.amethyst.commons.ui.stringRes

/** What a buyer picks (Size, Color) and the variation each combination makes, with its own price, stock and picture. */
@Composable
fun VariantsGroup(vm: NewProductViewModel) {
    val form = vm.form
    MarketFormGroup(
        icon = MaterialSymbols.Checklist,
        title = Res.string.market_group_options,
        summary =
            if (form.variants.isEmpty()) {
                stringRes(Res.string.market_group_options_help)
            } else {
                pluralStringRes(Res.plurals.market_variations, form.variants.size, form.variants.size)
            },
        isUsed = form.hasOptions,
    ) {
        if (form.hasUnseenVariations) ComposerHelpText(stringRes(Res.string.market_variations_not_loaded), icon = MaterialSymbols.Info)
        ComposerSwitchTile(
            title = stringRes(Res.string.market_has_options),
            subtitle = stringRes(Res.string.market_has_options_help),
            checked = form.hasOptions,
            onChange = { isOn -> vm.editOptions(if (isOn) listOf(VariantOption("")) else emptyList()) },
        )
        if (form.hasOptions) {
            form.options.forEachIndexed { index, option ->
                OptionFields(
                    option = option,
                    isUnnamed = option.values.isNotEmpty() && (option.name.isBlank() || form.options.count { it.name.trim().equals(option.name.trim(), ignoreCase = true) } > 1),
                    onChange = { changed -> vm.editOptions(form.options.toMutableList().also { it[index] = changed }) },
                    onRemove = { vm.editOptions(form.options.filterIndexed { at, _ -> at != index }) },
                )
            }
            ComposerButton(stringRes(Res.string.market_add_option), onClick = { vm.editOptions(form.options + VariantOption("")) }, icon = MaterialSymbols.Add)
            if (vm.hasTooManyVariants) ComposerHelpText(pluralStringRes(Res.plurals.market_too_many_variations, VariantMatrix.MAX_ROWS, VariantMatrix.MAX_ROWS), icon = MaterialSymbols.Info)
            form.variants.forEach { VariantFields(it, vm) }
        }
    }
}

@Composable
private fun OptionFields(
    option: VariantOption,
    isUnnamed: Boolean,
    onChange: (VariantOption) -> Unit,
    onRemove: () -> Unit,
) {
    var draft by rememberSaveable { mutableStateOf("") }

    // The value being renamed: its row keeps its price, stock and listing.
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }

    // A comma ends a value as Enter does, so "S, M, L" can be typed or pasted in one go.
    fun commit(text: String) {
        val added = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val renamed = renaming
        draft = ""
        renaming = null
        if (added.isEmpty()) return
        val values = if (renamed in option.values) option.values.map { if (it == renamed) added.first() else it } + added.drop(1) else option.values + added
        onChange(option.copy(values = values.distinctBy { it.lowercase() }))
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            MarketTextField(
                label = Res.string.market_option_name,
                value = option.name,
                onValueChange = { onChange(option.copy(name = it)) },
                modifier = Modifier.weight(1f),
                placeholder = stringRes(Res.string.market_option_name_example),
                error = if (isUnnamed) stringRes(Res.string.market_option_needs_name) else null,
            )
            IconButton(onClick = onRemove) {
                Icon(MaterialSymbols.Close, contentDescription = stringRes(Res.string.market_remove_option), modifier = Modifier.size(20.dp))
            }
        }
        LabeledField(Res.string.market_option_values, helper = stringRes(Res.string.market_option_values_help)) {
            ChipsInputField(
                items = option.values,
                draft = draft,
                onDraftChange = { if (it.contains(',')) commit(it) else draft = it },
                onCommit = { commit(draft) },
                onRemove = { value ->
                    if (renaming == value) renaming = null
                    onChange(option.copy(values = option.values - value))
                },
                onEdit = {
                    renaming = it
                    draft = it
                },
                removeDescription = { stringRes(Res.string.market_remove_value, it) },
                placeholder = stringRes(Res.string.market_option_values_example),
            )
        }
    }
}

@Composable
private fun VariantFields(
    row: VariantRow,
    vm: NewProductViewModel,
) {
    val form = vm.form
    var isPicking by remember { mutableStateOf(false) }
    val picture = row.picture?.url ?: form.pictures.firstOrNull()?.url
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MarketThumbnail(
            picture,
            48.dp,
            Modifier.clickable(enabled = form.pictures.isNotEmpty(), role = Role.Button) { isPicking = true },
            description = stringRes(Res.string.market_variation_picture, row.label()),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(row.label(), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FormTextField(
                    value = row.price,
                    onValueChange = { vm.editVariant(row.dTag) { copy(price = it) } },
                    modifier = Modifier.weight(1f),
                    placeholder = form.price.ifBlank { stringRes(Res.string.market_price) },
                    isError = row.isPriceUnfixed || (row.price.isNotBlank() && PriceInput.problem(row.price, form.currency) != null),
                    suffix = marketCurrencyLabel(form.currency),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                FormTextField(
                    value = row.stock,
                    onValueChange = { vm.editVariant(row.dTag) { copy(stock = it) } },
                    modifier = Modifier.weight(1f),
                    placeholder = stringRes(Res.string.market_stock),
                    isError = row.stock.isNotBlank() && PriceInput.count(row.stock) == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
        }
        IconButton(onClick = { vm.removeVariant(row) }) {
            Icon(MaterialSymbols.Close, contentDescription = stringRes(Res.string.market_remove_value, row.label()), modifier = Modifier.size(20.dp))
        }
    }
    if (isPicking) {
        M3ActionDialog(title = stringRes(Res.string.market_variation_picture, row.label()), onDismiss = { isPicking = false }) {
            FlowRow(
                Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                form.pictures.forEach { choice ->
                    MarketThumbnail(
                        choice.url,
                        96.dp,
                        Modifier.clickable(role = Role.Button) {
                            isPicking = false
                            vm.editVariant(row.dTag) { copy(picture = choice) }
                        },
                        description = choice.alt,
                    )
                }
            }
            TextButton(
                onClick = {
                    isPicking = false
                    vm.editVariant(row.dTag) { copy(picture = null) }
                },
                modifier = Modifier.padding(horizontal = 12.dp),
            ) { Text(stringRes(Res.string.market_variation_product_pictures)) }
        }
    }
}
