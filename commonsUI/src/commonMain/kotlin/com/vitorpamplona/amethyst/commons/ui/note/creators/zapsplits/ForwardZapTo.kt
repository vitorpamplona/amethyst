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
package com.vitorpamplona.amethyst.commons.ui.note.creators.zapsplits

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.composer.SplitBuilder
import com.vitorpamplona.amethyst.commons.model.composer.SplitItem
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.remove
import com.vitorpamplona.amethyst.commons.resources.zap_split_add_mentioned
import com.vitorpamplona.amethyst.commons.resources.zap_split_keep_share
import com.vitorpamplona.amethyst.commons.resources.zap_split_search_and_add_user_placeholder
import com.vitorpamplona.amethyst.commons.resources.zap_split_summary_empty
import com.vitorpamplona.amethyst.commons.resources.zap_split_summary_others
import com.vitorpamplona.amethyst.commons.resources.zap_split_summary_you
import com.vitorpamplona.amethyst.commons.resources.zap_split_summary_you_and_others
import com.vitorpamplona.amethyst.commons.resources.zap_split_you
import com.vitorpamplona.amethyst.commons.ui.actions.rememberUrlUserTagOutputTransformation
import com.vitorpamplona.amethyst.commons.ui.components.HoverTooltip
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.note.BaseUserPicture
import com.vitorpamplona.amethyst.commons.ui.note.UsernameDisplay
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTextTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTileShape
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.composerTileColor
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.text.MentionPreservingInputTransformation
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlin.math.round
import kotlin.math.roundToInt

/** "You 70% · 2 others", "All to 2 people", or what to do when nobody is on the list yet. */
@Composable
fun zapSplitSummary(
    model: IZapField,
    accountViewModel: AccountViewModel,
): String {
    val me = accountViewModel.account.userProfile()
    val items = model.forwardZapTo.value.items
    val mine = items.firstOrNull { it.key.pubkeyHex == me.pubkeyHex }
    val others = items.count { it.key.pubkeyHex != me.pubkeyHex }
    return when {
        items.isEmpty() -> stringRes(Res.string.zap_split_summary_empty)
        mine == null -> pluralStringRes(Res.plurals.zap_split_summary_others, others, others)
        others == 0 -> stringRes(Res.string.zap_split_summary_you, sharePercent(mine.percentage))
        else -> pluralStringRes(Res.plurals.zap_split_summary_you_and_others, others, sharePercent(mine.percentage), others)
    }
}

/**
 * Who the zaps on this post go to: a tile per recipient (avatar, name, share and its slider,
 * remove), your own share first, and a search tile that adds people through the composer's user
 * suggestions ([IZapField.onForwardZapTextChanged]), with shortcuts to add the post's mentions and
 * yourself while it is empty.
 */
@Composable
fun ZapSplitTiles(
    model: IZapField,
    accountViewModel: AccountViewModel,
) {
    val me = accountViewModel.account.userProfile()
    val split = model.forwardZapTo.value
    val items = split.items
    val myIndex = items.indexOfFirst { it.key.pubkeyHex == me.pubkeyHex }
    val canSlide = items.size > 1

    if (myIndex >= 0) {
        ZapSplitRecipientTile(
            item = items[myIndex],
            isMe = true,
            canSlide = canSlide,
            accountViewModel = accountViewModel,
            onShareChange = { model.updateZapPercentage(myIndex, it) },
            onRemove = { split.removeRecipient(myIndex) },
        )
    }

    items.forEachIndexed { index, item ->
        if (index != myIndex) {
            ZapSplitRecipientTile(
                item = item,
                isMe = false,
                canSlide = canSlide,
                accountViewModel = accountViewModel,
                onShareChange = { model.updateZapPercentage(index, it) },
                onRemove = { split.removeRecipient(index) },
            )
        }
    }

    ComposerTextTile(
        state = model.forwardZapToEditting,
        placeholder = stringRes(Res.string.zap_split_search_and_add_user_placeholder),
        onTextChanged = model::onForwardZapTextChanged,
        leadingIcon = MaterialSymbols.PersonAdd,
        inputTransformation = MentionPreservingInputTransformation,
        outputTransformation = rememberUrlUserTagOutputTransformation(),
        // The shortcuts make way for the name once the user starts typing one.
        trailingContent =
            if (model.forwardZapToEditting.text.isEmpty()) {
                {
                    ZapSplitShortcuts(
                        showAddMe = myIndex < 0,
                        onAddMentioned = model::updateZapFromText,
                        onAddMe = { split.addItem(me) },
                    )
                }
            } else {
                null
            },
    )
}

/**
 * The search tile's shortcuts: add everyone mentioned in the post and, while you aren't on the
 * list, add yourself back (your own tile's remove takes you off).
 */
@Composable
private fun ZapSplitShortcuts(
    showAddMe: Boolean,
    onAddMentioned: () -> Unit,
    onAddMe: () -> Unit,
) {
    Row(Modifier.padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        ZapSplitShortcut(MaterialSymbols.AlternateEmail, stringRes(Res.string.zap_split_add_mentioned), onAddMentioned)
        if (showAddMe) {
            ZapSplitShortcut(MaterialSymbols.Person, stringRes(Res.string.zap_split_keep_share), onAddMe)
        }
    }
}

@Composable
private fun ZapSplitShortcut(
    icon: MaterialSymbol,
    label: String,
    onClick: () -> Unit,
) {
    HoverTooltip(label) {
        IconButton(onClick = onClick) {
            Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun ZapSplitRecipientTile(
    item: SplitItem<User>,
    isMe: Boolean,
    canSlide: Boolean,
    accountViewModel: AccountViewModel,
    onShareChange: (Float) -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(ComposerTileShape)
            .background(composerTileColor())
            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BaseUserPicture(item.key, 36.dp, accountViewModel = accountViewModel)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
                    if (isMe) {
                        Text(
                            stringRes(Res.string.zap_split_you),
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        UsernameDisplay(item.key, Modifier.weight(1f), fontWeight = FontWeight.Medium, accountViewModel = accountViewModel)
                    }
                }
                Text(
                    sharePercent(item.percentage),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            // Deprecated: the SliderState overload holds the value differently: not a drop-in.
            @Suppress("DEPRECATION")
            Slider(
                value = item.percentage,
                onValueChange = { onShareChange(round(it * 100) / 100f) },
                enabled = canSlide,
                modifier = Modifier.fillMaxWidth().height(32.dp),
            )
        }
        val label = stringRes(Res.string.remove)
        IconButton(onClick = onRemove) {
            Icon(
                MaterialSymbols.Close,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

private fun sharePercent(percentage: Float) = "${(percentage * 100).roundToInt()}%"

/** Drops the recipient at [index] and grows everyone else's share in proportion, back to 100%. */
private fun SplitBuilder<User>.removeRecipient(index: Int) {
    if (index !in items.indices) return
    val rest = items.filterIndexed { i, _ -> i != index }
    items = rest
    if (rest.isEmpty()) return
    val total = rest.sumOf { it.percentage.toDouble() }.toFloat()
    if (total < 0.01f) {
        forceEqualSplit()
    } else {
        rest.forEach { it.percentage = it.percentage / total }
    }
}
