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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.PriceInput
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.PublishResult
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.SellerActions
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ShopCatalog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.VariantMatrix
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.isOffSale
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.market_delete_product
import com.vitorpamplona.amethyst.commons.resources.market_delete_product_body
import com.vitorpamplona.amethyst.commons.resources.market_duplicate
import com.vitorpamplona.amethyst.commons.resources.market_edit_product
import com.vitorpamplona.amethyst.commons.resources.market_inactive_copy_left
import com.vitorpamplona.amethyst.commons.resources.market_inactive_copy_left_body
import com.vitorpamplona.amethyst.commons.resources.market_mark_available
import com.vitorpamplona.amethyst.commons.resources.market_mark_sold
import com.vitorpamplona.amethyst.commons.resources.market_more_actions
import com.vitorpamplona.amethyst.commons.resources.market_publish_failed
import com.vitorpamplona.amethyst.commons.resources.market_publish_failed_body
import com.vitorpamplona.amethyst.commons.resources.market_publish_partly
import com.vitorpamplona.amethyst.commons.resources.market_publish_partly_body
import com.vitorpamplona.amethyst.commons.resources.market_publish_partly_other_body
import com.vitorpamplona.amethyst.commons.resources.market_put_on_sale
import com.vitorpamplona.amethyst.commons.resources.market_still_off_sale
import com.vitorpamplona.amethyst.commons.resources.market_still_off_sale_body
import com.vitorpamplona.amethyst.commons.resources.market_still_on_sale
import com.vitorpamplona.amethyst.commons.resources.market_still_on_sale_body
import com.vitorpamplona.amethyst.commons.resources.market_stock_help
import com.vitorpamplona.amethyst.commons.resources.market_stock_not_counted
import com.vitorpamplona.amethyst.commons.resources.market_take_off_sale
import com.vitorpamplona.amethyst.commons.resources.market_unnamed_product
import com.vitorpamplona.amethyst.commons.resources.market_update_stock
import com.vitorpamplona.amethyst.commons.resources.quick_action_delete
import com.vitorpamplona.amethyst.commons.resources.save
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionDialog
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionRow
import com.vitorpamplona.amethyst.commons.ui.components.M3ActionSection
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.elements.NoteAction
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.tags.StatusTag

/** What a seller does to a listing of theirs, one tap away wherever it shows. */
private class ListingActions(
    val listing: ClassifiedsEvent,
    val accountViewModel: AccountViewModel,
    val nav: INav,
) {
    private val account get() = accountViewModel.account

    fun edit() = nav.nav(Route.EditProduct(listing.address()))

    fun duplicate() = nav.nav(Route.EditProduct(listing.address(), duplicate = true))

    fun setStatus(status: StatusTag.STATUS) = change { setStatus(listing, variations, status) }

    private val variations get() = ShopCatalog.variationsOf(listing)

    /** The inactive copies of the product and its variations. */
    private fun copies() = ShopCatalog.inactive(listing.pubKey).filter { it.dTag() == listing.dTag() || VariantMatrix.isVariationOf(it.listing(), listing) }

    /** The listing itself, unless all there is of it is an inactive copy. */
    private fun published() = listOfNotNull(ShopCatalog.listing(listing.address())) + variations

    fun isInactive() = copies().any { it.dTag() == listing.dTag() } && ShopCatalog.listing(listing.address())?.isOffSale() != false

    fun takeOffSale() =
        accountViewModel.launchSigner {
            val result = SellerActions.of(account).deactivate(published(), copies())
            if (!result.isComplete) accountViewModel.toastManager.toast(Res.string.market_still_on_sale, Res.string.market_still_on_sale_body, result.failed.joinToString(", "))
        }

    fun putOnSale() =
        accountViewModel.launchSigner {
            val result = SellerActions.of(account).activate(published(), copies())
            when {
                result.failed.isNotEmpty() -> accountViewModel.toastManager.toast(Res.string.market_still_off_sale, Res.string.market_still_off_sale_body, result.failed.joinToString(", "))
                !result.isComplete -> accountViewModel.toastManager.toast(Res.string.market_inactive_copy_left, Res.string.market_inactive_copy_left_body)
            }
        }

    fun setStock(counts: Map<ClassifiedsEvent, Long?>) =
        accountViewModel.launchSigner {
            val seller = SellerActions.of(account)
            counts.forEach { (item, count) -> seller.setStock(item, count) }
        }

    fun delete() = accountViewModel.deleteProduct(listing)

    private fun change(action: suspend SellerActions.() -> PublishResult) =
        accountViewModel.launchSigner {
            val result = SellerActions.of(account).action()
            if (!result.isComplete) accountViewModel.toastPublishProblem(result)
        }
}

