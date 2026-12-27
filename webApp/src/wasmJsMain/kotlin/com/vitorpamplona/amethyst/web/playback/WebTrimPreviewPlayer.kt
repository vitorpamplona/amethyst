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
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vitorpamplona.amethyst.web.playback

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.pickedFileUrl
import com.vitorpamplona.amethyst.commons.ui.playback.player.PlaybackState
import kotlinx.coroutines.delay
import kotlin.js.ExperimentalWasmJsInterop

/** How often the playhead moves and the end of the range is looked for. */
private const val TICK_MS = 40L

/** The media Studio's trim preview: the picked video, from the user's own file, over and over within the range. */
@Composable
internal fun WebTrimPreviewPlayer(
    videoUri: String,
    startMs: Long,
    endMs: Long,
    onPositionMs: (Long) -> Unit,
    modifier: Modifier,
) {
    val url = remember(videoUri) { pickedFileUrl(videoUri) } ?: return
    val player = remember(url) { WebAmethystPlayer(videoUri, url, null, isAudio = false) }
    val onPosition by rememberUpdatedState(onPositionMs)

    DisposableEffect(player) {
        player.prepare()
        player.play()
        onDispose {
            player.release()
            revokeUrl(url)
        }
    }

    // A moved handle starts the range again.
    LaunchedEffect(player, startMs, endMs) {
        player.seekTo(startMs)
        while (true) {
            delay(TICK_MS)
            val position = player.currentPosition
            if (player.playbackState == PlaybackState.ENDED || position >= endMs) {
                player.seekTo(startMs)
                player.play()
            } else {
                onPosition(position)
            }
        }
    }

    WebVideoSurface(player, ContentScale.Fit, modifier)
}

private fun revokeUrl(url: String): Unit = js("{ URL.revokeObjectURL(url); }")
