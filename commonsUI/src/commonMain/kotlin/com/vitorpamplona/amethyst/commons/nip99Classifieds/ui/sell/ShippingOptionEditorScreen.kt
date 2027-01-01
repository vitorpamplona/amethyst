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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip15Marketplace.marketCurrencyLabel
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ShippingEditorViewModel
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ShippingForm
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ShippingProblem
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.shippingServiceText
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.description
import com.vitorpamplona.amethyst.commons.resources.market_add_countries
import com.vitorpamplona.amethyst.commons.resources.market_delete_shipping_option
import com.vitorpamplona.amethyst.commons.resources.market_delete_shipping_option_body
import com.vitorpamplona.amethyst.commons.resources.market_edit_shipping_option
import com.vitorpamplona.amethyst.commons.resources.market_from
import com.vitorpamplona.amethyst.commons.resources.market_new_shipping_option
import com.vitorpamplona.amethyst.commons.resources.market_pickup_place
import com.vitorpamplona.amethyst.commons.resources.market_pickup_place_help
import com.vitorpamplona.amethyst.commons.resources.market_price
import com.vitorpamplona.amethyst.commons.resources.market_price_not_a_number
import com.vitorpamplona.amethyst.commons.resources.market_publish_failed_body
import com.vitorpamplona.amethyst.commons.resources.market_save_failed
import com.vitorpamplona.amethyst.commons.resources.market_shipping_bad_duration
import com.vitorpamplona.amethyst.commons.resources.market_shipping_bad_region
import com.vitorpamplona.amethyst.commons.resources.market_shipping_bad_weight
import com.vitorpamplona.amethyst.commons.resources.market_shipping_countries
import com.vitorpamplona.amethyst.commons.resources.market_shipping_delivery
import com.vitorpamplona.amethyst.commons.resources.market_shipping_delivery_help
import com.vitorpamplona.amethyst.commons.resources.market_shipping_duration
import com.vitorpamplona.amethyst.commons.resources.market_shipping_limits
import com.vitorpamplona.amethyst.commons.resources.market_shipping_limits_help
import com.vitorpamplona.amethyst.commons.resources.market_shipping_name
import com.vitorpamplona.amethyst.commons.resources.market_shipping_name_example
import com.vitorpamplona.amethyst.commons.resources.market_shipping_no_country
import com.vitorpamplona.amethyst.commons.resources.market_shipping_no_pickup
import com.vitorpamplona.amethyst.commons.resources.market_shipping_no_price
import com.vitorpamplona.amethyst.commons.resources.market_shipping_no_title
import com.vitorpamplona.amethyst.commons.resources.market_shipping_package_weight
import com.vitorpamplona.amethyst.commons.resources.market_shipping_per_weight
import com.vitorpamplona.amethyst.commons.resources.market_shipping_per_weight_help
import com.vitorpamplona.amethyst.commons.resources.market_shipping_price_help
import com.vitorpamplona.amethyst.commons.resources.market_shipping_rate_table
import com.vitorpamplona.amethyst.commons.resources.market_shipping_regions_help
import com.vitorpamplona.amethyst.commons.resources.market_to
import com.vitorpamplona.amethyst.commons.resources.market_unit_days
import com.vitorpamplona.amethyst.commons.resources.market_unit_hours
import com.vitorpamplona.amethyst.commons.resources.market_unit_weeks
import com.vitorpamplona.amethyst.commons.resources.open_markets_carrier
import com.vitorpamplona.amethyst.commons.resources.open_markets_regions
import com.vitorpamplona.amethyst.commons.resources.open_markets_service
import com.vitorpamplona.amethyst.commons.resources.remove
import com.vitorpamplona.amethyst.commons.ui.components.FormSpinnerField
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.TitleExplainer
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerButton
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerHelpText
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.text.onUiThread
import com.vitorpamplona.amethyst.commons.util.countryDisplayName
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip99Classifieds.shipping.tags.ShippingService
import kotlinx.collections.immutable.toImmutableList
import org.jetbrains.compose.resources.StringResource

