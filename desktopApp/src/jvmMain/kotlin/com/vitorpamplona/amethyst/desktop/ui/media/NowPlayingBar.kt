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
package com.vitorpamplona.amethyst.desktop.ui.media

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.accessibility_download_for_offline
import com.vitorpamplona.amethyst.commons.resources.close
import com.vitorpamplona.amethyst.commons.resources.mute_button
import com.vitorpamplona.amethyst.commons.resources.muted_button
import com.vitorpamplona.amethyst.commons.resources.pause
import com.vitorpamplona.amethyst.commons.resources.play
import com.vitorpamplona.amethyst.commons.resources.video_player_settings_action_fullscreen
import com.vitorpamplona.amethyst.commons.service.http.BlossomReadAuthInterceptor
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.desktop.service.media.GlobalMediaPlayer
import com.vitorpamplona.amethyst.desktop.service.media.MediaPlaybackState
import com.vitorpamplona.amethyst.desktop.service.media.VideoThumbnailCache
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.net.URLDecoder

enum class MediaType { AUDIO, VIDEO }

@Composable
fun NowPlayingBar(modifier: Modifier = Modifier) {
    // Only whether each is loaded: the clock of the one not shown must not recompose the bar.
    val hasVideo by rememberIsLoaded(GlobalMediaPlayer.videoState)
    val hasAudio by rememberIsLoaded(GlobalMediaPlayer.audioState)
    val visible = hasVideo || hasAudio

    // Show video bar if video is active, otherwise audio. Once nothing plays it keeps what it last
    // showed, so it slides out with that rather than empty.
    val lastType = remember { arrayOfNulls<MediaType>(1) }
    if (visible) lastType[0] = if (hasVideo) MediaType.VIDEO else MediaType.AUDIO
    val activeType = lastType[0] ?: MediaType.AUDIO
    val isVideo = activeType == MediaType.VIDEO

    val shownState by (if (isVideo) GlobalMediaPlayer.videoState else GlobalMediaPlayer.audioState).collectAsState()
    val lastState = remember { arrayOfNulls<MediaPlaybackState>(1) }
    if (shownState.url != null) lastState[0] = shownState
    val activeState = if (shownState.url != null) shownState else lastState[0] ?: shownState
    val url = activeState.url

    val savingUrls by SaveMediaAction.saving.collectAsState()

    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically { it },
        exit = slideOutVertically { it },
        modifier = modifier,
    ) {
        NowPlayingBarContent(
            state = activeState,
            type = activeType,
            // A cached frame, not a live VideoPlayerSurface: two surfaces drawing one player's
            // frame bitmap hit a use-after-free in kdroidFilter 0.10.0's macOS surface.
            thumbnail = url?.let { VideoThumbnailCache.getCached(it) },
            onPlayPause = { if (isVideo) GlobalMediaPlayer.toggleVideoPlayPause() else GlobalMediaPlayer.toggleAudioPlayPause() },
            onSeek = { if (isVideo) GlobalMediaPlayer.seekVideo(it) else GlobalMediaPlayer.seekAudio(it) },
            onToggleMute = { if (isVideo) GlobalMediaPlayer.toggleVideoMute() else GlobalMediaPlayer.toggleAudioMute() },
            onVolumeChange = { if (isVideo) GlobalMediaPlayer.setVideoVolume(it) else GlobalMediaPlayer.setAudioVolume(it) },
            // Captures the url, not the state that changes every tick, so the button can skip.
            onSave = { url?.let { SaveMediaAction.launchSave(it) } },
            saving = url != null && url in savingUrls,
            onFullscreen = GlobalMediaPlayer::toggleFullscreen,
            onStop = { if (isVideo) GlobalMediaPlayer.stopVideo() else GlobalMediaPlayer.stopAudio() },
        )
    }
}

@Composable
private fun rememberIsLoaded(state: StateFlow<MediaPlaybackState>): State<Boolean> = remember(state) { state.map(::isNowPlaying).distinctUntilChanged() }.collectAsState(isNowPlaying(state.value))

/** Something to show in the bar: a loaded file, but not the media Studio's preview of one being edited, which plays only on its stage. */
private fun isNowPlaying(state: MediaPlaybackState) = state.url != null && state.owner !is StudioPreviewOwner

