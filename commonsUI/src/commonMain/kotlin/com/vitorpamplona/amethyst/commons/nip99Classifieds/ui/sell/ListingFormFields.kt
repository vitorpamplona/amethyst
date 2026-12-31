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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.nip15Marketplace.marketCurrencyLabel
import com.vitorpamplona.amethyst.commons.nip99Classifieds.MarketCategory
import com.vitorpamplona.amethyst.commons.nip99Classifieds.countriesSummary
import com.vitorpamplona.amethyst.commons.nip99Classifieds.countryCodes
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.BillingFrequency
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ListingForm
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ListingProblem
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.MyShopViewModel
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.PriceInput
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ShippingChoice
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.SpecRow
import com.vitorpamplona.amethyst.commons.nip99Classifieds.shippingCost
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.shippingCostText
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.shippingServiceText
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.classifieds_category
import com.vitorpamplona.amethyst.commons.resources.classifieds_condition
import com.vitorpamplona.amethyst.commons.resources.classifieds_condition_fair
import com.vitorpamplona.amethyst.commons.resources.classifieds_condition_fair_explainer
import com.vitorpamplona.amethyst.commons.resources.classifieds_condition_good
import com.vitorpamplona.amethyst.commons.resources.classifieds_condition_good_explainer
import com.vitorpamplona.amethyst.commons.resources.classifieds_condition_like_new
import com.vitorpamplona.amethyst.commons.resources.classifieds_condition_like_new_explainer
import com.vitorpamplona.amethyst.commons.resources.classifieds_condition_new
import com.vitorpamplona.amethyst.commons.resources.classifieds_condition_new_explainer
import com.vitorpamplona.amethyst.commons.resources.classifieds_location
import com.vitorpamplona.amethyst.commons.resources.classifieds_location_placeholder
import com.vitorpamplona.amethyst.commons.resources.classifieds_title
import com.vitorpamplona.amethyst.commons.resources.market_add_picture
import com.vitorpamplona.amethyst.commons.resources.market_add_spec
import com.vitorpamplona.amethyst.commons.resources.market_collections
import com.vitorpamplona.amethyst.commons.resources.market_digital_help
import com.vitorpamplona.amethyst.commons.resources.market_dimensions
import com.vitorpamplona.amethyst.commons.resources.market_dimensions_wrong
import com.vitorpamplona.amethyst.commons.resources.market_frequency
import com.vitorpamplona.amethyst.commons.resources.market_frequency_once
import com.vitorpamplona.amethyst.commons.resources.market_group_details
import com.vitorpamplona.amethyst.commons.resources.market_group_details_help
import com.vitorpamplona.amethyst.commons.resources.market_group_organize
import com.vitorpamplona.amethyst.commons.resources.market_group_organize_help
import com.vitorpamplona.amethyst.commons.resources.market_group_shipping
import com.vitorpamplona.amethyst.commons.resources.market_group_shipping_help
import com.vitorpamplona.amethyst.commons.resources.market_height
import com.vitorpamplona.amethyst.commons.resources.market_length
import com.vitorpamplona.amethyst.commons.resources.market_new_collection
import com.vitorpamplona.amethyst.commons.resources.market_new_shipping_option
import com.vitorpamplona.amethyst.commons.resources.market_no_category
import com.vitorpamplona.amethyst.commons.resources.market_no_condition
import com.vitorpamplona.amethyst.commons.resources.market_not_a_number
import com.vitorpamplona.amethyst.commons.resources.market_not_on_this_device
import com.vitorpamplona.amethyst.commons.resources.market_physical
import com.vitorpamplona.amethyst.commons.resources.market_physical_help
import com.vitorpamplona.amethyst.commons.resources.market_picture_make_first
import com.vitorpamplona.amethyst.commons.resources.market_picture_options
import com.vitorpamplona.amethyst.commons.resources.market_pictures
import com.vitorpamplona.amethyst.commons.resources.market_pictures_help
import com.vitorpamplona.amethyst.commons.resources.market_pictures_order_help
import com.vitorpamplona.amethyst.commons.resources.market_price
import com.vitorpamplona.amethyst.commons.resources.market_price_not_a_number
import com.vitorpamplona.amethyst.commons.resources.market_price_shared
import com.vitorpamplona.amethyst.commons.resources.market_shipping_extra
import com.vitorpamplona.amethyst.commons.resources.market_shipping_extra_help
import com.vitorpamplona.amethyst.commons.resources.market_shipping_none_yet
import com.vitorpamplona.amethyst.commons.resources.market_shipping_options_chosen
import com.vitorpamplona.amethyst.commons.resources.market_spec_name
import com.vitorpamplona.amethyst.commons.resources.market_spec_value
import com.vitorpamplona.amethyst.commons.resources.market_specs
import com.vitorpamplona.amethyst.commons.resources.market_specs_help
import com.vitorpamplona.amethyst.commons.resources.market_specs_incomplete
import com.vitorpamplona.amethyst.commons.resources.market_stock
import com.vitorpamplona.amethyst.commons.resources.market_stock_help
import com.vitorpamplona.amethyst.commons.resources.market_stock_not_counted
import com.vitorpamplona.amethyst.commons.resources.market_stock_wrong
import com.vitorpamplona.amethyst.commons.resources.market_summary
import com.vitorpamplona.amethyst.commons.resources.market_summary_help
import com.vitorpamplona.amethyst.commons.resources.market_title_example
import com.vitorpamplona.amethyst.commons.resources.market_topics
import com.vitorpamplona.amethyst.commons.resources.market_topics_help
import com.vitorpamplona.amethyst.commons.resources.market_variation_of_product
import com.vitorpamplona.amethyst.commons.resources.market_visibility
import com.vitorpamplona.amethyst.commons.resources.market_visibility_hidden
import com.vitorpamplona.amethyst.commons.resources.market_visibility_hidden_help
import com.vitorpamplona.amethyst.commons.resources.market_visibility_on_sale
import com.vitorpamplona.amethyst.commons.resources.market_visibility_on_sale_help
import com.vitorpamplona.amethyst.commons.resources.market_visibility_pre_order_help
import com.vitorpamplona.amethyst.commons.resources.market_weight
import com.vitorpamplona.amethyst.commons.resources.market_width
import com.vitorpamplona.amethyst.commons.resources.open_markets_collection
import com.vitorpamplona.amethyst.commons.resources.open_markets_digital
import com.vitorpamplona.amethyst.commons.resources.open_markets_status_pre_order
import com.vitorpamplona.amethyst.commons.resources.open_markets_unnamed_shipping_option
import com.vitorpamplona.amethyst.commons.resources.remove
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.GallerySelectSingle
import com.vitorpamplona.amethyst.commons.ui.components.FormCheckboxRow
import com.vitorpamplona.amethyst.commons.ui.components.FormRadioRow
import com.vitorpamplona.amethyst.commons.ui.components.FormSpinnerField
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.RoundedDropdownMenu
import com.vitorpamplona.amethyst.commons.ui.components.RoundedMenuItemModifier
import com.vitorpamplona.amethyst.commons.ui.components.RoundedMenuSection
import com.vitorpamplona.amethyst.commons.ui.components.TitleExplainer
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerButton
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerChoiceRow
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerChoiceTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerHelpText
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.discover.nip99Classifieds.NewProductViewModel
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.any
import com.vitorpamplona.quartz.nip99Classifieds.ProductImageMeta
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent
import com.vitorpamplona.quartz.nip99Classifieds.tags.ConditionTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.ProductFormat
import com.vitorpamplona.quartz.nip99Classifieds.tags.VisibilityTag
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import org.jetbrains.compose.resources.StringResource

