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

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.hashtags.Cashu
import com.vitorpamplona.amethyst.commons.hashtags.CustomHashTagIcons
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.back
import com.vitorpamplona.amethyst.commons.resources.reload_mint_available
import com.vitorpamplona.amethyst.commons.resources.reload_mint_awaiting_payment
import com.vitorpamplona.amethyst.commons.resources.reload_mint_confirm
import com.vitorpamplona.amethyst.commons.resources.reload_mint_copy_invoice
import com.vitorpamplona.amethyst.commons.resources.reload_mint_funded
import com.vitorpamplona.amethyst.commons.resources.reload_mint_lightning_desc
import com.vitorpamplona.amethyst.commons.resources.reload_mint_needs_more
import com.vitorpamplona.amethyst.commons.resources.reload_mint_not_enough
import com.vitorpamplona.amethyst.commons.resources.reload_mint_pay_lightning
import com.vitorpamplona.amethyst.commons.resources.reload_mint_recipient_fallback
import com.vitorpamplona.amethyst.commons.resources.reload_mint_retry
import com.vitorpamplona.amethyst.commons.resources.reload_mint_sats_amount
import com.vitorpamplona.amethyst.commons.resources.reload_mint_section_from
import com.vitorpamplona.amethyst.commons.resources.reload_mint_section_to
import com.vitorpamplona.amethyst.commons.resources.reload_mint_send_confirm
import com.vitorpamplona.amethyst.commons.resources.reload_mint_summary
import com.vitorpamplona.amethyst.commons.resources.reload_mint_summary_funded
import com.vitorpamplona.amethyst.commons.resources.reload_mint_title
import com.vitorpamplona.amethyst.commons.resources.reload_mint_topup_label
import com.vitorpamplona.amethyst.commons.resources.sats
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormDivider
import com.vitorpamplona.amethyst.commons.ui.components.FormDividerIconIndent
import com.vitorpamplona.amethyst.commons.ui.components.FormRadioRow
import com.vitorpamplona.amethyst.commons.ui.components.FormRowPadding
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenColumn
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.components.util.setText
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.UserPicture
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText
import com.vitorpamplona.amethyst.commons.util.showAmount
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.wallet.ReloadMintRequest
import com.vitorpamplona.amethyst.commons.wallet.ReloadMintViewModel
import com.vitorpamplona.amethyst.commons.wallet.ReloadSource
import com.vitorpamplona.amethyst.commons.wallet.ReloadStatus
import com.vitorpamplona.quartz.utils.BigDecimal
import kotlinx.coroutines.launch
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Stash the pending nutzap and open the Reload Mint screen. Called from the zap
 * picker when the user taps an underfunded (NEEDS_RELOAD) cashu logo.
 */
@OptIn(ExperimentalUuidApi::class)
fun navigateToReloadMint(
    accountViewModel: AccountViewModel,
    nav: INav,
    baseNote: Note,
    amountSats: Long,
) {
    val uid = Uuid.random().toString()
    accountViewModel.tempReloadRequestCache.put(uid, ReloadMintRequest(baseNote, amountSats))
    nav.nav(Route.ReloadMint(uid))
}

internal fun shortMint(url: String): String = url.removePrefix("https://").removePrefix("http://").removeSuffix("/")

