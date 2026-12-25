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
package com.vitorpamplona.amethyst.commons.ui.actions.paymentTargets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.paymentTargets.PaymentTargetsViewModel
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.add
import com.vitorpamplona.amethyst.commons.resources.delete_payment_target
import com.vitorpamplona.amethyst.commons.resources.no_payment_targets_message
import com.vitorpamplona.amethyst.commons.resources.payment_target_authority
import com.vitorpamplona.amethyst.commons.resources.payment_target_network
import com.vitorpamplona.amethyst.commons.resources.payment_targets
import com.vitorpamplona.amethyst.commons.resources.payment_targets_explainer
import com.vitorpamplona.amethyst.commons.resources.payment_targets_section_explainer
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormControlRow
import com.vitorpamplona.amethyst.commons.ui.components.FormDivider
import com.vitorpamplona.amethyst.commons.ui.components.FormDividerIconIndent
import com.vitorpamplona.amethyst.commons.ui.components.FormFieldSpacing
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
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.ButtonBorder
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nipA3PaymentTargets.PaymentTarget

@Composable
fun PaymentTargetsScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val viewModel: PaymentTargetsViewModel = rememberViewModel { PaymentTargetsViewModel() }
    viewModel.init(accountViewModel)

    LaunchedEffect(key1 = accountViewModel) {
        viewModel.load()
    }

    PaymentTargetsScaffold(viewModel) {
        nav.popBack()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaymentTargetsScaffold(
    viewModel: PaymentTargetsViewModel,
    onClose: () -> Unit,
) {
    Scaffold(
        topBar = {
            SavingTopBar(
                titleRes = Res.string.payment_targets,
                onCancel = {
                    viewModel.refresh()
                    onClose()
                },
                onPost = {
                    viewModel.savePaymentTargets()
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
            PaymentTargetsBody(viewModel)
        }
    }
}

/**
 * The published addresses in a card, one row per network with a delete button, and the fields
 * that add the next one. The one-line intro says they are public.
 */
@Composable
fun PaymentTargetsBody(viewModel: PaymentTargetsViewModel) {
    val targets by viewModel.paymentTargets.collectAsStateWithLifecycle()

    FormScreenColumn {
        FormSection {
            Text(
                text = stringRes(id = Res.string.payment_targets_explainer),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.grayText,
            )

            FormCard {
                if (targets.isEmpty()) {
                    Text(
                        text = stringRes(id = Res.string.no_payment_targets_message),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.grayText,
                        modifier = Modifier.padding(FormRowPadding),
                    )
                } else {
                    targets.forEachIndexed { index, target ->
                        if (index > 0) FormDivider(FormDividerIconIndent)
                        PaymentTargetEntry(target = target, onDelete = { viewModel.removeTarget(target) })
                    }
                }
            }
        }

        PaymentTargetAddField { type, authority ->
            viewModel.addTarget(type, authority)
        }
    }
}

/** The icon of a payment network: the common ones get their own, the rest a coin. */
private fun networkSymbol(type: String): MaterialSymbol =
    when (type.trim().lowercase()) {
        "bitcoin", "btc", "onchain" -> MaterialSymbols.CurrencyBitcoin
        "lightning", "ln", "lnurl", "bolt11", "bolt12" -> MaterialSymbols.Bolt
        else -> MaterialSymbols.Paid
    }

@Composable
fun PaymentTargetEntry(
    target: PaymentTarget,
    onDelete: () -> Unit,
) {
    FormControlRow(
        title = target.type.replaceFirstChar(Char::titlecase),
        subtitle = target.authority,
        icon = networkSymbol(target.type),
    ) {
        IconButton(onClick = onDelete) {
            Icon(
                symbol = MaterialSymbols.Delete,
                contentDescription = stringRes(id = Res.string.delete_payment_target),
                tint = MaterialTheme.colorScheme.grayText,
            )
        }
    }
}

/** A network and an address; Add (or Done on the address) hands both to [onAdd] and clears them. */
@Composable
fun PaymentTargetAddField(onAdd: (type: String, authority: String) -> Unit) {
    var type by remember { mutableStateOf("") }
    var authority by remember { mutableStateOf("") }
    val isValid = type.trim().isNotEmpty() && authority.trim().isNotEmpty()

    val submit: () -> Unit = {
        if (isValid) {
            onAdd(type, authority)
            type = ""
            authority = ""
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(FormFieldSpacing)) {
        LabeledField(Res.string.payment_target_network, info = stringRes(Res.string.payment_targets_section_explainer)) {
            FormTextField(
                value = type,
                onValueChange = { type = it },
                placeholder = "bitcoin",
                leadingIcon = networkSymbol(type),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Next),
            )
        }

        LabeledField(Res.string.payment_target_authority) {
            FormTextField(
                value = authority,
                onValueChange = { authority = it },
                placeholder = "bc1q\u2026",
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
            )
        }

        FilledTonalButton(
            onClick = submit,
            enabled = isValid,
            shape = ButtonBorder,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(symbol = MaterialSymbols.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(text = stringRes(id = Res.string.add), modifier = Modifier.padding(start = 8.dp))
        }
    }
}
