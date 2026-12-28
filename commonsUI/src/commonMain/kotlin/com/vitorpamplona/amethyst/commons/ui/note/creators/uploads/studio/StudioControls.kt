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
package com.vitorpamplona.amethyst.commons.ui.note.creators.uploads.studio

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerSwitchTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTextTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.composerSwitchColors

// The Studio's own controls are the composer kit's tiles (note/creators/kit): the Studio set
// the look every composer option now shares. These names stay for the Studio's call sites.

/**
 * A filled text field for the Studio's panel: no outline or underline, the panel's text size. The
 * caption and alt text are prose, so it is the spell-checked field (desktop underlines typos).
 */
@Composable
internal fun StudioTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = 4,
) = ComposerTextTile(
    value = value,
    onValueChange = onValueChange,
    placeholder = placeholder,
    modifier = modifier,
    enabled = enabled,
    minLines = minLines,
    maxLines = maxLines,
)

/** An on/off choice as a tile: its icon, its name and what it does, and a switch. The whole tile toggles. */
@Composable
internal fun SwitchRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    icon: MaterialSymbol? = null,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) = ComposerSwitchTile(title = title, subtitle = subtitle, checked = checked, icon = icon, enabled = enabled, onChange = onChange)

/** A white thumb on the accent when on (the scheme's onPrimary is black in dark mode), a quiet track when off. */
@Composable
internal fun studioSwitchColors() = composerSwitchColors()
