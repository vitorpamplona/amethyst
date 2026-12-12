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
package com.vitorpamplona.amethyst.commons.ui.components.visual

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.brand.PaymentBrandIcons
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.rail_cap_balance
import com.vitorpamplona.amethyst.commons.resources.rail_cap_history
import com.vitorpamplona.amethyst.commons.resources.rail_cap_missing
import com.vitorpamplona.amethyst.commons.resources.rail_cap_nutzaps
import com.vitorpamplona.amethyst.commons.resources.wallet_receive
import com.vitorpamplona.amethyst.commons.resources.wallet_send
import com.vitorpamplona.amethyst.commons.ui.components.HoverTooltip
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.BitcoinOrange
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText
import org.jetbrains.compose.resources.StringResource
import androidx.compose.material3.Icon as M3Icon

/**
 * The ways money moves in the app. Each rail has exactly one mark ([RailMark]), used on wallet
 * cards, the add-wallet chooser, Send Payment's "Receive on" and "Pay from" chips and the
 * profile's payment chips, so a Cashu wallet never looks like two different things.
 */
enum class PaymentRail {
    /** A Lightning address (LNURL-pay) of a recipient. */
    LIGHTNING,

    /** Nostr Wallet Connect. */
    NWC,

    /** CLINK offers and debits. */
    CLINK,

    /** NIP-60 ecash. */
    CASHU,

    /** The Taproot wallet derived from the Nostr key. */
    ONCHAIN,

    /** Hands the invoice to another wallet app on this device. */
    EXTERNAL,
}

/**
 * A rail's mark: the brand's own full-colour logo where it has one (NWC, CLINK, Cashu), else a
 * glyph on a coin of the rail's colour (Lightning, on-chain), or the hand-off glyph.
 */
@Composable
fun RailMark(
    rail: PaymentRail,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    contentDescription: String? = null,
) {
    when (rail) {
        PaymentRail.NWC -> {
            BrandMark(PaymentBrandIcons.Nwc, size, contentDescription, modifier)
        }

        PaymentRail.CLINK -> {
            BrandMark(PaymentBrandIcons.Clink, size, contentDescription, modifier)
        }

        PaymentRail.CASHU -> {
            BrandMark(PaymentBrandIcons.Cashu, size, contentDescription, modifier)
        }

        PaymentRail.LIGHTNING -> {
            CoinMark(MaterialSymbols.Bolt, BitcoinOrange, size, contentDescription, modifier)
        }

        PaymentRail.ONCHAIN -> {
            CoinMark(MaterialSymbols.CurrencyBitcoin, BitcoinOrange, size, contentDescription, modifier)
        }

        PaymentRail.EXTERNAL -> {
            Icon(
                symbol = MaterialSymbols.AutoMirrored.OpenInNew,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = modifier.size(size),
            )
        }
    }
}

@Composable
private fun BrandMark(
    icon: ImageVector,
    size: Dp,
    contentDescription: String?,
    modifier: Modifier,
) {
    M3Icon(
        imageVector = icon,
        contentDescription = contentDescription,
        // Brand marks carry their own colours.
        tint = Color.Unspecified,
        modifier = modifier.size(size),
    )
}

@Composable
private fun CoinMark(
    symbol: MaterialSymbol,
    color: Color,
    size: Dp,
    contentDescription: String?,
    modifier: Modifier,
) {
    Box(
        modifier =
            modifier
                .size(size)
                .clip(CircleShape)
                .background(color)
                .then(if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Icon(symbol = symbol, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.64f))
    }
}

/** One thing a wallet can do. */
enum class RailCapability(
    val symbol: MaterialSymbol,
    val label: StringResource,
) {
    SEND(MaterialSymbols.ArrowUpward, Res.string.wallet_send),
    RECEIVE(MaterialSymbols.ArrowDownward, Res.string.wallet_receive),
    BALANCE(MaterialSymbols.AccountBalanceWallet, Res.string.rail_cap_balance),
    HISTORY(MaterialSymbols.History, Res.string.rail_cap_history),
    NUTZAPS(MaterialSymbols.Toll, Res.string.rail_cap_nutzaps),
}

@Immutable
data class RailCapabilities(
    val supported: Set<RailCapability>,
    val shown: List<RailCapability> = BASIC,
) {
    companion object {
        val BASIC = listOf(RailCapability.SEND, RailCapability.RECEIVE, RailCapability.BALANCE, RailCapability.HISTORY)
        val WITH_NUTZAPS = BASIC + RailCapability.NUTZAPS

        val NWC = RailCapabilities(BASIC.toSet())
        val CLINK_DEBIT = RailCapabilities(setOf(RailCapability.SEND))
        val CASHU = RailCapabilities(WITH_NUTZAPS.toSet(), WITH_NUTZAPS)
        val ONCHAIN = RailCapabilities(BASIC.toSet())
        val EXTERNAL = RailCapabilities(setOf(RailCapability.SEND))
    }
}

/**
 * What a wallet can do, as a strip of small glyphs: send, receive, balance, history (and nutzaps
 * for Cashu), dimmed where it can't. Replaces "Spend only — no balance or history" sentences.
 * Each glyph names itself on hover and to a screen reader.
 */
@Composable
fun CapabilityStrip(
    capabilities: RailCapabilities,
    modifier: Modifier = Modifier,
) {
    val on = MaterialTheme.colorScheme.onSurfaceVariant
    val off = MaterialTheme.colorScheme.placeholderText.copy(alpha = 0.45f)
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        capabilities.shown.forEach { capability ->
            val can = capability in capabilities.supported
            val label = stringRes(capability.label)
            val description = if (can) label else stringRes(Res.string.rail_cap_missing, label)
            HoverTooltip(text = description) {
                Box(
                    modifier =
                        Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(if (can) on.copy(alpha = 0.10f) else Color.Transparent)
                            .semantics { contentDescription = description },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        symbol = capability.symbol,
                        contentDescription = null,
                        tint = if (can) on else off,
                        modifier = Modifier.size(14.dp),
                    )
                    if (!can) {
                        // A slash across the glyph: "can't", not just "quiet".
                        Box(
                            Modifier
                                .size(width = 16.dp, height = 1.5.dp)
                                .rotate(-45f)
                                .background(off),
                        )
                    }
                }
            }
        }
    }
}
