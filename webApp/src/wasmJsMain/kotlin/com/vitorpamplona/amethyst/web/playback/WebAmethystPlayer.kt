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

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.vitorpamplona.amethyst.commons.playback.CaptionFileParser
import com.vitorpamplona.amethyst.commons.playback.Cue
import com.vitorpamplona.amethyst.commons.ui.playback.player.AmethystPlayer
import com.vitorpamplona.amethyst.commons.ui.playback.player.PlaybackState
import com.vitorpamplona.amethyst.commons.ui.playback.player.PlayerFailure
import com.vitorpamplona.amethyst.commons.ui.playback.player.TextTrack
import com.vitorpamplona.amethyst.commons.ui.playback.player.VideoSize
import com.vitorpamplona.amethyst.commons.ui.playback.player.VideoTrack
import com.vitorpamplona.amethyst.commons.video.isHlsMedia
import com.vitorpamplona.quartz.utils.Log
import kotlin.js.ExperimentalWasmJsInterop

/** A caption file published beside a video, fetched and parsed. */
internal class CaptionFile(
    val language: String?,
    val label: String?,
    val cues: List<Cue>,
)

/**
 * [AmethystPlayer] over the page's `<video>` element, which plays [source]; [mediaId] is the item's
 * own URL, which differs when [source] is a decrypted copy. After every event of the element and
 * every command, [sync] tells the listeners what changed.
 *
 * The browser decides when sound may start: before the user has clicked or typed anywhere in the
 * page, a video it refuses to play aloud plays muted, and one with nothing to show ([isAudio])
 * stays paused.
 *
 * The element streams by itself, so files from servers without CORS headers play too. HLS plays
 * only where the browser does it natively, at the rendition it picks.
 *
 * The page holds the element until [release].
 */
