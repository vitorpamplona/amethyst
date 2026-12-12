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
package com.vitorpamplona.amethyst.commons.ui.navigation.topbars

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.more_options
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.RoundedDropdownMenu
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.ClaimPanelHeader
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.ArrowBackIcon
import com.vitorpamplona.amethyst.commons.ui.stringRes

private val NoActions: @Composable RowScope.() -> Unit = {}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopBarWithBackButton(
    caption: String,
    nav: INav,
    /** What a screen reader says for [caption] when the caption is short for more ("Today" for its full date). */
    captionDescription: String? = null,
    /**
     * The bar's overflow rows, each section in its own `RoundedMenuSection`: behind a ⋮ after the
     * [actions], or on top of the dock's menu when the bar is a dock panel's header, so the header
     * never shows two ⋮. Never put a ⋮ of your own in [actions].
     */
    menu: (@Composable ColumnScope.(dismiss: () -> Unit) -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = NoActions,
) {
    // In a tab or a window of its own the strip or the title bar already names the screen, and there
    // is no back arrow: a bar holding nothing but that name again is left out.
    if (nav.titleShownOutside() && actions === NoActions && menu == null) return

    val captionModifier = if (captionDescription != null) Modifier.semantics { contentDescription = captionDescription } else Modifier
    // In a dock panel (a pinned screen) the panel's header is this bar: the caption and its back
    // arrow in place of the panel's name, the actions beside the dock's buttons.
    val canPop = nav.canPop()
    val claimed =
        ClaimPanelHeader(
            title = {
                if (canPop) {
                    IconButton(nav::popBack, Modifier.size(32.dp)) { ArrowBackIcon() }
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = caption,
                    style = MaterialTheme.typography.titleMedium,
                    overflow = TextOverflow.Ellipsis,
                    maxLines = 1,
                    modifier = captionModifier.weight(1f, fill = false),
                )
            },
            actions = actions,
            menu = menu,
        )
    if (claimed) return

    ShorterTopAppBar(
        title = {
            Text(
                text = caption,
                overflow = TextOverflow.Ellipsis,
                maxLines = 1,
                modifier = captionModifier,
            )
        },
        actions = {
            actions()
            if (menu != null) OverflowButton(menu)
        },
        navigationIcon = {
            // No arrow where there is nothing to go back to: a bottom-nav root, a tab, a window.
            if (canPop) {
                IconButton(nav::popBack) {
                    ArrowBackIcon()
                }
            }
        },
    )
}

/** The bar's ⋮ and the [menu] it opens. */
@Composable
private fun OverflowButton(menu: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(symbol = MaterialSymbols.MoreVert, contentDescription = stringRes(Res.string.more_options))
        }
        RoundedDropdownMenu(expanded = open, onDismissRequest = { open = false }) { menu { open = false } }
    }
}
