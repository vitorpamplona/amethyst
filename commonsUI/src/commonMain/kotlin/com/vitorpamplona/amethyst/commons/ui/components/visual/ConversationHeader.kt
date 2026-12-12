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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.ui.stringRes

/**
 * The marks a chat header shows beside the room's name or on its subtitle line: the kind's glyph
 * in its hue and, when it adds something, who can read the room. The same two marks as the room's
 * row in Messages, so a header and its row never disagree. The access glyph is left out when the
 * kind glyph already says it (a public chat's globe, a Marmot lock, a closed NIP-29 group's
 * server); the kind glyph then carries the access level as its description.
 */
@Composable
fun ConversationHeaderMarks(
    kind: ConversationKind,
    modifier: Modifier = Modifier,
    access: ReadAccess = kind.access,
) {
    val accessLabel = stringRes(access.label)
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (access.symbol == kind.symbol) {
            ConversationKindMark(kind, size = 14.dp, contentDescription = accessLabel)
        } else {
            ConversationKindMark(kind, size = 14.dp)
            Icon(
                symbol = access.symbol,
                contentDescription = accessLabel,
                tint = access.tone.color(),
                modifier = Modifier.size(13.dp),
                filled = access == ReadAccess.END_TO_END,
            )
        }
    }
}