fun sats(value: Long): String = showAmount(BigDecimal(value))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReloadMintScreen(
    requestId: String,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val request = remember(requestId) { accountViewModel.tempReloadRequestCache.get(requestId) }

    // The cache entry can be gone after process death — nothing to fund, pop.
    if (request == null) {
        LaunchedEffect(Unit) { nav.popBack() }
        return
    }

    val viewModel: ReloadMintViewModel = rememberViewModel { ReloadMintViewModel() }
    LaunchedEffect(requestId) { viewModel.init(accountViewModel, request) }

    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()

    // Local source-of-truth for the editable top-up field. The send amount is
    // fixed; the top-up defaults to the shortfall the VM computes once the wallet
    // has loaded, and every edit is pushed back so the VM recomputes sources/fees.
    var topUpText by remember(requestId) { mutableStateOf("") }
    var topUpSeeded by remember(requestId) { mutableStateOf(false) }
    LaunchedEffect(ui.topUpSats) {
        if (!topUpSeeded && ui.topUpSats > 0L) {
            topUpText = ui.topUpSats.toString()
            topUpSeeded = true
        }
    }

    if (ui.status is ReloadStatus.Done) {
        LaunchedEffect(Unit) { nav.popBack() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringRes(Res.string.reload_mint_title)) },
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
            // ── Header: you → cashu zap → recipient ────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                UserPicture(
                    userHex = accountViewModel.account.userProfile().pubkeyHex,
                    size = 54.dp,
                    accountViewModel = accountViewModel,
                    nav = nav,
                )
                Spacer(Modifier.width(14.dp))
                Icon(
                    imageVector = CustomHashTagIcons.Cashu,
                    contentDescription = null,
                    modifier = Modifier.size(26.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(6.dp))
                // The amount we're about to zap, shown along the flow.
                Text(
                    text = stringRes(Res.string.reload_mint_sats_amount, sats(ui.sendSats)),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(6.dp))
                Icon(
                    symbol = MaterialSymbols.AutoMirrored.ArrowForward,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(14.dp))
                UserPicture(
                    userHex = ui.recipient,
                    size = 54.dp,
                    accountViewModel = accountViewModel,
                    nav = nav,
                )
            }

            // ── Destination ───────────────────────────────────────────────
            FormSection(Res.string.reload_mint_section_to) {
                if (ui.targetOptions.size > 1) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ui.targetOptions.forEach { mint ->
                            FilterChip(
                                selected = mint == ui.selectedTarget,
                                onClick = { viewModel.selectTarget(mint) },
                                label = { Text(shortMint(mint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            )
                        }
                    }
                }
                val targetBalance = ui.balances.firstOrNull { it.mintUrl == ui.selectedTarget }?.balanceSats ?: 0L
                MintBalanceCard(mintUrl = ui.selectedTarget, balanceSats = targetBalance) {
                    Text(
                        text =
                            if (ui.shortfallSats > 0) {
                                stringRes(Res.string.reload_mint_needs_more, sats(ui.shortfallSats))
                            } else {
                                stringRes(Res.string.reload_mint_funded)
                            },
                        color =
                            if (ui.shortfallSats > 0) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.placeholderText
                            },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            // ── Top-up amount + funds from (only when the target is short) ──
            if (ui.shortfallSats > 0L) {
                FormSection(Res.string.reload_mint_topup_label) {
                    SatsAmountField(
                        value = topUpText,
                        onValueChange = { digits ->
                            topUpText = digits
                            viewModel.setTopUp(digits.toLongOrNull() ?: 0L)
                        },
                    )
                }

                FormSection(Res.string.reload_mint_section_from) {
                    SourceList(
                        sources = ui.sources,
                        selected = ui.selectedSource,
                        onSelect = { viewModel.selectSource(it) },
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // ── Summary: what we top up and who we zap ─────────────────
                val recipientName = ui.recipientName.ifBlank { stringRes(Res.string.reload_mint_recipient_fallback) }
                Text(
                    text =
                        if (ui.shortfallSats > 0) {
                            stringRes(
                                Res.string.reload_mint_summary,
                                sats(maxOf(ui.topUpSats, ui.shortfallSats)),
                                shortMint(ui.selectedTarget),
                                recipientName,
                                sats(ui.sendSats),
                                sats(ui.estFeeSats),
                            )
                        } else {
                            stringRes(Res.string.reload_mint_summary_funded, recipientName, sats(ui.sendSats), shortMint(ui.selectedTarget))
                        },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                when (val status = ui.status) {
                    is ReloadStatus.Working -> {
                        LinearProgressIndicator(progress = { status.progress }, modifier = Modifier.fillMaxWidth())
                        Text(status.step, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.placeholderText)
                    }

                    is ReloadStatus.AwaitingInvoice -> {
                        AwaitingInvoice(onCopy = { scope.launch { clipboard.setText(status.invoice) } })
                    }

                    is ReloadStatus.Failed -> {
                        Text(status.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                        Button(onClick = { viewModel.confirm() }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringRes(Res.string.reload_mint_retry))
                        }
                    }

                    else -> {
                        val source = ui.selectedSource
                        val enabled =
                            ui.sendSats > 0 &&
                                (
                                    ui.shortfallSats == 0L ||
                                        source is ReloadSource.LightningWallet ||
                                        source is ReloadSource.LightningExternal ||
                                        (source is ReloadSource.Mint && source.canCover)
                                )
                        Button(
                            onClick = { viewModel.confirm() },
                            enabled = enabled,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringRes(if (ui.shortfallSats > 0) Res.string.reload_mint_confirm else Res.string.reload_mint_send_confirm))
                        }
                    }
                }
            }
        }
    }
}

/**
 * The mint being funded, in a tonal card: the Cashu mark, the short mint URL
 * over its balance, and an optional [trailing] status ("needs 21 sat more").
 * Shared by the Reload and Top-up screens.
 */
@Composable
internal fun MintBalanceCard(
    mintUrl: String,
    balanceSats: Long,
    trailing: @Composable (() -> Unit)? = null,
) {
    FormCard {
        Row(
            modifier = Modifier.fillMaxWidth().padding(FormRowPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                modifier =
                    Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = CustomHashTagIcons.Cashu,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = shortMint(mintUrl),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringRes(Res.string.reload_mint_available, sats(balanceSats)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            trailing?.invoke()
        }
    }
}

/**
 * A whole-sats amount: digits only (capped at 12), the numeric keyboard and a
 * gray "sats" suffix. [onValueChange] receives the filtered digits.
 */
@Composable
internal fun SatsAmountField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    FormTextField(
        value = value,
        onValueChange = { input -> onValueChange(input.filter { it.isDigit() }.take(12)) },
        modifier = modifier,
        placeholder = "21000",
        textStyle = MaterialTheme.typography.titleMedium,
        suffix = stringRes(Res.string.sats),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
}

/** The funding sources as radio rows in one tonal card. */
@Composable
internal fun SourceList(
    sources: List<ReloadSource>,
    selected: ReloadSource?,
    onSelect: (ReloadSource) -> Unit,
) {
    FormCard(Modifier.selectableGroup()) {
        sources.forEachIndexed { index, source ->
            if (index > 0) FormDivider(FormDividerIconIndent)
            SourceRow(
                source = source,
                selected = source == selected,
                onSelect = { onSelect(source) },
            )
        }
    }
}

/** "Waiting for payment…" with a spinner, and the button that copies the invoice. */
@Composable
internal fun AwaitingInvoice(onCopy: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        Text(stringRes(Res.string.reload_mint_awaiting_payment), style = MaterialTheme.typography.bodyMedium)
    }
    OutlinedButton(
        onClick = onCopy,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Icon(MaterialSymbols.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringRes(Res.string.reload_mint_copy_invoice))
    }
}

@Composable
internal fun SourceRow(
    source: ReloadSource,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    val enabled =
        when (source) {
            is ReloadSource.Mint -> source.canCover
            is ReloadSource.LightningWallet -> true
            ReloadSource.LightningExternal -> true
        }
    val title =
        when (source) {
            is ReloadSource.Mint -> shortMint(source.mintUrl)
            is ReloadSource.LightningWallet -> source.name
            ReloadSource.LightningExternal -> stringRes(Res.string.reload_mint_pay_lightning)
        }
    val subtitle =
        when (source) {
            is ReloadSource.Mint -> {
                if (source.canCover) {
                    stringRes(Res.string.reload_mint_available, sats(source.balanceSats))
                } else {
                    stringRes(Res.string.reload_mint_not_enough)
                }
            }

            is ReloadSource.LightningWallet -> {
                stringRes(Res.string.reload_mint_lightning_desc)
            }

            ReloadSource.LightningExternal -> {
                stringRes(Res.string.reload_mint_lightning_desc)
            }
        }
    val icon =
        when (source) {
            is ReloadSource.Mint -> MaterialSymbols.Paid
            is ReloadSource.LightningWallet -> MaterialSymbols.AccountBalanceWallet
            ReloadSource.LightningExternal -> MaterialSymbols.Bolt
        }

    FormRadioRow(
        title = title,
        subtitle = subtitle,
        icon = icon,
        selected = selected,
        enabled = enabled,
        onClick = onSelect,
    )
}
