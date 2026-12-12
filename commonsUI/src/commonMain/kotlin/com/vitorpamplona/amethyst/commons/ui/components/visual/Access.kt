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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.new_conversation_dm_pro_2
import com.vitorpamplona.amethyst.commons.resources.relay_group_card_public
import com.vitorpamplona.amethyst.commons.resources.visual_access_host_reads
import com.vitorpamplona.amethyst.commons.resources.visual_access_server_sees_who
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.isLight
import org.jetbrains.compose.resources.StringResource

/**
 * Who can read a conversation's messages, as four steps from open to sealed. One glyph per level,
 * used everywhere a conversation appears (Messages rows, chat headers, the new-conversation
 * picker, message settings), so "can the relay read this?" is answered by the same mark.
 */
enum class ReadAccess(
    val symbol: MaterialSymbol,
    val label: StringResource,
    val tone: VisualTone,
) {
    /** Anyone can read it: public channels, open relay groups, geohash and ephemeral chats. */
    PUBLIC(MaterialSymbols.Public, Res.string.relay_group_card_public, VisualTone.NEUTRAL),

    /** Members only, but the host relay stores the plaintext (closed NIP-29 groups). */
    HOST_READS(MaterialSymbols.Dns, Res.string.visual_access_host_reads, VisualTone.WARN),

    /** End-to-end encrypted, but a coordinator sees who talks and when (cordn). */
    SERVER_SEES_WHO(MaterialSymbols.LockPerson, Res.string.visual_access_server_sees_who, VisualTone.ACCENT),

    /** End-to-end encrypted, nobody in the middle sees content (NIP-17, Marmot, Concord). */
    END_TO_END(MaterialSymbols.Lock, Res.string.new_conversation_dm_pro_2, VisualTone.GOOD),
}

/** The access level as a pill; [showLabel] false gives the glyph-only chip for dense rows. */
@Composable
fun ReadAccessChip(
    access: ReadAccess,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
) {
    val label = stringRes(access.label)
    TonedPill(
        symbol = access.symbol,
        label = if (showLabel) label else null,
        tone = access.tone,
        modifier = modifier,
        contentDescription = label,
        filled = access == ReadAccess.END_TO_END,
    )
}

/**
 * The conversation types, each with one glyph and one hue. These used to be private to the
 * new-conversation screen while the Messages list drew grey stand-ins, and cordn and NIP-29 shared
 * the Dns glyph although one is end-to-end encrypted and the other is read by its relay.
 */
enum class ConversationKind(
    val symbol: MaterialSymbol,
    val accent: Color,
    val access: ReadAccess,
) {
    DIRECT(MaterialSymbols.Mail, Color(0xFF7C3AED), ReadAccess.END_TO_END),
    MARMOT(MaterialSymbols.Lock, Color(0xFF4F46E5), ReadAccess.END_TO_END),
    CONCORD(MaterialSymbols.Groups, Color(0xFF0F766E), ReadAccess.END_TO_END),
    CORDN(MaterialSymbols.Hub, Color(0xFF14B8A6), ReadAccess.SERVER_SEES_WHO),
    PUBLIC_CHANNEL(MaterialSymbols.Public, Color(0xFFB45309), ReadAccess.PUBLIC),
    RELAY_GROUP(MaterialSymbols.Dns, Color(0xFF2563EB), ReadAccess.HOST_READS),
    EPHEMERAL(MaterialSymbols.Timer, Color(0xFFC2410C), ReadAccess.PUBLIC),
    GEOHASH(MaterialSymbols.LocationOn, Color(0xFF0891B2), ReadAccess.PUBLIC),
}

/** The accent, lightened on dark backgrounds so a tinted glyph stays legible. */
@Composable
fun ConversationKind.legibleAccent(): Color = if (MaterialTheme.colorScheme.isLight) accent else lerp(accent, Color.White, 0.35f)

/** The kind's glyph, white on a solid tile of its hue: the picker's tile and the Messages row mark. */
@Composable
fun ConversationKindTile(
    kind: ConversationKind,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    contentDescription: String? = null,
) {
    Box(
        modifier =
            modifier
                .size(size)
                .clip(RoundedCornerShape(size * 0.28f))
                .background(kind.accent),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            symbol = kind.symbol,
            contentDescription = contentDescription,
            tint = Color.White,
            modifier = Modifier.size(size * 0.58f),
        )
    }
}

/** The kind's glyph in its hue, no tile: for small inline marks next to a conversation name. */
@Composable
fun ConversationKindMark(
    kind: ConversationKind,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
    contentDescription: String? = null,
) {
    Icon(
        symbol = kind.symbol,
        contentDescription = contentDescription,
        tint = kind.legibleAccent(),
        modifier = modifier.size(size),
    )
}
