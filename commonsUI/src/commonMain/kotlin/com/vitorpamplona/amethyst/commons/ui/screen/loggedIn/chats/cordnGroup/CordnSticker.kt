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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.cordnGroup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.vitorpamplona.amethyst.commons.model.cordnGroups.CordnGroupChatroom
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cordn_sticker
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.cordn.appEncryptedMedia.CordnMediaCipher
import com.vitorpamplona.cordn.spec02Envelopes.CordnCustomEmoji
import com.vitorpamplona.cordn.spec02Envelopes.CordnDeliveredMessage

/** How big a lone sticker draws. */
private val STICKER_SIZE = 128.dp

/**
 * A message that is one custom emoji, as Staircase sends a sticker: content `:on-my-way:` and an
 * `emoji-media` tag carrying the picture, encrypted into the group under the epoch key of the
 * message that carried it (the cipher of an attachment), or a public NIP-30 `emoji` tag.
 *
 * Until the picture is here (or when its host cannot be reached), a placeholder of the same size
 * names the sticker, instead of the raw `:on-my-way:` text a member saw before.
 */
@Composable
fun CordnSticker(
    emoji: CordnCustomEmoji,
    message: CordnDeliveredMessage,
    room: CordnGroupChatroom,
    accountViewModel: AccountViewModel,
) {
    val media = emoji.media
    val mediaKey =
        remember(room.gid, message.envelope.id, media) {
            if (media == null) {
                null
            } else {
                accountViewModel.account.cordnRuntime
                    ?.sessionOrNull(room.coordinatorPubKey)
                    ?.manager
                    ?.mediaKeyFor(room.gid, message)
                    ?: message.mediaKey
            }
        }
    val url = emoji.url ?: media?.url
    if (media != null && mediaKey != null) {
        // Handed to the image loader after the composition commits, as a reaction's picture is.
        SideEffect { accountViewModel.account.encryptionKeyCache.add(media.url, CordnMediaCipher(mediaKey, media), media.mimeType) }
    }
    val canLoad = url != null && (media == null || mediaKey != null) && accountViewModel.settings.showImages()

    var loaded by remember(url) { mutableStateOf(false) }
    Box(Modifier.size(STICKER_SIZE), contentAlignment = Alignment.Center) {
        if (!loaded) {
            Box(
                modifier =
                    Modifier
                        .size(STICKER_SIZE)
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f), RoundedCornerShape(16.dp))
                        .padding(8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringRes(Res.string.cordn_sticker, emoji.name),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        if (canLoad) {
            AsyncImage(
                model = url,
                contentDescription = stringRes(Res.string.cordn_sticker, emoji.name),
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(STICKER_SIZE),
                onState = { loaded = it is AsyncImagePainter.State.Success },
            )
        }
    }
}
