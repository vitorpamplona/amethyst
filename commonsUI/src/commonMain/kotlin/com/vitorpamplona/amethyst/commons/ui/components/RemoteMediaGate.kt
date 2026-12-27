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

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import com.vitorpamplona.amethyst.commons.richtext.MediaUrlContent
import com.vitorpamplona.amethyst.commons.ui.note.DownloadForOfflineIcon
import com.vitorpamplona.amethyst.commons.ui.note.platform.LocalNotePlatform
import com.vitorpamplona.amethyst.commons.ui.theme.QuoteBorder
import com.vitorpamplona.amethyst.commons.ui.theme.Size75dp

/** What the content being drawn may fetch from the hosts it names. */
enum class RemoteMediaGate {
    /** The user's media settings decide. */
    OPEN,

    /** Nothing loads until it is tapped, whatever the settings say: a stranger's message. */
    HELD,

    /** The reader tapped this item, so it loads whatever the settings say: one tap is enough. */
    TAPPED,
}

/**
 * The [RemoteMediaGate] of the content being drawn. The chat screen holds the messages of a message
 * request; the shared media and link-preview calls honor it through [HoldRemoteMedia].
 */
val LocalRemoteMediaGate = compositionLocalOf { RemoteMediaGate.OPEN }

/** True where nothing may be fetched for the content being drawn. */
@Composable
fun isRemoteMediaHeld(): Boolean = LocalRemoteMediaGate.current == RemoteMediaGate.HELD

/** True inside an item the reader already tapped to load, which a second placeholder must not ask for again. */
@Composable
fun isRemoteMediaTapped(): Boolean = LocalRemoteMediaGate.current == RemoteMediaGate.TAPPED

/**
 * Draws [content], or [placeholder] while the item [key] is held back. The placeholder gets the
 * callback that loads this one item, and [content] is told whether that is how it got to load.
 */
@Composable
fun HoldRemoteMedia(
    key: Any,
    placeholder: @Composable (onLoad: () -> Unit) -> Unit,
    content: @Composable (tapped: Boolean) -> Unit,
) {
    var tapped by remember(key) { mutableStateOf(false) }
    when {
        // First, so an item already playing stays as it is when the chat becomes known.
        tapped -> CompositionLocalProvider(LocalRemoteMediaGate provides RemoteMediaGate.TAPPED) { content(true) }

        isRemoteMediaHeld() -> placeholder { tapped = true }

        else -> content(false)
    }
}

/**
 * The tap-to-load placeholder of a held [content]: its blurhash with the download icon, or a card of
 * its shape, or a row. It shows only the size the message declares, since asking the host for it is
 * a request too.
 */
@Composable
fun HeldMediaPlaceholder(
    content: MediaUrlContent,
    roundedCorner: Boolean,
    contentScale: ContentScale,
    onLoad: () -> Unit,
) {
    val kind = content.mediaKind()
    val crop = contentScale == ContentScale.Crop
    val ratio = content.dim?.aspectRatioOrNull()?.takeIf { it.isFinite() && it > 0f }

    if (!crop && ratio == null) {
        MediaDownloadRow(content.url, kind, content.sizeBytes, Modifier, onLoad)
        return
    }

    // A cropped cell is sized by its grid; anything else takes the file's own shape, no taller than
    // the platform draws it once loaded.
    val slot =
        if (crop) {
            Modifier
        } else {
            val maxHeight = LocalNotePlatform.current.maxInlineMediaHeight
            Modifier
                .fillMaxWidth()
                .wrapContentWidth(Alignment.CenterHorizontally)
                .then(if (maxHeight != null) Modifier.heightIn(max = maxHeight) else Modifier)
        }
    val clipped = if (roundedCorner) slot.clip(QuoteBorder) else slot
    val cardRatio = if (crop) null else ratio

    if (content.blurhash != null || content.thumbhash != null) {
        Box(
            modifier =
                clipped
                    .then(if (cardRatio != null) Modifier.aspectRatio(cardRatio) else Modifier.fillMaxSize())
                    .clickable(onClick = onLoad),
            contentAlignment = Alignment.Center,
        ) {
            DisplayBlurHash(content.blurhash, content.description, ContentScale.Crop, Modifier.matchParentSize(), thumbhash = content.thumbhash)
            IconWithSizeLabel(kind, content.sizeBytes) { DownloadForOfflineIcon(Size75dp, Color.White) }
        }
    } else {
        MediaDownloadCard(content.url, kind, content.sizeBytes, cardRatio, clipped, onLoad = onLoad)
    }
}
