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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.channel_image
import com.vitorpamplona.amethyst.commons.ui.components.RobohashFallbackAsyncImage
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/**
 * A cordn group's picture, the way cordn-web's `ChatGroupAvatar` picks it: the metadata's
 * `image_url`, else its emoji `icon` on a tonal disc, else [fallback].
 *
 * The image goes through the app's ordinary image loading and nothing else: shown only when the
 * user shows profile pictures, and fetched by the same client, so a local-only session's network
 * gate refuses an outside URL here exactly as it refuses one in a profile picture (the room then
 * shows its robohash). No fetch is made for an image the settings hide; the icon is drawn instead.
 */
@Composable
fun CordnGroupAvatar(
    gid: String,
    icon: String?,
    imageUrl: String?,
    accountViewModel: AccountViewModel,
    modifier: Modifier,
    iconSize: TextUnit = 22.sp,
    fallback: @Composable () -> Unit,
) {
    val settings = accountViewModel.settings
    when {
        imageUrl != null && settings.showProfilePictures() -> {
            RobohashFallbackAsyncImage(
                robot = gid,
                model = imageUrl,
                contentDescription = stringRes(Res.string.channel_image),
                modifier = modifier,
                loadProfilePicture = true,
                loadRobohash = settings.isNotPerformanceMode(),
            )
        }

        icon != null -> {
            Box(
                contentAlignment = Alignment.Center,
                modifier = modifier.background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f), CircleShape),
            ) {
                Text(text = icon, fontSize = iconSize, maxLines = 1)
            }
        }

        else -> {
            fallback()
        }
    }
}
