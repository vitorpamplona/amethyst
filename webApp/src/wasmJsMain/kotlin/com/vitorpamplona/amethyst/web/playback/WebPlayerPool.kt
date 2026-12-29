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
package com.vitorpamplona.amethyst.web.playback

import com.vitorpamplona.amethyst.commons.model.MediaAspectRatioCache
import com.vitorpamplona.amethyst.commons.ui.playback.composable.MediaControllerState
import com.vitorpamplona.amethyst.commons.ui.playback.pip.BackgroundMedia
import com.vitorpamplona.amethyst.commons.ui.playback.player.AmethystPlayer
import com.vitorpamplona.amethyst.commons.ui.playback.player.VideoSize
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A player of [WebPlayerPool]. [state] is what the shared UI gets, the same one wherever the video shows. */
internal class PooledPlayer(
    val player: WebAmethystPlayer,
    /** The `blob:` address of a decrypted copy, freed with the player. */
    val objectUrl: String?,
) {
    val state = MediaControllerState(controller = player)
    var users = 0
}

/**
 * The app's players, by URL, as on iOS: a video shown twice (a card and its fullscreen view, or a
 * note scrolled away and back) keeps its player, position and buffer. One nobody shows is paused,
 * and leaves the page, with its element and decrypted copy, once [WARM_LIMIT] newer ones wait too.
 */
internal object WebPlayerPool {
    private const val TAG = "WebPlayerPool"
    private const val WARM_LIMIT = 3

    // A player is put here while its screen composes and held once that is done, so one just added
    // must not look unused.
    private const val TRIM_DELAY_MS = 500L

    private val entries = LinkedHashMap<String, PooledPlayer>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var trimming: Job? = null

    fun find(url: String): PooledPlayer? = entries[url]

    /**
     * The player of [url], made now if there is none. A new one plays [objectUrl] when there is a
     * decrypted copy, or [source], where a `blossom:` [url] was found. [findSource] looks for one again
     * when there was none.
     */
    fun obtain(
        url: String,
        mimeType: String?,
        isAudio: Boolean,
        objectUrl: String? = null,
        source: String = url,
        findSource: (suspend () -> String?)? = null,
    ): PooledPlayer {
        // The last one used goes last, so trimming drops the oldest.
        entries.remove(url)?.let { existing ->
            entries[url] = existing
            if (objectUrl != null && objectUrl != existing.objectUrl) revokeObjectUrl(objectUrl)
            return existing
        }
        val player = WebAmethystPlayer(url, objectUrl ?: source, mimeType, isAudio)
        if (findSource != null) player.findSource = { onFound -> scope.launch { findSource()?.let(onFound) } }
        // What the player measured replaces the event's `dim` for the card's shape, as on the other platforms.
        player.addListener(
            object : AmethystPlayer.Listener {
                override fun onVideoSizeChanged(size: VideoSize) {
                    if (size.width > 0 && size.height > 0) MediaAspectRatioCache.addMeasured(url, size.width, size.height)
                }
            },
        )
        val entry = PooledPlayer(player, objectUrl)
        player.onPictureInPictureEnded = {
            BackgroundMedia.clearBackground(entry.state)
            if (entry.users == 0) idle(entry)
        }
        entries[url] = entry
        trimSoon()
        return entry
    }

    fun hold(entry: PooledPlayer) {
        entry.users++
    }

    fun release(entry: PooledPlayer) {
        entry.users--
        if (entry.users == 0) idle(entry)
    }

    private fun idle(entry: PooledPlayer) {
        if (isInBackground(entry)) return
        entry.player.pause()
        trimSoon()
    }

    /** Everything falls silent: a call rings or starts. */
    fun pauseAll() = entries.values.forEach { it.player.pause() }

    /** It plays on in a picture-in-picture window. */
    private fun isInBackground(entry: PooledPlayer) = BackgroundMedia.isMutex(entry.state) || isInPictureInPicture(entry.player.element)

    private fun trimSoon() {
        if (trimming?.isActive == true) return
        trimming =
            scope.launch {
                delay(TRIM_DELAY_MS)
                trim()
            }
    }

    private fun trim() {
        val unused = entries.filterValues { it.users == 0 && !isInBackground(it) }
        unused.entries.take((unused.size - WARM_LIMIT).coerceAtLeast(0)).forEach { (url, entry) ->
            Log.d(TAG) { "Dropping $url" }
            entries.remove(url)
            entry.player.release()
            entry.objectUrl?.let(::revokeObjectUrl)
        }
    }
}
