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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.feed.types

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.marmot_sticker
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.marmot.foundation.appEvents.MarmotStickers
import com.vitorpamplona.quartz.nip01Core.core.Event

/** True when [event] is a White Noise sticker message ([MarmotStickers.referenceOf]). */
fun isMarmotSticker(event: Event?): Boolean = event != null && MarmotStickers.isSticker(event)

/**
 * A sticker White Noise sent: a kind 9 with no text whose `sticker` tag names an image in a public
 * Sonar pack (kind 30031). Drawn as the sticker's name rather than an empty bubble. The image
 * itself needs the pack event and a Blossom download, which this does not fetch yet.
 */
@Composable
fun RenderMarmotSticker(note: Note) {
    val event = note.event ?: return
    val reference = remember(event.id) { MarmotStickers.referenceOf(event) } ?: return
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(
            text = ":${reference.shortcode}:",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = stringRes(Res.string.marmot_sticker),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
