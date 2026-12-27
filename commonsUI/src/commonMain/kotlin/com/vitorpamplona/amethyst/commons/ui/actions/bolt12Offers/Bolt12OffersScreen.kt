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
package com.vitorpamplona.amethyst.commons.ui.actions.bolt12Offers

import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.bolt12Offers.Bolt12OffersViewModel
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.add
import com.vitorpamplona.amethyst.commons.resources.bolt12_lightning_offer
import com.vitorpamplona.amethyst.commons.resources.bolt12_offers
import com.vitorpamplona.amethyst.commons.resources.bolt12_offers_section_explainer
import com.vitorpamplona.amethyst.commons.resources.delete_bolt12_offer
import com.vitorpamplona.amethyst.commons.resources.invalid_bolt12_offer
import com.vitorpamplona.amethyst.commons.resources.no_bolt12_offers_message
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormControlRow
import com.vitorpamplona.amethyst.commons.ui.components.FormDivider
import com.vitorpamplona.amethyst.commons.ui.components.FormDividerIconIndent
import com.vitorpamplona.amethyst.commons.ui.components.FormRowPadding
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenColumn
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.SavingTopBar
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.profile.header.abbreviateBolt12Offer
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

@Composable
fun Bolt12OffersScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val viewModel: Bolt12OffersViewModel = rememberViewModel { Bolt12OffersViewModel() }
    viewModel.init(accountViewModel)

    LaunchedEffect(key1 = accountViewModel) {
        viewModel.load()
    }

    Bolt12OffersScaffold(viewModel) {
        nav.popBack()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Bolt12OffersScaffold(
    viewModel: Bolt12OffersViewModel,
    onClose: () -> Unit,
) {
    Scaffold(
        topBar = {
            SavingTopBar(
                titleRes = Res.string.bolt12_offers,
                onCancel = {
                    viewModel.refresh()
                    onClose()
                },
                onPost = {
                    viewModel.saveOffers()
                    onClose()
                },
            )
        },
    ) { padding ->
        Surface(
            modifier =
                Modifier
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .imePaddingSafe(),
        ) {
            Bolt12OffersBody(viewModel)
        }
    }
}

/**
 * The offers already on the profile, in a card with a delete button each, and the field that
 * adds the next one. The one-line intro says they are public, since anyone can read them.
 */
@Composable
fun Bolt12OffersBody(viewModel: Bolt12OffersViewModel) {
    val offers by viewModel.offers.collectAsStateWithLifecycle()

    FormScreenColumn {
        FormSection {
            Text(
                text = stringRes(Res.string.bolt12_offers_section_explainer),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.grayText,
            )

            FormCard {
                if (offers.isEmpty()) {
                    Text(
                        text = stringRes(Res.string.no_bolt12_offers_message),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.grayText,
                        modifier = Modifier.padding(FormRowPadding),
                    )
                } else {
                    offers.forEachIndexed { index, offer ->
                        if (index > 0) FormDivider(FormDividerIconIndent)
                        Bolt12OfferEntry(offer = offer, onDelete = { viewModel.removeOffer(offer) })
                    }
                }
            }

            Bolt12OfferAddField { raw -> viewModel.addOffer(raw) }
        }
    }
}

@Composable
fun Bolt12OfferEntry(
    offer: String,
    onDelete: () -> Unit,
) {
    FormControlRow(
        title = abbreviateBolt12Offer(offer),
        icon = MaterialSymbols.Bolt,
    ) {
        IconButton(onClick = onDelete) {
            Icon(
                symbol = MaterialSymbols.Delete,
                contentDescription = stringRes(id = Res.string.delete_bolt12_offer),
                tint = MaterialTheme.colorScheme.grayText,
            )
        }
    }
}

/** Takes an `lno1…` offer; [onAdd] says whether it parsed, and a bad one turns the field red. */
@Composable
fun Bolt12OfferAddField(onAdd: (raw: String) -> Boolean) {
    var offer by remember { mutableStateOf("") }
    var isError by remember { mutableStateOf(false) }

    val canAdd = offer.isNotBlank()
    val submit: () -> Unit = {
        if (canAdd) {
            if (onAdd(offer)) {
                offer = ""
                isError = false
            } else {
                isError = true
            }
        }
    }

    LabeledField(
        label = Res.string.bolt12_lightning_offer,
        helper = if (isError) stringRes(Res.string.invalid_bolt12_offer) else null,
        isError = isError,
    ) {
        FormTextField(
            value = offer,
            onValueChange = {
                offer = it
                isError = false
            },
            placeholder = "lno1\u2026",
            leadingIcon = MaterialSymbols.Bolt,
            isError = isError,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            trailingIcon = {
                IconButton(onClick = submit, enabled = canAdd) {
                    Icon(
                        symbol = MaterialSymbols.Add,
                        contentDescription = stringRes(Res.string.add),
                        tint = if (canAdd) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.grayText,
                    )
                }
            },
        )
    }
}
