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
package com.vitorpamplona.amethyst.commons.ui.note

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.vitorpamplona.amethyst.commons.model.ImmutableListOfLists
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.ui.richtext.CreateTextWithEmoji
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.threadview.LocalThreadItemMeta
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.threadview.THREAD_SEARCH_HIGHLIGHT_ALPHA
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.threadview.buildHighlightedText

/**
 * A user's name on one line: [displayName] with its custom emojis resolved against [tags], or the
 * shortened npub of [user] while no name is known.
 *
 * Callers pick the name (a petname, the profile's best name, ...) and the tags its emojis come from.
 */
@Composable
fun UserNameText(
    user: User,
    displayName: String?,
    tags: ImmutableListOfLists<String>?,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight = FontWeight.Bold,
    textColor: Color = Color.Unspecified,
    textAlign: TextAlign? = null,
) {
    val highlightQuery = LocalThreadItemMeta.current?.highlightQuery.orEmpty()
    if (displayName != null) {
        if (highlightQuery.isNotEmpty() && !displayName.contains(':')) {
            val highlightColor = MaterialTheme.colorScheme.primary.copy(alpha = THREAD_SEARCH_HIGHLIGHT_ALPHA)
            Text(
                text = remember(displayName, highlightQuery, highlightColor) { buildHighlightedText(displayName, highlightQuery, highlightColor) },
                fontWeight = fontWeight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = modifier,
                color = textColor,
                textAlign = textAlign,
            )
        } else {
            CreateTextWithEmoji(
                text = displayName,
                tags = tags,
                fontWeight = fontWeight,
                textAlign = textAlign,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = modifier,
                color = textColor,
            )
        }
    } else {
        val raw = remember(user) { user.pubkeyDisplayHex() }
        if (highlightQuery.isNotEmpty()) {
            val highlightColor = MaterialTheme.colorScheme.primary.copy(alpha = THREAD_SEARCH_HIGHLIGHT_ALPHA)
            Text(
                text = remember(raw, highlightQuery, highlightColor) { buildHighlightedText(raw, highlightQuery, highlightColor) },
                fontWeight = fontWeight,
                modifier = modifier,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = textColor,
                textAlign = textAlign,
            )
        } else {
            Text(
                text = raw,
                fontWeight = fontWeight,
                modifier = modifier,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = textColor,
                textAlign = textAlign,
            )
        }
    }
}
