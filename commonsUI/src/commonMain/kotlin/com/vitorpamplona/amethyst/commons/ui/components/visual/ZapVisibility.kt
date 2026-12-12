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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.zap_sees_amount
import com.vitorpamplona.amethyst.commons.resources.zap_sees_everyone
import com.vitorpamplona.amethyst.commons.resources.zap_sees_hidden
import com.vitorpamplona.amethyst.commons.resources.zap_sees_message
import com.vitorpamplona.amethyst.commons.resources.zap_sees_name
import com.vitorpamplona.amethyst.commons.resources.zap_sees_recipient
import com.vitorpamplona.amethyst.commons.resources.zap_sees_visible
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent

/** The zap type's glyph: who can tell it was you, at a glance. */
fun ZapReceiptEvent.ZapType.symbol(): MaterialSymbol =
    when (this) {
        ZapReceiptEvent.ZapType.PUBLIC -> MaterialSymbols.Public
        ZapReceiptEvent.ZapType.PRIVATE -> MaterialSymbols.Lock
        ZapReceiptEvent.ZapType.ANONYMOUS -> MaterialSymbols.NoAccounts
        ZapReceiptEvent.ZapType.NONZAP -> MaterialSymbols.Bolt
    }

/** What one audience can see of a zap of this type. */
@Immutable
data class ZapExposure(
    val name: Boolean,
    val message: Boolean,
    val amount: Boolean,
)

/**
 * NIP-57 as the app sends it: a public zap shows everything to everyone; a private one signs the
 * request with a throwaway key and encrypts name and message for the recipient; an anonymous one
 * hides the sender from everyone but leaves the message public; a non-zap publishes nothing on
 * Nostr and puts the message in the invoice, which only the recipient's wallet sees.
 */
fun ZapReceiptEvent.ZapType.exposure(): Pair<ZapExposure, ZapExposure> =
    when (this) {
        ZapReceiptEvent.ZapType.PUBLIC -> ZapExposure(true, true, true) to ZapExposure(true, true, true)
        ZapReceiptEvent.ZapType.PRIVATE -> ZapExposure(false, false, true) to ZapExposure(true, true, true)
        ZapReceiptEvent.ZapType.ANONYMOUS -> ZapExposure(false, true, true) to ZapExposure(false, true, true)
        ZapReceiptEvent.ZapType.NONZAP -> ZapExposure(false, false, false) to ZapExposure(false, true, true)
    }

/** One zap-type choice: its value and its one-word label. */
@Immutable
data class ZapTypeChoice(
    val type: ZapReceiptEvent.ZapType,
    val label: String,
)

/** The zap types as glyph chips, one tap each, instead of a dropdown of sentences. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ZapTypeChips(
    choices: List<ZapTypeChoice>,
    selected: ZapReceiptEvent.ZapType,
    onSelect: (ZapReceiptEvent.ZapType) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        FlowRow(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            choices.forEach { choice ->
                FilterChip(
                    selected = selected == choice.type,
                    enabled = enabled,
                    onClick = { onSelect(choice.type) },
                    leadingIcon = {
                        Icon(
                            symbol = choice.type.symbol(),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            filled = selected == choice.type,
                        )
                    },
                    label = { Text(choice.label) },
                    colors =
                        FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                )
            }
        }
    }
}

/**
 * Who sees what of a zap of [type]: rows for your name, the message and the amount; columns for
 * everyone and the recipient; an open or a crossed eye in each cell. Replaces the four
 * "Everybody can see…" sentences.
 */
@Composable
fun ZapWhoSeesGrid(
    type: ZapReceiptEvent.ZapType,
    modifier: Modifier = Modifier,
) {
    val (everyone, recipient) = type.exposure()
    val everyoneLabel = stringRes(Res.string.zap_sees_everyone)
    val recipientLabel = stringRes(Res.string.zap_sees_recipient)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f))
                HeaderCell(MaterialSymbols.Public, everyoneLabel)
                HeaderCell(MaterialSymbols.Person, recipientLabel)
            }
            ExposureRow(MaterialSymbols.AccountCircle, stringRes(Res.string.zap_sees_name), everyone.name, recipient.name, everyoneLabel, recipientLabel)
            ExposureRow(MaterialSymbols.ChatBubble, stringRes(Res.string.zap_sees_message), everyone.message, recipient.message, everyoneLabel, recipientLabel)
            ExposureRow(MaterialSymbols.Bolt, stringRes(Res.string.zap_sees_amount), everyone.amount, recipient.amount, everyoneLabel, recipientLabel)
        }
    }
}

private val CellWidth = 84.dp

@Composable
private fun HeaderCell(
    symbol: MaterialSymbol,
    label: String,
) {
    Column(
        modifier = Modifier.width(CellWidth),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(symbol = symbol, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ExposureRow(
    symbol: MaterialSymbol,
    label: String,
    toEveryone: Boolean,
    toRecipient: Boolean,
    everyoneLabel: String,
    recipientLabel: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(symbol = symbol, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
            Text(text = label, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        EyeCell(toEveryone, everyoneLabel, label)
        EyeCell(toRecipient, recipientLabel, label)
    }
}

@Composable
private fun EyeCell(
    visible: Boolean,
    audience: String,
    what: String,
) {
    val description =
        if (visible) {
            stringRes(Res.string.zap_sees_visible, audience, what)
        } else {
            stringRes(Res.string.zap_sees_hidden, audience, what)
        }
    Box(
        modifier = Modifier.width(CellWidth).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            symbol = if (visible) MaterialSymbols.Visibility else MaterialSymbols.VisibilityOff,
            contentDescription = null,
            tint = if (visible) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.placeholderText,
            modifier = Modifier.size(18.dp),
        )
    }
}
