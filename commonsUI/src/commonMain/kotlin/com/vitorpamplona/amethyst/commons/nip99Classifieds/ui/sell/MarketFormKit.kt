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

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.nip99Classifieds.MarketCategory
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.AmountProblem
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.BillingFrequency
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.MarketCurrencies
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.PriceInput
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.classifieds_category_accessories
import com.vitorpamplona.amethyst.commons.resources.classifieds_category_art
import com.vitorpamplona.amethyst.commons.resources.classifieds_category_books
import com.vitorpamplona.amethyst.commons.resources.classifieds_category_clothing
import com.vitorpamplona.amethyst.commons.resources.classifieds_category_collectibles
import com.vitorpamplona.amethyst.commons.resources.classifieds_category_crafts
import com.vitorpamplona.amethyst.commons.resources.classifieds_category_electronics
import com.vitorpamplona.amethyst.commons.resources.classifieds_category_fitness
import com.vitorpamplona.amethyst.commons.resources.classifieds_category_food
import com.vitorpamplona.amethyst.commons.resources.classifieds_category_furniture
import com.vitorpamplona.amethyst.commons.resources.classifieds_category_home
import com.vitorpamplona.amethyst.commons.resources.classifieds_category_misc
import com.vitorpamplona.amethyst.commons.resources.classifieds_category_office
import com.vitorpamplona.amethyst.commons.resources.classifieds_category_other
import com.vitorpamplona.amethyst.commons.resources.classifieds_category_pets
import com.vitorpamplona.amethyst.commons.resources.classifieds_category_sports
import com.vitorpamplona.amethyst.commons.resources.market_countries_done
import com.vitorpamplona.amethyst.commons.resources.market_currency
import com.vitorpamplona.amethyst.commons.resources.market_currency_missing
import com.vitorpamplona.amethyst.commons.resources.market_frequency_day
import com.vitorpamplona.amethyst.commons.resources.market_frequency_hour
import com.vitorpamplona.amethyst.commons.resources.market_frequency_month
import com.vitorpamplona.amethyst.commons.resources.market_frequency_week
import com.vitorpamplona.amethyst.commons.resources.market_frequency_year
import com.vitorpamplona.amethyst.commons.resources.market_group_collapse
import com.vitorpamplona.amethyst.commons.resources.market_group_expand
import com.vitorpamplona.amethyst.commons.resources.market_price_fraction_of_a_sat
import com.vitorpamplona.amethyst.commons.resources.market_price_maybe_thousands
import com.vitorpamplona.amethyst.commons.resources.market_price_missing
import com.vitorpamplona.amethyst.commons.resources.market_price_negative
import com.vitorpamplona.amethyst.commons.resources.market_price_not_a_number
import com.vitorpamplona.amethyst.commons.resources.market_price_write_again
import com.vitorpamplona.amethyst.commons.resources.market_shipping_countries
import com.vitorpamplona.amethyst.commons.resources.market_shipping_search_country
import com.vitorpamplona.amethyst.commons.resources.quick_action_delete
import com.vitorpamplona.amethyst.commons.resources.save
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormCheckboxRow
import com.vitorpamplona.amethyst.commons.ui.components.FormRadioRow
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenColumn
import com.vitorpamplona.amethyst.commons.ui.components.FormSpinnerField
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.M3LazyActionDialog
import com.vitorpamplona.amethyst.commons.ui.components.TitleExplainer
import com.vitorpamplona.amethyst.commons.ui.components.formFieldLabel
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.ActionTopBar
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.util.availableCountries
import com.vitorpamplona.amethyst.commons.util.deviceCountry
import kotlinx.collections.immutable.toImmutableList
import org.jetbrains.compose.resources.StringResource

/** The price currencies, with whatever another app priced this listing in. */
private fun currencyChoices(current: String) = (MarketCurrencies.COMMON + listOfNotNull(current.ifBlank { null }?.let(MarketCurrencies::normalize))).distinct()

/**
 * A group of a seller's form that stays folded until it is opened or [isUsed]: a listing needs a
 * title, a picture and a price, and the rest shouldn't stand in the way of that. [summary] says
 * what is inside, or what is set.
 */