/** Says what of a product did not go out, by name, and that trying again finishes it. */
fun AccountViewModel.toastPublishProblem(result: PublishResult) =
    when {
        result.listing == null -> toastManager.toast(Res.string.market_publish_failed, Res.string.market_publish_failed_body)
        result.failed.isNotEmpty() -> toastManager.toast(Res.string.market_publish_partly, Res.string.market_publish_partly_body, result.failed.joinToString(", "))
        else -> toastManager.toast(Res.string.market_publish_partly, Res.string.market_publish_partly_other_body)
    }

private fun ClassifiedsEvent.isSold() = status() == StatusTag.STATUS.SOLD.value

private fun sellLabel(
    isInactive: Boolean,
    isSold: Boolean,
) = when {
    isInactive -> Res.string.market_put_on_sale
    isSold -> Res.string.market_mark_available
    else -> Res.string.market_mark_sold
}

private fun ListingActions.toggleSale(
    isInactive: Boolean,
    isSold: Boolean,
) = when {
    isInactive -> putOnSale()
    isSold -> setStatus(StatusTag.STATUS.ACTIVE)
    else -> setStatus(StatusTag.STATUS.SOLD)
}

/** The seller's entries of a listing's note menu; deleting is the menu's own. */
@Composable
fun ownListingNoteActions(
    listing: ClassifiedsEvent,
    accountViewModel: AccountViewModel,
    nav: INav,
    onDismiss: () -> Unit,
): List<NoteAction> {
    val actions = remember(listing) { ListingActions(listing, accountViewModel, nav) }
    val isSold = listing.isSold()
    val isInactive = remember(listing) { actions.isInactive() }
    return listOf(
        NoteAction(MaterialSymbols.Edit, stringRes(Res.string.market_edit_product)) {
            actions.edit()
            onDismiss()
        },
        NoteAction(MaterialSymbols.CheckCircle, stringRes(sellLabel(isInactive, isSold))) {
            actions.toggleSale(isInactive, isSold)
            onDismiss()
        },
        NoteAction(MaterialSymbols.ContentCopy, stringRes(Res.string.market_duplicate)) {
            actions.duplicate()
            onDismiss()
        },
    )
}

/** The seller's buttons on their own listing's page. */
@Composable
fun OwnListingActions(
    listing: ClassifiedsEvent,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val actions = remember(listing) { ListingActions(listing, accountViewModel, nav) }
    var isMenuOpen by remember { mutableStateOf(false) }
    FlowRow(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FilledTonalButton(onClick = actions::edit) { Text(stringRes(Res.string.market_edit_product)) }
        val isSold = listing.isSold()
        val isInactive = remember(listing) { actions.isInactive() }
        OutlinedButton(onClick = { actions.toggleSale(isInactive, isSold) }) { Text(stringRes(sellLabel(isInactive, isSold))) }
        OutlinedButton(onClick = { isMenuOpen = true }) { Text(stringRes(Res.string.market_more_actions)) }
    }
    if (isMenuOpen) ListingActionsDialog(listing, accountViewModel, nav) { isMenuOpen = false }
}