/**
 * The listing form. What every product needs comes first (pictures, title, price, and the
 * description right under it, in [description]); the rest is folded into groups that open when
 * something in them is set.
 */
@Composable
fun ListingFormFields(
    vm: NewProductViewModel,
    accountViewModel: AccountViewModel,
    nav: INav,
    description: @Composable () -> Unit,
) {
    val shop = rememberViewModel { MyShopViewModel(accountViewModel.account) }
    val form = vm.form

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (form.parent != null) ComposerHelpText(stringRes(Res.string.market_variation_of_product), icon = MaterialSymbols.Info)
        PicturesField(vm)
        MarketTextField(
            label = Res.string.classifieds_title,
            value = form.title,
            onValueChange = { vm.edit { copy(title = it) } },
            placeholder = stringRes(Res.string.market_title_example),
        )
        MarketPriceField(
            label = Res.string.market_price,
            price = form.price,
            currency = form.currency,
            onPriceChange = { vm.edit { copy(price = it) } },
            onCurrencyChange = { vm.edit { copy(currency = it) } },
            helper = if (form.hasOptions) stringRes(Res.string.market_price_shared) else null,
            isUnfixed = form.isPriceUnfixed,
        )
        description()
        DetailsGroup(vm)
        if (form.parent == null) VariantsGroup(vm)
        ShippingGroup(vm, shop, nav)
        OrganizeGroup(vm, shop, nav)
    }
}