/** The bar itself, driven only by its arguments so it renders without a player. */
@Composable
internal fun NowPlayingBarContent(
    state: MediaPlaybackState,
    type: MediaType,
    thumbnail: ImageBitmap?,
    onPlayPause: () -> Unit,
    onSeek: (Float) -> Unit,
    onToggleMute: () -> Unit,
    onVolumeChange: (Int) -> Unit,
    onSave: () -> Unit,
    onFullscreen: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    saving: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val secondary = colors.onSurfaceVariant

    Column(modifier.fillMaxWidth().background(colors.surfaceContainer)) {
        HorizontalDivider(color = colors.outlineVariant)
        BoxWithConstraints {
            // Narrower windows drop the file name and volume slider, then the artwork and the
            // download and fullscreen buttons, so the seek bar and Stop always keep their room.
            val roomy = maxWidth >= 760.dp
            val compact = maxWidth < 560.dp

            Row(
                // Grows past 56dp when a large font scale makes the labels taller.
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!compact) Artwork(type, thumbnail)

                if (!compact) Spacer(Modifier.width(12.dp))

                FilledIconButton(onClick = onPlayPause, modifier = Modifier.size(36.dp)) {
                    Icon(
                        if (state.isPlaying) MaterialSymbols.Pause else MaterialSymbols.PlayArrow,
                        contentDescription = stringRes(if (state.isPlaying) Res.string.pause else Res.string.play),
                        modifier = Modifier.size(22.dp),
                    )
                }

                Spacer(Modifier.width(12.dp))

                TimeLabel(formatTime(state.currentTime), secondary)
                // Seeking is costly, so a drag seeks once, where it is let go. Keyed on the url so a
                // drag still held when the track changes is dropped instead of seeking the new one.
                key(state.url) {
                    ThinSlider(
                        value = state.position,
                        onValueChange = onSeek,
                        modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                        color = colors.primary,
                        trackColor = colors.onSurface.copy(alpha = 0.15f),
                    )
                }
                TimeLabel(formatTime(state.duration), secondary)

                Spacer(Modifier.width(12.dp))

                BarButton(
                    if (state.isMuted) MaterialSymbols.AutoMirrored.VolumeOff else MaterialSymbols.AutoMirrored.VolumeUp,
                    stringRes(if (state.isMuted) Res.string.muted_button else Res.string.mute_button),
                    onToggleMute,
                )
                if (roomy) {
                    ThinSlider(
                        value = state.volume / 100f,
                        onValueChange = { onVolumeChange((it * 100).toInt()) },
                        modifier = Modifier.width(96.dp).padding(start = 8.dp, end = 8.dp),
                        changesWhileDragging = true,
                        color = secondary,
                        trackColor = colors.onSurface.copy(alpha = 0.15f),
                    )
                }

                if (!compact) {
                    if (saving) {
                        // The save is downloading: a second click would start another.
                        Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = secondary)
                        }
                    } else {
                        BarButton(MaterialSymbols.SaveAlt, stringRes(Res.string.accessibility_download_for_offline), onSave)
                    }
                    if (type == MediaType.VIDEO) {
                        BarButton(MaterialSymbols.Fullscreen, stringRes(Res.string.video_player_settings_action_fullscreen), onFullscreen)
                    }
                }
                BarButton(MaterialSymbols.Close, stringRes(Res.string.close), onStop)
            }
        }
    }
}

/** The video's poster, or a music note for audio, in a 40dp tile. */
@Composable
private fun Artwork(
    type: MediaType,
    thumbnail: ImageBitmap?,
) {
    val shape = RoundedCornerShape(6.dp)
    if (type == MediaType.VIDEO && thumbnail != null) {
        Image(
            bitmap = thumbnail,
            contentDescription = null,
            modifier = Modifier.size(width = 64.dp, height = 40.dp).clip(shape),
            contentScale = ContentScale.Crop,
        )
    } else {
        Box(
            Modifier.size(40.dp).clip(shape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                MaterialSymbols.MusicNote,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
private fun TimeLabel(
    text: String,
    color: Color,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
        color = color,
        maxLines = 1,
    )
}

@Composable
private fun BarButton(
    symbol: MaterialSymbol,
    contentDescription: String,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, modifier = Modifier.size(36.dp)) {
        Icon(symbol, contentDescription = contentDescription, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
    }
}

/**
 * The URL's last path segment, decoded, or null when it is empty or a Blossom content hash
 * (`<sha256>`, `<sha256>.mp4`, `<sha256>.thumb.jpg`), which reads as noise.
 */
internal fun readableFileName(url: String): String? {
    val segment = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
    if (segment.isBlank() || BlossomReadAuthInterceptor.blossomHashOrNull(segment) != null) return null
    // A path keeps '+' literal; only %XX escapes are decoded.
    return runCatching { URLDecoder.decode(segment.replace("+", "%2B"), Charsets.UTF_8) }.getOrDefault(segment)
}
