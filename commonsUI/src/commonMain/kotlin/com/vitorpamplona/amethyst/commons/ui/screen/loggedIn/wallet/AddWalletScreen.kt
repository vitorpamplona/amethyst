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

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.back
import com.vitorpamplona.amethyst.commons.resources.wallet_add_cashu_title
import com.vitorpamplona.amethyst.commons.resources.wallet_add_choose_type
import com.vitorpamplona.amethyst.commons.resources.wallet_add_clink_title
import com.vitorpamplona.amethyst.commons.resources.wallet_add_nwc_title
import com.vitorpamplona.amethyst.commons.resources.wallet_custody_budget
import com.vitorpamplona.amethyst.commons.resources.wallet_custody_linked
import com.vitorpamplona.amethyst.commons.resources.wallet_custody_mint
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.visual.CapabilityStrip
import com.vitorpamplona.amethyst.commons.ui.components.visual.Consequence
import com.vitorpamplona.amethyst.commons.ui.components.visual.PaymentRail
import com.vitorpamplona.amethyst.commons.ui.components.visual.RailCapabilities
import com.vitorpamplona.amethyst.commons.ui.components.visual.RailMark
import com.vitorpamplona.amethyst.commons.ui.components.visual.TonedPill
import com.vitorpamplona.amethyst.commons.ui.components.visual.VisualTone
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppPlatform
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/**
 * Wallet-type chooser. Each card routes to a dedicated setup screen for the
 * selected wallet kind.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddWalletScreen(
    @Suppress("UNUSED_PARAMETER") accountViewModel: AccountViewModel,
    nav: INav,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringRes(Res.string.wallet_add_choose_type)) },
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
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            WalletTypeCard(
                rail = PaymentRail.NWC,
                title = stringRes(Res.string.wallet_add_nwc_title),
                // The money stays in your own Lightning wallet; Amethyst only gets a remote.
                custody = Consequence(MaterialSymbols.Link, stringRes(Res.string.wallet_custody_linked), VisualTone.GOOD),
                capabilities = RailCapabilities.NWC,
                // Replace the chooser in the back stack rather than stacking
                // the form on top: once the user picks a wallet type, the
                // chooser has done its job. Without this, completing the
                // add-wallet form pops back to the chooser, which is a
                // pointless dead end.
                onClick = { nav.popUpTo(Route.WalletAddNwc(), Route.WalletAdd::class) },
            )
            if (LocalAppPlatform.current.offersInAppWallets) {
                WalletTypeCard(
                    rail = PaymentRail.CASHU,
                    title = stringRes(Res.string.wallet_add_cashu_title),
                    // Ecash is a claim on the mint, which holds the sats.
                    custody = Consequence(MaterialSymbols.AccountBalance, stringRes(Res.string.wallet_custody_mint), VisualTone.WARN),
                    capabilities = RailCapabilities.CASHU,
                    // Route through the find-or-create wizard, not straight to the
                    // mint manager: a portable NIP-60 wallet may already exist on
                    // relays, and creating one here would clobber it (kind:17375 is
                    // replaceable). The wizard offers "create new" when none is found.
                    onClick = { nav.popUpTo(Route.CashuWalletWizard, Route.WalletAdd::class) },
                )
            }
            WalletTypeCard(
                rail = PaymentRail.CLINK,
                title = stringRes(Res.string.wallet_add_clink_title),
                // Someone else's wallet lets you spend up to a budget.
                custody = Consequence(MaterialSymbols.Handshake, stringRes(Res.string.wallet_custody_budget), VisualTone.NEUTRAL),
                capabilities = RailCapabilities.CLINK_DEBIT,
                onClick = { nav.popUpTo(Route.WalletAddClinkDebit(), Route.WalletAdd::class) },
            )
        }
    }
}

@Composable
private fun WalletTypeCard(
    rail: PaymentRail,
    title: String,
    custody: Consequence,
    capabilities: RailCapabilities,
    onClick: () -> Unit,
) {
    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        WalletTypeCardContent(rail = rail, title = title, custody = custody, capabilities = capabilities)
    }
}

/**
 * One wallet kind: its rail mark, its name, where the money lives (a toned chip) and what it can
 * do (the capability strip), instead of a sentence for each.
 */
@Composable
private fun WalletTypeCardContent(
    rail: PaymentRail,
    title: String,
    custody: Consequence,
    capabilities: RailCapabilities,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RailMark(rail = rail, size = 32.dp)
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(6.dp))
            TonedPill(symbol = custody.symbol, label = custody.label, tone = custody.tone)
            Spacer(modifier = Modifier.height(6.dp))
            CapabilityStrip(capabilities)
        }
        Spacer(modifier = Modifier.width(8.dp))
        Icon(
            symbol = MaterialSymbols.AutoMirrored.ArrowForward,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Spacer(modifier = Modifier.height(4.dp))
}