@Composable
fun MarketFormGroup(
    icon: MaterialSymbol,
    title: StringResource,
    summary: String,
    isUsed: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(isUsed) { if (isUsed) isOpen = true }
    FormCard {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { isOpen = !isOpen }
                    .semantics { heading() }
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f)) {
                Text(stringRes(title), style = MaterialTheme.typography.titleSmall)
                Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(
                if (isOpen) MaterialSymbols.ExpandLess else MaterialSymbols.ExpandMore,
                contentDescription = stringRes(if (isOpen) Res.string.market_group_collapse else Res.string.market_group_expand),
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (isOpen) {
            Column(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                content = content,
            )
        }
    }
}

/** A labelled one-line field; [error] takes the helper's place. */
@Composable
fun MarketTextField(
    label: StringResource,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    helper: String? = null,
    error: String? = null,
    isNumber: Boolean = false,
    suffix: String? = null,
    enabled: Boolean = true,
) {
    LabeledField(label, modifier, helper = error ?: helper, isError = error != null) {
        FormTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = placeholder,
            isError = error != null,
            suffix = suffix,
            enabled = enabled,
            keyboardOptions =
                if (isNumber) {
                    KeyboardOptions(keyboardType = KeyboardType.Decimal)
                } else {
                    KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
                },
        )
    }
}

/** An amount beside the currency it is in. */
@Composable
fun MarketPriceField(
    label: StringResource,
    price: String,
    currency: String,
    onPriceChange: (String) -> Unit,
    onCurrencyChange: (String) -> Unit,
    helper: String? = null,
    /** The price is one another app published and buyers can't read: it has to be written again. */
    isUnfixed: Boolean = false,
) {
    val problem = if (price.isBlank()) null else PriceInput.problem(price, currency)
    val error =
        when {
            isUnfixed -> stringRes(Res.string.market_price_write_again)
            problem != null -> stringRes(problem.text())
            currency.isBlank() -> stringRes(Res.string.market_currency_missing)
            else -> null
        }
    LabeledField(label, helper = error ?: helper, isError = error != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FormTextField(
                value = price,
                onValueChange = onPriceChange,
                modifier = Modifier.weight(1f).formFieldLabel(),
                placeholder = "0",
                isError = error != null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            CurrencyPicker(currency, onCurrencyChange, Modifier.width(132.dp))
        }
    }
}

@Composable
private fun CurrencyPicker(
    currency: String,
    onChange: (String) -> Unit,
    modifier: Modifier,
) {
    val codes = remember(currency) { currencyChoices(currency) }
    FormSpinnerField(
        placeholder = if (currency.isBlank()) stringRes(Res.string.market_currency) else MarketCurrencies.normalize(currency),
        options = remember(codes) { codes.map { TitleExplainer(it) }.toImmutableList() },
        onSelect = { onChange(codes[it]) },
        modifier = modifier,
    )
}

private fun AmountProblem.text(): StringResource =
    when (this) {
        AmountProblem.MISSING -> Res.string.market_price_missing
        AmountProblem.NOT_A_NUMBER -> Res.string.market_price_not_a_number
        AmountProblem.NEGATIVE -> Res.string.market_price_negative
        AmountProblem.FRACTION_OF_A_SAT -> Res.string.market_price_fraction_of_a_sat
        AmountProblem.MAYBE_THOUSANDS -> Res.string.market_price_maybe_thousands
    }

/** Picks one of [options], or none: the first entry clears it. */
@Composable
fun <T> MarketOptionalSpinner(
    label: StringResource,
    current: T?,
    none: String,
    options: List<Pair<T, TitleExplainer>>,
    onChange: (T?) -> Unit,
    modifier: Modifier = Modifier,
    /** What to show for a value none of [options] name. */
    unknown: String? = null,
) {
    LabeledField(label, modifier) {
        FormSpinnerField(
            placeholder = options.firstOrNull { it.first == current }?.second?.title ?: unknown ?: none,
            options = (listOf(TitleExplainer(none)) + options.map { it.second }).toImmutableList(),
            onSelect = { onChange(if (it == 0) null else options[it - 1].first) },
        )
    }
}