internal class WebAmethystPlayer(
    override val mediaId: String,
    private val source: String,
    private val mimeType: String?,
    private val isAudio: Boolean,
) : AmethystPlayer {
    val element: MediaElement = newMediaElement(mediaStage())
    private val listening = listenToMedia(element, ::onEvent)
    private val listeners = mutableListOf<AmethystPlayer.Listener>()

    private var failure: PlayerFailure? = null
    private var wantsToPlay = false
    private var ended = false
    private var released = false
    private var speed = 1f

    // What the listeners last heard, to fire only on change.
    private var lastPlaying = false
    private var lastState = PlaybackState.IDLE
    private var lastVolume = 1f
    private var lastSize = VideoSize.UNKNOWN
    private var lastTracks = listOf<Boolean>()
    private var lastDuration = AmethystPlayer.TIME_UNSET
    private var lastCues: List<String> = emptyList()

    /** The picture-in-picture window of this player closed. */
    var onPictureInPictureEnded: (() -> Unit)? = null

    // The picture

    /** A frame is there to show; until then the placeholder behind the video stays visible. */
    var hasPicture by mutableStateOf(false)
        private set

    private val surfaces = mutableStateListOf<WebVideoHole>()

    /**
     * Where the picture shows. The element can be in one place, so the newest surface has it: the
     * fullscreen view over the feed's card, which gets it back when that closes.
     */
    val surface: WebVideoHole? get() = surfaces.lastOrNull()

    fun attach(hole: WebVideoHole) {
        surfaces += hole
        placePicture()
    }

    fun detach(hole: WebVideoHole) {
        surfaces -= hole
        placePicture()
    }

    fun placePicture() {
        val hole = surface
        if (hole != null && hasPicture && !hole.isEmpty) {
            showMedia(element, hole.left, hole.top, hole.width, hole.height, hole.fit)
        } else {
            hideMedia(element)
        }
    }

    // State

    override var volume: Float
        get() = if (element.muted) 0f else element.volume.toFloat()
        set(value) {
            val level = value.coerceIn(0f, 1f)
            // iOS browsers ignore the volume and only mute.
            if (level > 0f) element.volume = level.toDouble()
            element.muted = level <= 0f
            sync()
        }

    override val isPlaying: Boolean
        get() = failure == null && !element.paused && !element.ended && element.readyState >= HAVE_FUTURE_DATA

    override var playWhenReady: Boolean
        get() = wantsToPlay
        set(value) {
            if (value) play() else pause()
        }

    override val playbackState: PlaybackState
        get() =
            when {
                failure != null || released -> PlaybackState.IDLE

                ended -> PlaybackState.ENDED

                element.readyState < HAVE_METADATA -> PlaybackState.BUFFERING

                // Paused, it loads no further than the start: that is as ready as it gets.
                !element.paused && element.readyState < HAVE_FUTURE_DATA -> PlaybackState.BUFFERING

                else -> PlaybackState.READY
            }

    override val currentPosition: Long get() = element.currentTime.toMillis()

    // NaN before the metadata, infinite for a live stream.
    override val duration: Long get() = element.duration.let { if (it.isFinite()) it.toMillis() else AmethystPlayer.TIME_UNSET }

    override val bufferedPosition: Long get() = bufferedEnd(element).toMillis()

    // The browser has already applied the rotation and the shape of the pixels.
    override val videoSize: VideoSize
        get() = if (element.videoWidth > 0 && element.videoHeight > 0) VideoSize(element.videoWidth, element.videoHeight) else VideoSize.UNKNOWN

    override val error: PlayerFailure? get() = failure

    override var playbackSpeed: Float
        get() = speed
        set(value) {
            speed = value
            setMediaSpeed(element, value.toDouble())
            notify { onPlaybackSpeedChanged(value) }
        }

    override var repeatOne: Boolean = false

    // Full plays in a row before a looping video pauses on its first frame, as on Android and iOS:
    // one left looping keeps the decoder and network busy after the user stopped watching.
    private var playsCompleted = 0

    // Commands

    override fun play() {
        if (released) return
        playsCompleted = 0
        setWantsToPlay(true)
        if (ended) {
            ended = false
            element.currentTime = 0.0
            notify { onPositionDiscontinuity() }
        }
        if (failure == null) start()
        sync()
    }

    override fun pause() {
        setWantsToPlay(false)
        element.pause()
        sync()
    }

    override fun prepare() {
        if (released) return
        val position = if (ended) 0.0 else element.currentTime
        ended = false
        hasPicture = false
        placePicture()
        if (failure != null) {
            failure = null
            notify { onPlayerErrorChanged(null) }
        }
        if (isHlsMedia(source, mimeType) && !canPlayMediaType(HLS_TYPE)) {
            fail(PlayerFailure("This browser does not play HLS streams", "HLS_NOT_SUPPORTED", isDecoderProblem = true))
            return
        }
        loadMedia(element, source, position)
        if (wantsToPlay) start()
        sync()
    }

    override fun seekTo(positionMs: Long) {
        ended = false
        element.currentTime = positionMs / 1000.0
        notify { onPositionDiscontinuity() }
        sync()
    }

    override fun seekToDefaultPosition() {
        val edge = seekableEnd(element)
        if (element.duration == Double.POSITIVE_INFINITY && edge > 0) seekTo(edge.toMillis()) else seekTo(0)
    }

    private fun start() = playMedia(element, ::onPlayRefused)

    private fun onPlayRefused(errorName: String) {
        // Any other name is a load that was replaced (AbortError) or failed, which 'error' reports.
        if (released || !wantsToPlay || errorName != "NotAllowedError") return
        if (!isAudio && !element.muted) {
            Log.d(TAG) { "The browser wants a click before it plays sound: $mediaId plays muted" }
            element.muted = true
            start()
        } else {
            setWantsToPlay(false)
        }
        sync()
    }

    private fun setWantsToPlay(wants: Boolean) {
        if (wantsToPlay == wants) return
        wantsToPlay = wants
        notify { onPlayWhenReadyChanged(wants) }
    }

    // Tracks

    private val hasMetadata: Boolean get() = failure == null && element.readyState >= HAVE_METADATA

    override val isAudioOnly: Boolean get() = hasMetadata && element.videoWidth == 0

    override val hasVideoTrack: Boolean get() = hasMetadata && element.videoWidth > 0

    override val hasAudioTrack: Boolean get() = isAudioOnly || (hasMetadata && hasSound(element))

    // The browser doesn't say which renditions a stream has, nor let the page pick one.
    override val videoTracks: List<VideoTrack>
        get() {
            val size = videoSize
            if (size == VideoSize.UNKNOWN) return emptyList()
            return listOf(VideoTrack(id = "main", width = size.width, height = size.height, bitrate = 0, selected = true))
        }

    override val hasVideoTrackOverride: Boolean get() = false

    override fun selectVideoTrack(track: VideoTrack) = Unit

    override fun clearVideoTrackOverride() = Unit

    override fun constrainToViewport(
        width: Int,
        height: Int,
    ) = Unit

    // Captions

    private var captionFiles: List<CaptionFile> = emptyList()
    private var selectedCaptions = 0

    val hasCaptionFiles: Boolean get() = captionFiles.isNotEmpty()

    /** Captions published beside the video (NIP-71 `text-track`), which the shared UI draws from [cues]. */
    fun setCaptionFiles(files: List<CaptionFile>) {
        captionFiles = files
        selectedCaptions = 0
        notify { onTracksChanged() }
        sync()
    }

    override val textTracks: List<TextTrack>
        get() =
            captionFiles.mapIndexed { index, file ->
                TextTrack(id = index.toString(), language = file.language, label = file.label, selected = index == selectedCaptions)
            }

    override fun selectTextTrack(track: TextTrack?) {
        if (track != null) selectedCaptions = track.id.toIntOrNull() ?: return
        captionsEnabled = track != null
        notify { onTracksChanged() }
        sync()
    }

    override var captionsEnabled: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            notify { onTracksChanged() }
            sync()
        }

    override val cues: List<String> get() = lastCues

    private fun cuesNow(): List<String> {
        val file = captionFiles.getOrNull(selectedCaptions)
        return if (captionsEnabled && file != null) CaptionFileParser.linesAt(file.cues, currentPosition) else emptyList()
    }

    // Listeners

    override fun addListener(listener: AmethystPlayer.Listener) {
        listeners += listener
    }

    override fun removeListener(listener: AmethystPlayer.Listener) {
        listeners -= listener
    }

    private inline fun notify(call: AmethystPlayer.Listener.() -> Unit) = listeners.toList().forEach { it.call() }

    private fun onEvent(name: String) {
        if (released) return
        when (name) {
            // The user's media keys and the picture-in-picture window play and pause the element
            // directly. Reaching the end pauses it too, which is not somebody pausing it.
            "pause" -> if (element.paused && !element.ended) setWantsToPlay(false)

            "play" -> if (!element.paused) setWantsToPlay(true)

            "ended" -> onEnded()

            "error" -> if (mediaErrorCode(element) != 0) fail(failureOf(mediaErrorCode(element), mediaErrorMessage(element)))

            "leavepictureinpicture" -> onPictureInPictureEnded?.invoke()
        }
        sync()
    }

    private fun onEnded() {
        // Late: a seek or a play already moved on.
        if (!element.ended) return
        if (!repeatOne) {
            ended = true
            setWantsToPlay(false)
            return
        }
        element.currentTime = 0.0
        if (++playsCompleted < MAX_AUTO_PLAYS && wantsToPlay) start() else setWantsToPlay(false)
        notify { onPositionDiscontinuity() }
    }

    private fun fail(newFailure: PlayerFailure) {
        Log.w(TAG) { "Playback failed for $mediaId: ${newFailure.code} ${newFailure.message}" }
        failure = newFailure
        notify { onPlayerErrorChanged(newFailure) }
        sync()
    }

    /** Tells the listeners what changed since they last heard. */
    private fun sync() {
        if (released) return
        if (!hasPicture && hasVideoTrack && element.readyState >= HAVE_CURRENT_DATA) {
            hasPicture = true
            placePicture()
        }
        val playing = isPlaying
        if (playing != lastPlaying) {
            lastPlaying = playing
            notify { onIsPlayingChanged(playing) }
        }
        val state = playbackState
        if (state != lastState) {
            lastState = state
            notify { onPlaybackStateChanged(state) }
        }
        val level = volume
        if (level != lastVolume) {
            lastVolume = level
            notify { onVolumeChanged(level) }
        }
        val size = videoSize
        if (size != lastSize) {
            lastSize = size
            notify { onVideoSizeChanged(size) }
        }
        val tracks = listOf(hasMetadata, hasVideoTrack, hasAudioTrack)
        if (tracks != lastTracks) {
            lastTracks = tracks
            notify { onTracksChanged() }
        }
        val length = duration
        if (length != lastDuration) {
            lastDuration = length
            notify { onTimelineChanged() }
        }
        val lines = cuesNow()
        if (lines != lastCues) {
            lastCues = lines
            notify { onCues(lines) }
        }
    }

    // Last: everything above has its first value by now.
    init {
        prepare()
    }

    /** Stops for good and takes the element out of the page. */
    fun release() {
        if (released) return
        released = true
        listeners.clear()
        surfaces.clear()
        onPictureInPictureEnded = null
        disposeMedia(element, listening)
    }

    private companion object {
        const val TAG = "WebAmethystPlayer"
        const val HLS_TYPE = "application/vnd.apple.mpegurl"
        const val MAX_AUTO_PLAYS = 5

        // HTMLMediaElement.readyState
        const val HAVE_METADATA = 1
        const val HAVE_CURRENT_DATA = 2
        const val HAVE_FUTURE_DATA = 3

        fun Double.toMillis(): Long = if (isNaN()) 0L else (this * 1000).toLong().coerceAtLeast(0L)

        /**
         * The browser's `MediaError`. Code 4 is any source it could not open: a format it does not
         * know, but also a missing file, since it does not tell a page which.
         */
        fun failureOf(
            code: Int,
            message: String,
        ): PlayerFailure {
            val name =
                when (code) {
                    1 -> "MEDIA_ERR_ABORTED"
                    2 -> "MEDIA_ERR_NETWORK"
                    3 -> "MEDIA_ERR_DECODE"
                    4 -> "MEDIA_ERR_SRC_NOT_SUPPORTED"
                    else -> "MEDIA_ERR($code)"
                }
            return PlayerFailure(
                message = message.ifEmpty { name },
                code = name,
                isDecoderProblem = code == 3 || code == 4,
                isNetworkProblem = code == 2,
            )
        }
    }
}
