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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.customFeeds

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.feeds.custom.FeedBuilderState
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_new_title
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_recipe_all
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_recipe_and
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_recipe_any
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_recipe_except
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_recipe_from
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_recipe_needs_name
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_recipe_needs_source
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_recipe_or
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_recipe_their_relays
import com.vitorpamplona.amethyst.commons.resources.custom_feeds_recipe_your_relays
import com.vitorpamplona.amethyst.commons.ui.components.visual.AvatarStack
import com.vitorpamplona.amethyst.commons.ui.components.visual.TonedPill
import com.vitorpamplona.amethyst.commons.ui.components.visual.VisualTone
import com.vitorpamplona.amethyst.commons.ui.components.visual.color
import com.vitorpamplona.amethyst.commons.ui.note.BaseUserPicture
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

private val RailWidth = 28.dp

/**
 * The feed being built, read as a recipe: these people AND these tags (any of them) AND these
 * kinds, FROM these relays, EXCEPT these people and words. It replaces the sentence under each
 * field ("only posts with at least one of these…", "leave all off to show every kind…"): a field
 * left empty shows as "Any", "All" or the relays it falls back to, so the logic reads at a glance
 * and updates as the form changes. What the feed still lacks shows as an amber chip at the end.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomFeedRecipeCard(
    state: FeedBuilderState,
    accountViewModel: AccountViewModel,
    modifier: Modifier = Modifier,
) {
    val kindChoices = kindPresets.filter { preset -> preset.kinds.all { it in state.kinds } }
    val hasSource = state.authors.isNotEmpty() || state.hashtags.isNotEmpty() || state.relays.isNotEmpty()

    OutlinedCard(modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.emoji.isNotBlank()) {
                    Text(state.emoji, style = MaterialTheme.typography.titleMedium)
                } else {
                    Icon(MaterialSymbols.AutoMirrored.Feed, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                }
                Text(
                    text = state.name.ifBlank { stringRes(Res.string.custom_feeds_new_title) },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (state.name.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }

            Spacer8()

            RecipeRow(MaterialSymbols.People) {
                if (state.authors.isEmpty()) {
                    AnyPill(stringRes(Res.string.custom_feeds_recipe_any))
                } else {
                    AvatarStack(state.authors.toList(), size = 24.dp) { hex ->
                        BaseUserPicture(baseUserHex = hex, size = 24.dp, accountViewModel = accountViewModel)
                    }
                }
            }
            Connector(stringRes(Res.string.custom_feeds_recipe_and))
            RecipeRow(MaterialSymbols.Tag) {
                if (state.hashtags.isEmpty()) {
                    AnyPill(stringRes(Res.string.custom_feeds_recipe_any))
                } else {
                    OrList(state.hashtags.toList()) { TonedPill(symbol = MaterialSymbols.Tag, label = it, tone = VisualTone.ACCENT) }
                }
            }
            Connector(stringRes(Res.string.custom_feeds_recipe_and))
            RecipeRow(MaterialSymbols.Category) {
                if (kindChoices.isEmpty()) {
                    AnyPill(stringRes(Res.string.custom_feeds_recipe_all))
                } else {
                    OrList(kindChoices) { TonedPill(symbol = it.symbol, label = stringRes(it.label), tone = VisualTone.ACCENT) }
                }
            }
            Connector(stringRes(Res.string.custom_feeds_recipe_from))
            RecipeRow(MaterialSymbols.Dns) {
                if (state.relays.isEmpty()) {
                    val fallback = if (state.authors.isNotEmpty()) Res.string.custom_feeds_recipe_their_relays else Res.string.custom_feeds_recipe_your_relays
                    AnyPill(stringRes(fallback))
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        state.relays.toList().forEach { TonedPill(symbol = MaterialSymbols.Dns, label = it.relayHost(), tone = VisualTone.NEUTRAL) }
                    }
                }
            }
            if (state.excludeAuthors.isNotEmpty() || state.excludeKeywords.isNotEmpty()) {
                Connector(stringRes(Res.string.custom_feeds_recipe_except))
                RecipeRow(MaterialSymbols.Block, tint = VisualTone.BAD) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (state.excludeAuthors.isNotEmpty()) {
                            AvatarStack(state.excludeAuthors.toList(), size = 24.dp, dimmed = true) { hex ->
                                BaseUserPicture(baseUserHex = hex, size = 24.dp, accountViewModel = accountViewModel)
                            }
                        }
                        state.excludeKeywords.toList().forEach { TonedPill(symbol = MaterialSymbols.HideSource, label = it, tone = VisualTone.BAD, struck = true) }
                    }
                }
            }

            if (state.name.isBlank() || !hasSource) {
                Spacer8()
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (state.name.isBlank()) {
                        TonedPill(symbol = MaterialSymbols.Edit, label = stringRes(Res.string.custom_feeds_recipe_needs_name), tone = VisualTone.WARN)
                    }
                    if (!hasSource) {
                        TonedPill(symbol = MaterialSymbols.Add, label = stringRes(Res.string.custom_feeds_recipe_needs_source), tone = VisualTone.WARN)
                    }
                }
            }
        }
    }
}

@Composable
private fun Spacer8() = Box(Modifier.height(8.dp))

/** One ingredient: its glyph on the rail at the left, its value to the right. */
@Composable
private fun RecipeRow(
    symbol: MaterialSymbol,
    tint: VisualTone = VisualTone.ACCENT,
    content: @Composable () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Box(Modifier.width(RailWidth), contentAlignment = Alignment.CenterStart) {
            Icon(symbol, contentDescription = null, tint = tint.color(), modifier = Modifier.size(20.dp))
        }
        Box(Modifier.weight(1f)) { content() }
    }
}

/** The logic word between two ingredients, hung on a short stretch of the rail. */
@Composable
private fun Connector(word: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
        Box(Modifier.width(RailWidth).padding(start = 9.dp)) {
            Box(Modifier.width(2.dp).height(14.dp).background(MaterialTheme.colorScheme.outlineVariant))
        }
        Text(
            text = word.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/** A field left empty: what the feed falls back to, as a quiet outlined word. */
@Composable
private fun AnyPill(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier =
            Modifier
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** Chips with a small "or" between them: any one of them is enough. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> OrList(
    items: List<T>,
    chip: @Composable (T) -> Unit,
) {
    val or = stringRes(Res.string.custom_feeds_recipe_or)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { index, item ->
            if (index > 0) {
                Text(or, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            chip(item)
        }
    }
}

/** "wss://nos.lol/" as "nos.lol". */
private fun String.relayHost(): String = substringAfter("://").trimEnd('/')
