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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.wallet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.back
import com.vitorpamplona.amethyst.commons.resources.reload_mint_retry
import com.vitorpamplona.amethyst.commons.resources.reload_mint_section_from
import com.vitorpamplona.amethyst.commons.resources.topup_mint_amount_label
import com.vitorpamplona.amethyst.commons.resources.topup_mint_confirm
import com.vitorpamplona.amethyst.commons.resources.topup_mint_title
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenColumn
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.components.util.setText
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.wallet.ReloadSource
import com.vitorpamplona.amethyst.commons.wallet.TopUpMintViewModel
import com.vitorpamplona.amethyst.commons.wallet.TopUpStatus
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopUpMintScreen(
    mintUrl: String,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val viewModel: TopUpMintViewModel = rememberViewModel { TopUpMintViewModel() }
    LaunchedEffect(mintUrl) { viewModel.init(accountViewModel, mintUrl) }

    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()

    var amountText by remember(mintUrl) { mutableStateOf("") }

    if (ui.status is TopUpStatus.Done) {
        LaunchedEffect(Unit) { nav.popBack() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringRes(Res.string.topup_mint_title)) },
                navigationIcon = {
                    if (nav.canPop()) {
                        IconButton(onClick = { nav.popBack() }) {
                            Icon(
                                symbol = MaterialSymbols.AutoMirrored.ArrowBack,
                                contentDescription = stringRes(Res.string.back),
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        FormScreenColumn(
            modifier =
                Modifier
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .imePaddingSafe(),
        ) {
            // ── Header: the mint we're topping up + its current balance ────
            MintBalanceCard(mintUrl = ui.targetMint, balanceSats = ui.targetBalanceSats)

            // ── Amount to add ─────────────────────────────────────────────
            FormSection(Res.string.topup_mint_amount_label) {
                SatsAmountField(
                    value = amountText,
                    onValueChange = { digits ->
                        amountText = digits
                        viewModel.setAmount(digits.toLongOrNull() ?: 0L)
                    },
                )
            }

            // ── Funds from ────────────────────────────────────────────────
            FormSection(Res.string.reload_mint_section_from) {
                SourceList(
                    sources = ui.sources,
                    selected = ui.selectedSource,
                    onSelect = { viewModel.selectSource(it) },
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (val status = ui.status) {
                    is TopUpStatus.Working -> {
                        LinearProgressIndicator(progress = { status.progress }, modifier = Modifier.fillMaxWidth())
                        Text(status.step, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.placeholderText)
                    }

                    is TopUpStatus.AwaitingInvoice -> {
                        AwaitingInvoice(onCopy = { scope.launch { clipboard.setText(status.invoice) } })
                    }

                    is TopUpStatus.Failed -> {
                        Text(status.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                        Button(onClick = { viewModel.confirm() }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringRes(Res.string.reload_mint_retry))
                        }
                    }

                    else -> {
                        val source = ui.selectedSource
                        val enabled =
                            ui.amountSats > 0 &&
                                (
                                    source is ReloadSource.LightningWallet ||
                                        source is ReloadSource.LightningExternal ||
                                        (source is ReloadSource.Mint && source.canCover)
                                )
                        Button(
                            onClick = { viewModel.confirm() },
                            enabled = enabled,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringRes(Res.string.topup_mint_confirm))
                        }
                    }
                }
            }
        }
    }
}
