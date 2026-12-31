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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.TopFilter
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.market_empty_everything
import com.vitorpamplona.amethyst.commons.resources.market_empty_filtered
import com.vitorpamplona.amethyst.commons.resources.market_empty_show_all
import com.vitorpamplona.amethyst.commons.resources.market_empty_title
import com.vitorpamplona.amethyst.commons.resources.refresh
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText

private val MIN_TILE_WIDTH = 160.dp

/**
 * As many columns as fit at [MIN_TILE_WIDTH], and two at the least: `GridCells.Adaptive` alone
 * would give a small phone a single column.
 */
val ListingGridCells: GridCells = AtLeastTwoColumns(MIN_TILE_WIDTH)

private data class AtLeastTwoColumns(
    private val minWidth: Dp,
) : GridCells {
    override fun Density.calculateCrossAxisCellSizes(
        availableSize: Int,
        spacing: Int,
    ): List<Int> {
        val columns = maxOf(2, (availableSize + spacing) / (minWidth.roundToPx() + spacing))
        val space = availableSize - spacing * (columns - 1)
        val size = space / columns
        val left = space % columns
        return List(columns) { if (it < left) size + 1 else size }
    }
}

/**
 * An empty marketplace: why, and the way out. A filter that matches nothing is the usual reason,
 * so it offers everything for sale; with everything already chosen, it can only look again.
 */
@Composable
fun ListingFeedEmpty(
    filter: TopFilter,
    onShowAll: () -> Unit,
    onRefresh: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        val showsAll = filter is TopFilter.Global
        Text(stringRes(Res.string.market_empty_title), style = MaterialTheme.typography.titleMedium)
        Text(
            text = stringRes(if (showsAll) Res.string.market_empty_everything else Res.string.market_empty_filtered),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.grayText,
            textAlign = TextAlign.Center,
        )
        if (showsAll) {
            OutlinedButton(onClick = onRefresh) { Text(stringRes(Res.string.refresh)) }
        } else {
            Button(onClick = onShowAll) { Text(stringRes(Res.string.market_empty_show_all)) }
        }
    }
}
