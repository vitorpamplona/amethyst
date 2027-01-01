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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.CollectionEditorViewModel
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.MyShopViewModel
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.classifieds_title
import com.vitorpamplona.amethyst.commons.resources.market_add_picture
import com.vitorpamplona.amethyst.commons.resources.market_collection_name_example
import com.vitorpamplona.amethyst.commons.resources.market_collection_shipping_help
import com.vitorpamplona.amethyst.commons.resources.market_delete_collection
import com.vitorpamplona.amethyst.commons.resources.market_delete_collection_body
import com.vitorpamplona.amethyst.commons.resources.market_edit_collection
import com.vitorpamplona.amethyst.commons.resources.market_new_collection
import com.vitorpamplona.amethyst.commons.resources.market_no_products
import com.vitorpamplona.amethyst.commons.resources.market_not_on_this_device
import com.vitorpamplona.amethyst.commons.resources.market_picture
import com.vitorpamplona.amethyst.commons.resources.market_products
import com.vitorpamplona.amethyst.commons.resources.market_publish_failed_body
import com.vitorpamplona.amethyst.commons.resources.market_save_failed
import com.vitorpamplona.amethyst.commons.resources.market_shipping_options
import com.vitorpamplona.amethyst.commons.resources.market_summary
import com.vitorpamplona.amethyst.commons.resources.market_unnamed_product
import com.vitorpamplona.amethyst.commons.resources.open_markets_unnamed_shipping_option
import com.vitorpamplona.amethyst.commons.resources.remove
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.GallerySelectSingle
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormCheckboxRow
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerButton
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.text.onUiThread
import com.vitorpamplona.amethyst.commons.ui.uploads.uploadToDefaultServer
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.coroutines.launch

/** Creates a product collection, or edits the user's own [dTag]. */
@Composable
fun ProductCollectionEditorScreen(
    dTag: String?,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val vm = rememberViewModel { CollectionEditorViewModel(accountViewModel.account) }
    val shop = rememberViewModel { MyShopViewModel(accountViewModel.account) }
    LaunchedEffect(vm, dTag) { dTag?.let { vm.open(it) } }
    var isDeleting by remember { mutableStateOf(false) }

    MarketEditorScaffold(
        title = if (dTag == null) Res.string.market_new_collection else Res.string.market_edit_collection,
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
        CollectionPicture(vm, accountViewModel)
        MarketTextField(
            Res.string.classifieds_title,
            vm.form.title,
            { vm.form = vm.form.copy(title = it) },
            placeholder = stringRes(Res.string.market_collection_name_example),
        )
        MarketTextField(Res.string.market_summary, vm.form.summary, { vm.form = vm.form.copy(summary = it) })
        CollectionProducts(vm, shop)
        CollectionShipping(vm, shop)
        if (dTag != null) {
            TextButton(onClick = { isDeleting = true }) {
                Text(stringRes(Res.string.market_delete_collection), color = MaterialTheme.colorScheme.error)
            }
        }
    }

    if (isDeleting) {
        MarketDeleteDialog(
            title = stringRes(Res.string.market_delete_collection),
            body = stringRes(Res.string.market_delete_collection_body),
            onConfirm = {
                vm.current()?.let { accountViewModel.delete(LocalCache.getOrCreateNote(it)) }
                nav.popBack()
            },
            onDismiss = { isDeleting = false },
        )
    }
}

@Composable
private fun CollectionPicture(
    vm: CollectionEditorViewModel,
    accountViewModel: AccountViewModel,
) {
    val url = vm.form.image
    var isPicking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    if (isPicking) {
        GallerySelectSingle(imagesOnly = true) { picked ->
            isPicking = false
            if (picked != null) {
                scope.launch {
                    vm.isUploading = true
                    try {
                        uploadToDefaultServer(picked, accountViewModel.account, accountViewModel.mediaUploader, onError = accountViewModel.toastManager::toast)
                            ?.let { vm.form = vm.form.copy(image = it) }
                    } finally {
                        // Also when the screen is left: it takes the upload with it.
                        vm.isUploading = false
                    }
                }
            }
        }
    }
    LabeledField(Res.string.market_picture) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            MarketThumbnail(url.ifBlank { null }, 96.dp)
            if (vm.isUploading) {
                CircularProgressIndicator(Modifier.size(28.dp))
            } else {
                ComposerButton(stringRes(Res.string.market_add_picture), onClick = { isPicking = true }, icon = MaterialSymbols.AddPhotoAlternate)
                if (url.isNotBlank()) {
                    IconButton(onClick = { vm.form = vm.form.copy(image = "") }) {
                        Icon(MaterialSymbols.Close, contentDescription = stringRes(Res.string.remove), modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun CollectionProducts(
    vm: CollectionEditorViewModel,
    shop: MyShopViewModel,
) {
    val products by shop.products.collectAsStateWithLifecycle()
    val own = products.map { it.listing.address() }
    // Another seller's, or one this device doesn't hold: kept, and shown so it can be taken out.
    val others = vm.form.products.filter { it !in own }
    LabeledField(Res.string.market_products) {
        if (products.isEmpty() && others.isEmpty()) {
            Text(stringRes(Res.string.market_no_products), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            FormCard {
                products.forEach { product ->
                    val address = product.listing.address()
                    FormCheckboxRow(
                        title =
                            product.listing
                                .title()
                                .orEmpty()
                                .ifBlank { stringRes(Res.string.market_unnamed_product) },
                        checked = address in vm.form.products,
                        onCheckedChange = { vm.toggleProduct(address) },
                    )
                }
                others.forEach { address ->
                    FormCheckboxRow(
                        title = address.dTag,
                        subtitle = stringRes(Res.string.market_not_on_this_device),
                        checked = true,
                        onCheckedChange = { vm.toggleProduct(address) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CollectionShipping(
    vm: CollectionEditorViewModel,
    shop: MyShopViewModel,
) {
    val options by shop.shippingOptions.collectAsStateWithLifecycle()
    if (options.isEmpty()) return
    LabeledField(Res.string.market_shipping_options, helper = stringRes(Res.string.market_collection_shipping_help)) {
        FormCard {
            options.forEach { option ->
                val address = option.address()
                FormCheckboxRow(
                    title = option.title().orEmpty().ifBlank { stringRes(Res.string.open_markets_unnamed_shipping_option) },
                    subtitle = shippingSummary(option),
                    checked = address in vm.form.shipping,
                    onCheckedChange = { vm.toggleShipping(address) },
                )
            }
        }
    }
}