private fun ShippingProblem.text(): StringResource =
    when (this) {
        ShippingProblem.NO_TITLE -> Res.string.market_shipping_no_title
        ShippingProblem.BAD_PRICE -> Res.string.market_shipping_no_price
        ShippingProblem.BAD_CURRENCY -> Res.string.market_shipping_no_price
        ShippingProblem.NO_COUNTRY -> Res.string.market_shipping_no_country
        ShippingProblem.BAD_REGION -> Res.string.market_shipping_bad_region
        ShippingProblem.BAD_DURATION -> Res.string.market_shipping_bad_duration
        ShippingProblem.BAD_WEIGHT_LIMIT -> Res.string.market_shipping_bad_weight
        ShippingProblem.BAD_WEIGHT_RATE -> Res.string.market_price_not_a_number
        ShippingProblem.NO_PICKUP_PLACE -> Res.string.market_shipping_no_pickup
    }

/** Creates a shipping option, or edits the user's own [dTag]. */
@Composable
fun ShippingOptionEditorScreen(
    dTag: String?,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val vm = rememberViewModel { ShippingEditorViewModel(accountViewModel.account) }
    LaunchedEffect(vm, dTag) { dTag?.let { vm.open(it) } }
    var isDeleting by remember { mutableStateOf(false) }

    MarketEditorScaffold(
        title = if (dTag == null) Res.string.market_new_shipping_option else Res.string.market_edit_shipping_option,
        canSave = vm::canPublish,
        isBusy = vm::isPublishing,
        onSave = {
            accountViewModel.launchSigner {
                if (vm.publish() != null) {
                    onUiThread { nav.popBack() }
                } else {
                    accountViewModel.toastManager.toast(Res.string.market_save_failed, Res.string.market_publish_failed_body)
                }
            }
        },
        nav = nav,
    ) {
        ShippingFields(vm)
        // What still keeps Save off, once there is something to save.
        vm.form
            .problems()
            .firstOrNull()
            ?.takeIf { vm.form != ShippingForm() }
            ?.let { ComposerHelpText(stringRes(it.text()), icon = MaterialSymbols.Info) }
        if (dTag != null) {
            TextButton(onClick = { isDeleting = true }) {
                Text(stringRes(Res.string.market_delete_shipping_option), color = MaterialTheme.colorScheme.error)
            }
        }
    }

    if (isDeleting) {
        MarketDeleteDialog(
            title = stringRes(Res.string.market_delete_shipping_option),
            body = stringRes(Res.string.market_delete_shipping_option_body),
            onConfirm = {
                vm.current()?.let { accountViewModel.delete(LocalCache.getOrCreateNote(it)) }
                nav.popBack()
            },
            onDismiss = { isDeleting = false },
        )
    }
}