@Composable
fun MarketCategory.label(): String =
    stringRes(
        when (this) {
            MarketCategory.CLOTHING -> Res.string.classifieds_category_clothing
            MarketCategory.ACCESSORIES -> Res.string.classifieds_category_accessories
            MarketCategory.ELECTRONICS -> Res.string.classifieds_category_electronics
            MarketCategory.FURNITURE -> Res.string.classifieds_category_furniture
            MarketCategory.COLLECTIBLES -> Res.string.classifieds_category_collectibles
            MarketCategory.BOOKS -> Res.string.classifieds_category_books
            MarketCategory.PETS -> Res.string.classifieds_category_pets
            MarketCategory.SPORTS -> Res.string.classifieds_category_sports
            MarketCategory.FITNESS -> Res.string.classifieds_category_fitness
            MarketCategory.ART -> Res.string.classifieds_category_art
            MarketCategory.CRAFTS -> Res.string.classifieds_category_crafts
            MarketCategory.HOME -> Res.string.classifieds_category_home
            MarketCategory.OFFICE -> Res.string.classifieds_category_office
            MarketCategory.FOOD -> Res.string.classifieds_category_food
            MarketCategory.MISC -> Res.string.classifieds_category_misc
            MarketCategory.OTHER -> Res.string.classifieds_category_other
        },
    )

@Composable
fun BillingFrequency.label(): String =
    stringRes(
        when (this) {
            BillingFrequency.HOUR -> Res.string.market_frequency_hour
            BillingFrequency.DAY -> Res.string.market_frequency_day
            BillingFrequency.WEEK -> Res.string.market_frequency_week
            BillingFrequency.MONTH -> Res.string.market_frequency_month
            BillingFrequency.YEAR -> Res.string.market_frequency_year
        },
    )

/** A square picture of a product, or its placeholder. */
@Composable
fun MarketThumbnail(
    url: String?,
    size: Dp,
    modifier: Modifier = Modifier,
    description: String? = null,
) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        if (url.isNullOrBlank()) {
            Icon(MaterialSymbols.Storefront, contentDescription = description, modifier = Modifier.size(size / 2), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            AsyncImage(model = url, contentDescription = description, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

/** The scaffold of a shop editor: Cancel / Save over a scrolling column. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarketEditorScaffold(
    title: StringResource,
    canSave: () -> Boolean,
    isBusy: () -> Boolean,
    onSave: () -> Unit,
    nav: INav,
    content: @Composable ColumnScope.() -> Unit,
) {
    Scaffold(
        topBar = {
            ActionTopBar(
                postRes = Res.string.save,
                titleRes = title,
                isActive = canSave,
                isBusy = isBusy,
                onCancel = { nav.popBack() },
                onPost = onSave,
            )
        },
    ) { pad ->
        Surface(Modifier.padding(pad).consumeWindowInsets(pad).imePaddingSafe()) {
            FormScreenColumn(content = content)
        }
    }
}

/** "Delete X?" before a deletion request goes out. */
@Composable
fun MarketDeleteDialog(
    title: String,
    body: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onConfirm()
                },
            ) { Text(stringRes(Res.string.quick_action_delete), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringRes(Res.string.cancel)) } },
    )
}

/** Every country, searchable by name or code, with the picked ones first. */
@Composable
fun CountryPickerDialog(
    selected: List<String>,
    onToggle: (String) -> Unit,
    onDismiss: () -> Unit,
    title: StringResource = Res.string.market_shipping_countries,
    /** One country is picked, not several. */
    isSingle: Boolean = false,
) {
    var query by remember { mutableStateOf("") }
    val countries = remember { availableCountries() }
    // Fixed while the dialog is open, so a row doesn't jump away from the finger that ticked it.
    val first = remember { selected.toSet() + setOfNotNull(deviceCountry()) }
    val shown =
        remember(query) {
            val wanted = query.trim()
            countries
                .filter { wanted.isEmpty() || it.displayName.contains(wanted, ignoreCase = true) || it.code.equals(wanted, ignoreCase = true) }
                .sortedBy { it.code !in first }
        }
    M3LazyActionDialog(
        title = stringRes(title),
        onDismiss = onDismiss,
        header = {
            Row(Modifier.padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                FormTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = stringRes(Res.string.market_shipping_search_country),
                    leadingIcon = MaterialSymbols.Search,
                    modifier = Modifier.weight(1f),
                )
                if (!isSingle) TextButton(onClick = onDismiss) { Text(stringRes(Res.string.market_countries_done)) }
            }
        },
    ) {
        items(shown, key = { it.code }) { country ->
            if (isSingle) {
                FormRadioRow(
                    title = country.displayName,
                    subtitle = country.code,
                    selected = country.code in selected,
                    onClick = { onToggle(country.code) },
                )
            } else {
                FormCheckboxRow(
                    title = country.displayName,
                    subtitle = country.code,
                    checked = country.code in selected,
                    onCheckedChange = { onToggle(country.code) },
                )
            }
        }
    }
}
