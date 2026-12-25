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
package com.vitorpamplona.amethyst.commons.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified

private val ComposerButtonSize = 36.dp
private val ComposerRowEdge = Modifier.padding(horizontal = 6.dp)

/**
 * The buttons in a chat composer's leading icon slot (gallery, emoji, poll, voice), side by side.
 *
 * Material's 48 dp buttons put their 24 dp icons 24 dp apart, too far for a composer. These are
 * 36 dp instead, so the icons sit 12 dp apart with nothing overlapping: every tap lands on the
 * button under it. The row's 6 dp edges keep the outer icons where Material's 48 dp buttons put
 * them, and space the text from the last one. A platform with its own button size
 * ([LocalIconButtonSize], desktop's 32 dp) keeps it.
 */
@Composable
fun EditFieldLeadingIcons(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val row = @Composable { Row(modifier.then(ComposerRowEdge), verticalAlignment = Alignment.CenterVertically, content = content) }
    if (LocalIconButtonSize.current.isSpecified) {
        row()
    } else {
        CompositionLocalProvider(LocalIconButtonSize provides ComposerButtonSize, content = row)
    }
}