@Composable
private fun ColumnScope.ShippingFields(vm: ShippingEditorViewModel) {
    val form = vm.form

    fun edit(change: ShippingForm.() -> ShippingForm) {
        vm.form = vm.form.change()
    }

    MarketTextField(
        Res.string.market_shipping_name,
        form.title,
        { edit { copy(title = it) } },
        placeholder = stringRes(Res.string.market_shipping_name_example),
    )
    MarketPriceField(
        Res.string.market_price,
        form.price,
        form.currency,
        onPriceChange = { edit { copy(price = it) } },
        onCurrencyChange = { edit { copy(currency = it) } },
        helper = stringRes(if (form.hasRateTable) Res.string.market_shipping_rate_table else Res.string.market_shipping_price_help),
        isUnfixed = form.priceToFix != null && form.price == form.priceToFix,
    )
    CountriesField(form.countries) { edit { copy(countries = it) } }
    LabeledField(Res.string.open_markets_service) {
        val services = ShippingService.entries
        FormSpinnerField(
            placeholder = form.service?.let { shippingServiceText(it.code) } ?: vm.current()?.service().orEmpty(),
            options = services.map { TitleExplainer(shippingServiceText(it.code) ?: it.code) }.toImmutableList(),
            onSelect = { edit { copy(service = services[it]) } },
        )
    }
    if (form.isPickup) {
        MarketTextField(
            Res.string.market_pickup_place,
            form.pickupPlace,
            { edit { copy(pickupPlace = it) } },
            helper = stringRes(Res.string.market_pickup_place_help),
        )
    }
    MarketFormGroup(
        icon = MaterialSymbols.Schedule,
        title = Res.string.market_shipping_delivery,
        summary = stringRes(Res.string.market_shipping_delivery_help),
        isUsed = form.carrier.isNotBlank() || form.durationMin.isNotBlank() || form.durationMax.isNotBlank() || form.description.isNotBlank(),
    ) {
        MarketTextField(Res.string.open_markets_carrier, form.carrier, { edit { copy(carrier = it) } }, placeholder = "DHL")
        LabeledField(Res.string.market_shipping_duration) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val keyboard = KeyboardOptions(keyboardType = KeyboardType.Number)
                FormTextField(form.durationMin, { edit { copy(durationMin = it) } }, Modifier.weight(1f), placeholder = stringRes(Res.string.market_from), keyboardOptions = keyboard)
                FormTextField(form.durationMax, { edit { copy(durationMax = it) } }, Modifier.weight(1f), placeholder = stringRes(Res.string.market_to), keyboardOptions = keyboard)
                val units = ShippingForm.DURATION_UNITS
                val names = units.map { durationUnitName(it) }
                FormSpinnerField(
                    placeholder = names.getOrNull(units.indexOf(form.durationUnit)) ?: form.durationUnit,
                    options = names.map { TitleExplainer(it) }.toImmutableList(),
                    onSelect = { edit { copy(durationUnit = units[it]) } },
                    modifier = Modifier.width(120.dp),
                )
            }
        }
        MarketTextField(Res.string.description, form.description, { edit { copy(description = it) } })
    }
    MarketFormGroup(
        icon = MaterialSymbols.Tune,
        title = Res.string.market_shipping_limits,
        summary = stringRes(Res.string.market_shipping_limits_help),
        isUsed = form.regions.isNotBlank() || form.minWeight.isNotBlank() || form.maxWeight.isNotBlank() || form.pricePerWeight.isNotBlank(),
    ) {
        MarketTextField(
            Res.string.open_markets_regions,
            form.regions,
            { edit { copy(regions = it) } },
            placeholder = "US-FL, US-NY",
            helper = stringRes(Res.string.market_shipping_regions_help),
        )
        LabeledField(Res.string.market_shipping_package_weight) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                FormTextField(form.minWeight, { edit { copy(minWeight = it) } }, Modifier.weight(1f), placeholder = stringRes(Res.string.market_from), keyboardOptions = keyboard)
                MarketUnitPicker(form.minWeightUnit, ShippingForm.WEIGHT_UNITS) { edit { copy(minWeightUnit = it) } }
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                FormTextField(form.maxWeight, { edit { copy(maxWeight = it) } }, Modifier.weight(1f), placeholder = stringRes(Res.string.market_to), keyboardOptions = keyboard)
                MarketUnitPicker(form.maxWeightUnit, ShippingForm.WEIGHT_UNITS) { edit { copy(maxWeightUnit = it) } }
            }
        }
        LabeledField(Res.string.market_shipping_per_weight, helper = stringRes(Res.string.market_shipping_per_weight_help)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FormTextField(
                    form.pricePerWeight,
                    { edit { copy(pricePerWeight = it) } },
                    Modifier.weight(1f),
                    suffix = "${marketCurrencyLabel(form.rateCurrency ?: form.currency)} /",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                MarketUnitPicker(form.rateUnit, ShippingForm.WEIGHT_UNITS) { edit { copy(rateUnit = it) } }
            }
        }
    }
}

@Composable
private fun durationUnitName(unit: String) =
    stringRes(
        when (unit) {
            "H" -> Res.string.market_unit_hours
            "W" -> Res.string.market_unit_weeks
            else -> Res.string.market_unit_days
        },
    )

@Composable
private fun CountriesField(
    countries: List<String>,
    onChange: (List<String>) -> Unit,
) {
    var isPicking by remember { mutableStateOf(false) }
    LabeledField(Res.string.market_shipping_countries) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            countries.forEach { code ->
                InputChip(
                    selected = false,
                    onClick = { onChange(countries - code) },
                    label = { Text(countryDisplayName(code)) },
                    trailingIcon = { Icon(MaterialSymbols.Close, contentDescription = stringRes(Res.string.remove), modifier = Modifier.size(18.dp)) },
                )
            }
            ComposerButton(stringRes(Res.string.market_add_countries), onClick = { isPicking = true }, icon = MaterialSymbols.Add)
        }
    }
    if (isPicking) {
        CountryPickerDialog(
            selected = countries,
            onToggle = { onChange(if (it in countries) countries - it else countries + it) },
            onDismiss = { isPicking = false },
        )
    }
}