/** Every seller action on one listing: edit, sold, stock, hide, duplicate, delete. */
@Composable
fun ListingActionsDialog(
    listing: ClassifiedsEvent,
    accountViewModel: AccountViewModel,
    nav: INav,
    onDismiss: () -> Unit,
) {
    val actions = remember(listing) { ListingActions(listing, accountViewModel, nav) }
    val isPublished = remember(listing) { ShopCatalog.listing(listing.address()) != null }
    val isInactive = remember(listing) { actions.isInactive() }
    var step by remember { mutableStateOf(Step.MENU) }

    fun done(action: () -> Unit) {
        onDismiss()
        action()
    }
    when (step) {
        Step.MENU -> {
            M3ActionDialog(title = listing.title().orEmpty().ifBlank { stringRes(Res.string.market_unnamed_product) }, onDismiss = onDismiss) {
                M3ActionSection {
                    val isSold = listing.isSold()
                    M3ActionRow(MaterialSymbols.CheckCircle, stringRes(sellLabel(isInactive, isSold))) { done { actions.toggleSale(isInactive, isSold) } }
                    if (isPublished) {
                        M3ActionRow(MaterialSymbols.Edit, stringRes(Res.string.market_edit_product)) { done(actions::edit) }
                        M3ActionRow(MaterialSymbols.Checklist, stringRes(Res.string.market_update_stock)) { step = Step.STOCK }
                        if (!isInactive) {
                            M3ActionRow(MaterialSymbols.VisibilityOff, stringRes(Res.string.market_take_off_sale)) { done(actions::takeOffSale) }
                        }
                        M3ActionRow(MaterialSymbols.ContentCopy, stringRes(Res.string.market_duplicate)) { done(actions::duplicate) }
                    }
                }
                M3ActionSection {
                    M3ActionRow(MaterialSymbols.Delete, stringRes(Res.string.quick_action_delete), isDestructive = true) { step = Step.DELETE }
                }
            }
        }

        Step.STOCK -> {
            StockDialog(listing, onDismiss, actions::setStock)
        }

        Step.DELETE -> {
            MarketDeleteDialog(
                title = stringRes(Res.string.market_delete_product),
                body = stringRes(Res.string.market_delete_product_body),
                onConfirm = actions::delete,
                onDismiss = onDismiss,
            )
        }
    }
}

private enum class Step { MENU, STOCK, DELETE }

/** How many are left, one field for each variation of a product sold in options. */
@Composable
private fun StockDialog(
    listing: ClassifiedsEvent,
    onDismiss: () -> Unit,
    onSave: (Map<ClassifiedsEvent, Long?>) -> Unit,
) {
    val items = remember(listing) { ShopCatalog.variationsOf(listing).ifEmpty { listOf(listing) } }
    var typed by remember { mutableStateOf(items.associate { it.dTag() to it.stock()?.toString().orEmpty() }) }
    val isValid = typed.values.all { it.isBlank() || PriceInput.count(it) != null }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringRes(Res.string.market_update_stock)) },
        text = {
            Column(Modifier.keyboardVerticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringRes(Res.string.market_stock_help), style = MaterialTheme.typography.bodySmall)
                items.forEach { item ->
                    val value = typed[item.dTag()].orEmpty()
                    if (items.size > 1) Text(item.title().orEmpty(), style = MaterialTheme.typography.labelLarge)
                    FormTextField(
                        value = value,
                        onValueChange = { typed = typed + (item.dTag() to it) },
                        placeholder = stringRes(Res.string.market_stock_not_counted),
                        isError = value.isNotBlank() && PriceInput.count(value) == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = isValid,
                onClick = {
                    val changed = items.associateWith { PriceInput.count(typed[it.dTag()].orEmpty()) }.filter { (item, count) -> item.stock() != count }
                    onDismiss()
                    if (changed.isNotEmpty()) onSave(changed)
                },
            ) { Text(stringRes(Res.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringRes(Res.string.cancel)) } },
    )
}
