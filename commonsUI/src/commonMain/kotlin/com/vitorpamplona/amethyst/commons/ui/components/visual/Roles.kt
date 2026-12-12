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

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.concord_role_admin
import com.vitorpamplona.amethyst.commons.resources.concord_role_banned
import com.vitorpamplona.amethyst.commons.resources.concord_role_kicked
import com.vitorpamplona.amethyst.commons.resources.concord_role_left
import com.vitorpamplona.amethyst.commons.resources.concord_role_owner
import com.vitorpamplona.amethyst.commons.resources.nest_role_host
import com.vitorpamplona.amethyst.commons.resources.nest_role_moderator
import com.vitorpamplona.amethyst.commons.resources.paid
import com.vitorpamplona.amethyst.commons.resources.scheduled_posts_status_failed
import com.vitorpamplona.amethyst.commons.resources.visual_outcome_handed_off
import com.vitorpamplona.amethyst.commons.resources.visual_outcome_paid_unrecorded
import com.vitorpamplona.amethyst.commons.resources.wallet_onchain_pending
import com.vitorpamplona.amethyst.commons.ui.stringRes
import org.jetbrains.compose.resources.StringResource

/**
 * A member's standing in any group, room or community, with one glyph each. Nests, NIP-29, Concord,
 * cordn and Marmot drew roles six different ways (avatar badge, text pill, bare text, " - admin").
 */
enum class MemberRole(
    val symbol: MaterialSymbol,
    val label: StringResource,
    val tone: VisualTone,
) {
    OWNER(MaterialSymbols.MilitaryTech, Res.string.concord_role_owner, VisualTone.ACCENT),
    HOST(MaterialSymbols.MilitaryTech, Res.string.nest_role_host, VisualTone.ACCENT),
    ADMIN(MaterialSymbols.Shield, Res.string.concord_role_admin, VisualTone.ACCENT),
    MODERATOR(MaterialSymbols.Gavel, Res.string.nest_role_moderator, VisualTone.ACCENT),
    PENDING(MaterialSymbols.HourglassTop, Res.string.wallet_onchain_pending, VisualTone.WARN),
    BANNED(MaterialSymbols.Block, Res.string.concord_role_banned, VisualTone.BAD),
    KICKED(MaterialSymbols.PersonRemove, Res.string.concord_role_kicked, VisualTone.BAD),
    LEFT(MaterialSymbols.AutoMirrored.ExitToApp, Res.string.concord_role_left, VisualTone.NEUTRAL),
}

/** The role as a disc for an avatar's corner. Its word is the content description (and the tooltip on desktop). */
@Composable
fun MemberRoleBadge(
    role: MemberRole,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
) {
    val label = stringRes(role.label)
    GlyphDisc(symbol = role.symbol, tone = role.tone, contentDescription = label, modifier = modifier, size = size)
}

/** The role as a glyph-and-word pill, for member lists with room for the word. */
@Composable
fun MemberRolePill(
    role: MemberRole,
    modifier: Modifier = Modifier,
) {
    TonedPill(symbol = role.symbol, label = stringRes(role.label), tone = role.tone, modifier = modifier)
}

/**
 * How a payment ended. "Not confirmed" used to share the red error glyph with "failed", and handing
 * the invoice to a wallet app showed the same green check as a confirmed payment.
 */
enum class PaymentOutcome(
    val symbol: MaterialSymbol,
    val label: StringResource,
    val tone: VisualTone,
) {
    PAID(MaterialSymbols.CheckCircle, Res.string.paid, VisualTone.GOOD),
    HANDED_OFF(MaterialSymbols.AutoMirrored.OpenInNew, Res.string.visual_outcome_handed_off, VisualTone.ACCENT),
    PENDING(MaterialSymbols.HourglassTop, Res.string.wallet_onchain_pending, VisualTone.WARN),
    PAID_UNRECORDED(MaterialSymbols.ReceiptLong, Res.string.visual_outcome_paid_unrecorded, VisualTone.WARN),
    FAILED(MaterialSymbols.Error, Res.string.scheduled_posts_status_failed, VisualTone.BAD),
}

/** The outcome's glyph, large, for the hero of a result screen. */
@Composable
fun PaymentOutcomeGlyph(
    outcome: PaymentOutcome,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
) {
    Icon(
        symbol = outcome.symbol,
        contentDescription = stringRes(outcome.label),
        tint = outcome.tone.color(),
        modifier = modifier.size(size),
    )
}

@Composable
fun PaymentOutcomePill(
    outcome: PaymentOutcome,
    modifier: Modifier = Modifier,
) {
    TonedPill(symbol = outcome.symbol, label = stringRes(outcome.label), tone = outcome.tone, modifier = modifier)
}