@Composable
private fun PicturesField(vm: NewProductViewModel) {
    var isPicking by remember { mutableStateOf(false) }
    val pictures = vm.form.pictures
    if (isPicking) {
        GallerySelectSingle(imagesOnly = true) { picked ->
            isPicking = false
            picked?.let { vm.selectImage(persistentListOf(it)) }
        }
    }
    LabeledField(
        Res.string.market_pictures,
        helper = stringRes(if (pictures.isEmpty()) Res.string.market_pictures_help else Res.string.market_pictures_order_help),
    ) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(pictures, key = { it.url }) { picture ->
                PictureTile(
                    picture = picture,
                    isFirst = picture == pictures.first(),
                    onMakeFirst = { vm.edit { copy(pictures = listOf(picture) + (this.pictures - picture)) } },
                    onRemove = { vm.edit { copy(pictures = this.pictures - picture) } },
                )
            }
            item {
                Box(
                    Modifier
                        .size(96.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable(enabled = !vm.mediaUploadTracker.isUploading, role = Role.Button) { isPicking = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        MaterialSymbols.AddPhotoAlternate,
                        contentDescription = stringRes(Res.string.market_add_picture),
                        modifier = Modifier.size(28.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun PictureTile(
    picture: ProductImageMeta,
    isFirst: Boolean,
    onMakeFirst: () -> Unit,
    onRemove: () -> Unit,
) {
    var isMenuOpen by remember { mutableStateOf(false) }
    Box {
        MarketThumbnail(
            picture.url,
            96.dp,
            Modifier.clickable(role = Role.Button, onClickLabel = stringRes(Res.string.market_picture_options)) { isMenuOpen = true },
            description = picture.alt ?: stringRes(Res.string.market_pictures),
        )
        RoundedDropdownMenu(expanded = isMenuOpen, onDismissRequest = { isMenuOpen = false }) {
            RoundedMenuSection {
                if (!isFirst) {
                    DropdownMenuItem(
                        text = { Text(stringRes(Res.string.market_picture_make_first)) },
                        onClick = {
                            isMenuOpen = false
                            onMakeFirst()
                        },
                        modifier = RoundedMenuItemModifier,
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringRes(Res.string.remove)) },
                    onClick = {
                        isMenuOpen = false
                        onRemove()
                    },
                    modifier = RoundedMenuItemModifier,
                )
            }
        }
    }
}

private fun ListingForm.usesDetails() =
    category != null || condition != null || summary.isNotBlank() || stock.isNotBlank() || specs.isNotEmpty() || weight.isNotBlank() ||
        length.isNotBlank() || width.isNotBlank() || height.isNotBlank() || frequency != null || format == ProductFormat.DIGITAL

@Composable
private fun DetailsGroup(vm: NewProductViewModel) {
    val form = vm.form
    val category = form.category?.label()
    MarketFormGroup(
        icon = MaterialSymbols.Tune,
        title = Res.string.market_group_details,
        summary = category ?: stringRes(Res.string.market_group_details_help),
        isUsed = form.usesDetails(),
    ) {
        ComposerChoiceRow {
            ComposerChoiceTile(
                title = stringRes(Res.string.market_physical),
                detail = stringRes(Res.string.market_physical_help),
                selected = form.format == ProductFormat.PHYSICAL,
                onClick = { vm.edit { copy(format = ProductFormat.PHYSICAL) } },
                modifier = Modifier.weight(1f),
            )
            ComposerChoiceTile(
                title = stringRes(Res.string.open_markets_digital),
                detail = stringRes(Res.string.market_digital_help),
                selected = form.format == ProductFormat.DIGITAL,
                onClick = { vm.edit { copy(format = ProductFormat.DIGITAL) } },
                modifier = Modifier.weight(1f),
            )
        }
        MarketOptionalSpinner(
            label = Res.string.classifieds_category,
            current = form.category,
            none = stringRes(Res.string.market_no_category),
            options = MarketCategory.entries.map { it to TitleExplainer(it.label()) },
            onChange = { vm.edit { copy(category = it) } },
        )
        MarketOptionalSpinner(
            label = Res.string.classifieds_condition,
            current = form.condition,
            none = stringRes(Res.string.market_no_condition),
            options =
                listOf(
                    ConditionTag.CONDITION.NEW to TitleExplainer(stringRes(Res.string.classifieds_condition_new), stringRes(Res.string.classifieds_condition_new_explainer)),
                    ConditionTag.CONDITION.USED_LIKE_NEW to TitleExplainer(stringRes(Res.string.classifieds_condition_like_new), stringRes(Res.string.classifieds_condition_like_new_explainer)),
                    ConditionTag.CONDITION.USED_GOOD to TitleExplainer(stringRes(Res.string.classifieds_condition_good), stringRes(Res.string.classifieds_condition_good_explainer)),
                    ConditionTag.CONDITION.USED_FAIR to TitleExplainer(stringRes(Res.string.classifieds_condition_fair), stringRes(Res.string.classifieds_condition_fair_explainer)),
                ),
            onChange = { vm.edit { copy(condition = it) } },
        )
        if (!form.hasOptions) {
            MarketTextField(
                label = Res.string.market_stock,
                value = form.stock,
                onValueChange = { vm.edit { copy(stock = it) } },
                placeholder = stringRes(Res.string.market_stock_not_counted),
                helper = stringRes(Res.string.market_stock_help),
                error = if (form.stock.isNotBlank() && PriceInput.count(form.stock) == null) stringRes(Res.string.market_stock_wrong) else null,
                isNumber = true,
            )
        }
        val frequency = BillingFrequency.of(form.frequency)
        MarketOptionalSpinner(
            label = Res.string.market_frequency,
            current = frequency,
            none = stringRes(Res.string.market_frequency_once),
            options = BillingFrequency.entries.map { it to TitleExplainer(it.label()) },
            onChange = { vm.edit { copy(frequency = it?.code) } },
            unknown = form.frequency.takeIf { frequency == null },
        )
        MarketTextField(
            label = Res.string.market_summary,
            value = form.summary,
            onValueChange = { vm.edit { copy(summary = it) } },
            helper = stringRes(Res.string.market_summary_help),
        )
        SpecsField(form.specs) { vm.edit { copy(specs = it) } }
        if (form.format != ProductFormat.DIGITAL) PackageFields(vm)
    }
}

@Composable
private fun SpecsField(
    specs: List<SpecRow>,
    onChange: (List<SpecRow>) -> Unit,
) {
    val isIncomplete = specs.any { !it.isBlank() && !it.isComplete() }
    LabeledField(
        Res.string.market_specs,
        helper = stringRes(if (isIncomplete) Res.string.market_specs_incomplete else Res.string.market_specs_help),
        isError = isIncomplete,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            specs.forEachIndexed { index, spec ->
                fun replace(row: SpecRow) = onChange(specs.toMutableList().also { it[index] = row })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    FormTextField(spec.name, { replace(spec.copy(name = it)) }, Modifier.weight(1f), placeholder = stringRes(Res.string.market_spec_name))
                    FormTextField(spec.value, { replace(spec.copy(value = it)) }, Modifier.weight(1f), placeholder = stringRes(Res.string.market_spec_value))
                    IconButton(onClick = { onChange(specs.filterIndexed { at, _ -> at != index }) }) {
                        Icon(MaterialSymbols.Close, contentDescription = stringRes(Res.string.remove), modifier = Modifier.size(20.dp))
                    }
                }
            }
            ComposerButton(stringRes(Res.string.market_add_spec), onClick = { onChange(specs + SpecRow()) }, icon = MaterialSymbols.Add)
        }
    }
}

private val WEIGHT_UNITS = listOf("g", "kg", "oz", "lb")
private val SIZE_UNITS = listOf("mm", "cm", "m", "in")

@Composable
private fun PackageFields(vm: NewProductViewModel) {
    val form = vm.form
    val problems = form.problems()
    LabeledField(
        Res.string.market_weight,
        helper = if (ListingProblem.BAD_WEIGHT in problems) stringRes(Res.string.market_not_a_number) else null,
        isError = ListingProblem.BAD_WEIGHT in problems,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FormTextField(
                form.weight,
                { vm.edit { copy(weight = it) } },
                Modifier.weight(1f),
                isError = ListingProblem.BAD_WEIGHT in problems,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            MarketUnitPicker(form.weightUnit, WEIGHT_UNITS) { vm.edit { copy(weightUnit = it) } }
        }
    }
    LabeledField(
        Res.string.market_dimensions,
        helper = if (ListingProblem.BAD_DIMENSIONS in problems) stringRes(Res.string.market_dimensions_wrong) else null,
        isError = ListingProblem.BAD_DIMENSIONS in problems,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            FormTextField(form.length, { vm.edit { copy(length = it) } }, Modifier.weight(1f), placeholder = stringRes(Res.string.market_length), keyboardOptions = keyboard)
            FormTextField(form.width, { vm.edit { copy(width = it) } }, Modifier.weight(1f), placeholder = stringRes(Res.string.market_width), keyboardOptions = keyboard)
            FormTextField(form.height, { vm.edit { copy(height = it) } }, Modifier.weight(1f), placeholder = stringRes(Res.string.market_height), keyboardOptions = keyboard)
            MarketUnitPicker(form.sizeUnit, SIZE_UNITS) { vm.edit { copy(sizeUnit = it) } }
        }
    }
}

/** A unit beside its number; one another app wrote is kept among [units]. */
@Composable
fun MarketUnitPicker(
    unit: String,
    units: List<String>,
    onChange: (String) -> Unit,
) {
    val choices = remember(unit, units) { (units + unit).distinct() }
    FormSpinnerField(
        placeholder = unit,
        options = remember(choices) { choices.map { TitleExplainer(it) }.toImmutableList() },
        onSelect = { onChange(choices[it]) },
        modifier = Modifier.width(100.dp),
    )
}

@Composable
private fun ShippingGroup(
    vm: NewProductViewModel,
    shop: MyShopViewModel,
    nav: INav,
) {
    val form = vm.form
    if (form.format == ProductFormat.DIGITAL) return
    val options by shop.shippingOptions.collectAsStateWithLifecycle()
    // One deleted since, or another seller's, still shows: the listing names it until it is unticked.
    val gone = form.shipping.map { it.address }.filter { address -> options.none { it.address() == address } }
    MarketFormGroup(
        icon = MaterialSymbols.MoveToInbox,
        title = Res.string.market_group_shipping,
        summary =
            if (form.shipping.isEmpty()) {
                stringRes(Res.string.market_group_shipping_help)
            } else {
                pluralStringRes(Res.plurals.market_shipping_options_chosen, form.shipping.size, form.shipping.size)
            },
        isUsed = form.shipping.isNotEmpty(),
    ) {
        if (options.isEmpty() && gone.isEmpty()) ComposerHelpText(stringRes(Res.string.market_shipping_none_yet), icon = MaterialSymbols.Info)
        options.forEach { option ->
            ShippingChoiceRow(
                title = option.title().orEmpty().ifBlank { stringRes(Res.string.open_markets_unnamed_shipping_option) },
                subtitle = shippingSummary(option),
                address = option.address(),
                form = form,
                onChange = { vm.edit { copy(shipping = it) } },
            )
        }
        gone.forEach { address ->
            ShippingChoiceRow(address.dTag, stringRes(Res.string.market_not_on_this_device), address, form) { vm.edit { copy(shipping = it) } }
        }
        ComposerButton(stringRes(Res.string.market_new_shipping_option), onClick = { nav.nav(Route.EditShippingOption()) }, icon = MaterialSymbols.Add)
    }
}

/** "4.50 EUR · Standard". */
@Composable
fun shippingSummary(option: ShippingOptionEvent): String {
    val cost = shippingCost(option.price(), null, null)?.let { shippingCostText(it) }
    return listOfNotNull(cost, shippingServiceText(option.service()), countriesSummary(option.countryCodes())).joinToString(" · ")
}

@Composable
private fun ShippingChoiceRow(
    title: String,
    subtitle: String,
    address: Address,
    form: ListingForm,
    onChange: (List<ShippingChoice>) -> Unit,
) {
    val choice = form.shipping.firstOrNull { it.address == address }
    Column {
        FormCheckboxRow(
            title = title,
            subtitle = subtitle,
            checked = choice != null,
            onCheckedChange = { isOn -> onChange(if (isOn) form.shipping + ShippingChoice(address) else form.shipping.filter { it.address != address }) },
        )
        if (choice != null) {
            MarketTextField(
                label = Res.string.market_shipping_extra,
                value = choice.extraCost,
                onValueChange = { typed -> onChange(form.shipping.map { if (it.address == address) it.copy(extraCost = typed) else it }) },
                modifier = Modifier.padding(start = 16.dp),
                placeholder = "0",
                helper = stringRes(Res.string.market_shipping_extra_help),
                error = if (choice.extraCost.isNotBlank() && PriceInput.problem(choice.extraCost, form.currency) != null) stringRes(Res.string.market_price_not_a_number) else null,
                isNumber = true,
                suffix = marketCurrencyLabel(form.currency),
            )
        }
    }
}

@Composable
private fun OrganizeGroup(
    vm: NewProductViewModel,
    shop: MyShopViewModel,
    nav: INav,
) {
    val form = vm.form
    val collections by shop.collections.collectAsStateWithLifecycle()
    MarketFormGroup(
        icon = MaterialSymbols.CollectionsBookmark,
        title = Res.string.market_group_organize,
        summary = stringRes(Res.string.market_group_organize_help),
        isUsed = form.collections.isNotEmpty() || form.topics.isNotBlank() || form.location.isNotBlank() || form.visibility != VisibilityTag.VISIBILITY.ON_SALE,
    ) {
        MarketTextField(
            label = Res.string.classifieds_location,
            value = form.location,
            onValueChange = { vm.edit { copy(location = it) } },
            placeholder = stringRes(Res.string.classifieds_location_placeholder),
        )
        MarketTextField(
            label = Res.string.market_topics,
            value = form.topics,
            onValueChange = { vm.edit { copy(topics = it) } },
            helper = stringRes(Res.string.market_topics_help),
        )
        LabeledField(Res.string.market_visibility) {
            Column(Modifier.selectableGroup()) {
                VisibilityRow(vm, VisibilityTag.VISIBILITY.ON_SALE, Res.string.market_visibility_on_sale, Res.string.market_visibility_on_sale_help)
                VisibilityRow(vm, VisibilityTag.VISIBILITY.PRE_ORDER, Res.string.open_markets_status_pre_order, Res.string.market_visibility_pre_order_help)
                VisibilityRow(vm, VisibilityTag.VISIBILITY.HIDDEN, Res.string.market_visibility_hidden, Res.string.market_visibility_hidden_help)
            }
        }
        if (form.parent == null) {
            LabeledField(Res.string.market_collections) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    collections.forEach { collection ->
                        val address = collection.address()
                        FormCheckboxRow(
                            title = collection.title().orEmpty().ifBlank { stringRes(Res.string.open_markets_collection) },
                            checked = address in form.collections,
                            onCheckedChange = { isOn -> vm.edit { copy(collections = if (isOn) this.collections + address else this.collections - address) } },
                        )
                    }
                    ComposerButton(stringRes(Res.string.market_new_collection), onClick = { nav.nav(Route.EditProductCollection()) }, icon = MaterialSymbols.Add)
                }
            }
        }
    }
}

@Composable
private fun VisibilityRow(
    vm: NewProductViewModel,
    visibility: VisibilityTag.VISIBILITY,
    title: StringResource,
    help: StringResource,
) = FormRadioRow(
    title = stringRes(title),
    subtitle = stringRes(help),
    selected = vm.form.visibility == visibility,
    onClick = { vm.edit { copy(visibility = visibility) } },
)
