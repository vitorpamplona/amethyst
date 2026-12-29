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
import com.vitorpamplona.amethyst.commons.video.hls.NO_HLS_RENDITION_CAP
import com.vitorpamplona.amethyst.commons.video.hls.bestHlsRenditionFor
import com.vitorpamplona.amethyst.commons.video.isHlsMedia
import com.vitorpamplona.quartz.utils.Log
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.get
import kotlin.js.length
import kotlin.math.abs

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
 * The element streams by itself, so files from servers without CORS headers play too. HLS goes
 * through hls.js ([HlsStream]), which can read only servers with those headers. Safari plays it
 * itself, at the rendition it picks, and so does any other browser that can when hls.js could not.
 *
 * The page holds the element until [release].
 */
internal class WebAmethystPlayer(
    override val mediaId: String,
    private var source: String,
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
    private var lastVideoTracks = emptyList<VideoTrack>()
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

    // The HLS stream on the element, when hls.js plays it. A stream that is still opening is null.

    private var hls: HlsStream? = null
    private var opening = false

    // Counts prepare() calls, so a library that arrives late is dropped if another came since.
    private var prepareCount = 0

    // hls.js gave up, for this reason, and the browser's own HLS has its turn.
    private var failureOfHls: PlayerFailure? = null
    private var recoveries = 0
    private var recoveredAt = 0L

    // Where a failed stream was, for the next prepare().
    private var resumeAt = 0.0

    private fun openStream(position: Double) {
        if (prefersNativeHls()) {
            loadMedia(element, source, position)
            return
        }
        opening = true
        val attempt = ++prepareCount
        loadHlsLibrary(
            onLoaded = { library ->
                if (!released && attempt == prepareCount) {
                    opening = false
                    hls =
                        openHls(
                            library = library,
                            media = element,
                            url = source,
                            position = position,
                            bandwidth = measuredBandwidth,
                            // Attaching starts the element over, paused.
                            onAttached = { if (wantsToPlay) start() },
                            onChange = ::onStreamChanged,
                            onError = ::onStreamError,
                        )
                    if (wantsToPlay) hls?.play()
                }
            },
            onFailed = { reason ->
                if (!released && attempt == prepareCount) {
                    opening = false
                    failStream(PlayerFailure(reason, "HLS_NOT_AVAILABLE", isDecoderProblem = true))
                }
            },
        )
    }

    private fun closeStream() {
        // Whatever is still opening is not wanted any more.
        prepareCount++
        opening = false
        val stream = hls ?: return
        hls = null
        stream.bandwidth().let { if (it > 0) measuredBandwidth = it }
        stream.destroy()
    }

    private fun onStreamChanged() {
        if (released || hls == null) return
        applyRenditions()
        applyStreamCaptions()
        sync()
    }

    private fun onStreamError(
        type: String,
        detail: String,
        message: String,
        status: Int,
        refused: Boolean,
    ) {
        if (released || hls == null) return
        val decoding = type != "networkError"
        if (decoding && recoverStream()) return
        failStream(
            PlayerFailure(
                message = message,
                code = if (refused) "HLS_REFUSED_BY_SERVER" else "HLS_" + upperSnakeCase(detail) + if (status >= 400) " ($status)" else "",
                isDecoderProblem = decoding,
                isNetworkProblem = !decoding,
                isRefusedToWebApps = refused,
            ),
        )
    }

    /** Starts the element over after a decoder error, unless it only fails again at the same place. */
    private fun recoverStream(): Boolean {
        val stream = hls ?: return false
        val position = currentPosition
        if (abs(position - recoveredAt) > RECOVERY_PROGRESS_MS) recoveries = 0
        if (recoveries >= MAX_RECOVERIES) return false
        recoveries++
        recoveredAt = position
        Log.d(TAG) { "Recovering $mediaId at $position, attempt $recoveries" }
        stream.recover()
        return true
    }

    /** hls.js gave up. The browser's own HLS, where it has one, reads servers without CORS headers too. */
    private fun failStream(newFailure: PlayerFailure) {
        val started = hasPicture || currentPosition > 0
        resumeAt = if (element.duration.isFinite()) element.currentTime else 0.0
        closeStream()
        if (!started && canPlayMediaType(HLS_TYPE)) {
            Log.d(TAG) { "hls.js could not play $mediaId (${newFailure.code}): the browser tries" }
            failureOfHls = newFailure
            loadMedia(element, source, resumeAt)
            if (wantsToPlay) start()
            sync()
        } else {
            hasPicture = false
            placePicture()
            fail(newFailure)
        }
    }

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

    /** While [source] is an address no browser opens, because no server was found for it: looks again. */
    var findSource: ((onFound: (String) -> Unit) -> Unit)? = null

    override fun prepare() {
        if (released) return
        triedReading = false
        findSource?.invoke { found ->
            if (findSource == null) return@invoke
            findSource = null
            source = found
            prepare()
        }
        val position = if (ended) 0.0 else maxOf(element.currentTime.takeIf { element.duration.isFinite() } ?: 0.0, resumeAt)
        resumeAt = 0.0
        ended = false
        closeStream()
        failureOfHls = null
        recoveries = 0
        hasPicture = false
        placePicture()
        if (failure != null) {
            failure = null
            notify { onPlayerErrorChanged(null) }
        }
        if (isHlsMedia(source, mimeType)) openStream(position) else loadFile(position)
        if (wantsToPlay) start()
        sync()
    }

    /**
     * Audio is asked for with CORS, so that the visualizer may read it ([BrowserAudioSpectrum]). A server
     * that doesn't allow that is asked again without, and remembered.
     */
    private fun loadFile(position: Double) {
        asksForReading = isAudio && source.startsWith("http") && !triedReading && serverOf(source) !in serversWithoutCors
        askToRead(element, asksForReading)
        loadMedia(element, source, position)
    }

    private var asksForReading = false

    // The server is remembered once the file did open without: it may have been any other failure.
    private var triedReading = false

    private fun loadWithoutReading() {
        triedReading = true
        val position = element.currentTime
        loadFile(position)
        if (wantsToPlay) start()
    }

    override fun seekTo(positionMs: Long) {
        ended = false
        resumeAt = 0.0
        element.currentTime = positionMs / 1000.0
        hls?.wake()
        notify { onPositionDiscontinuity() }
        sync()
    }

    override fun seekToDefaultPosition() {
        val edge = hls?.liveEdge()?.takeIf { it > 0 } ?: seekableEnd(element)
        if (element.duration == Double.POSITIVE_INFINITY && edge > 0) seekTo(edge.toMillis()) else seekTo(0)
    }

    private fun start() {
        // Nothing is on the element yet: attaching the stream starts it.
        if (!opening) playMedia(element, ::onPlayRefused)
    }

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
        if (wants) hls?.play() else hls?.rest()
        notify { onPlayWhenReadyChanged(wants) }
    }

    // Tracks

    private val hasMetadata: Boolean get() = failure == null && element.readyState >= HAVE_METADATA

    override val isAudioOnly: Boolean get() = hasMetadata && element.videoWidth == 0

    override val hasVideoTrack: Boolean get() = hasMetadata && element.videoWidth > 0

    override val hasAudioTrack: Boolean get() = isAudioOnly || (hasMetadata && (hls?.hasAudio() == true || hasSound(element)))

    /** A stream's renditions. The browser's own HLS player doesn't tell a page which there are. */
    override val videoTracks: List<VideoTrack>
        get() {
            val renditions = renditions()
            if (renditions.size > 1) return renditions
            val size = videoSize
            if (size == VideoSize.UNKNOWN) return emptyList()
            return listOf(VideoTrack(id = "main", width = size.width, height = size.height, bitrate = 0, selected = true))
        }

    private fun renditions(): List<VideoTrack> {
        val stream = hls ?: return emptyList()
        val levels = stream.levels()
        val current = stream.currentLevel()
        return (0 until levels.length).mapNotNull { index ->
            levels[index]?.let { level ->
                VideoTrack(
                    id = index.toString(),
                    width = level.width,
                    height = level.height,
                    bitrate = level.bitrate,
                    selected = index == current,
                    codecs = level.codecs.ifEmpty { null },
                    frameRate = level.frameRate.toFloat(),
                )
            }
        }
    }

    // Kept here, since a retry opens the stream anew: the pinned rendition, and the size of the view.
    private var pinned: VideoTrack? = null
    private var viewWidth = 0
    private var viewHeight = 0

    override val hasVideoTrackOverride: Boolean get() = pinned != null

    override fun selectVideoTrack(track: VideoTrack) {
        val index = track.id.toIntOrNull() ?: return
        pinned = track
        pinnedOn = hls
        hls?.pin(index)
        notify { onTracksChanged() }
    }

    override fun clearVideoTrackOverride() {
        pinned = null
        hls?.pin(-1)
        notify { onTracksChanged() }
    }

    override fun constrainToViewport(
        width: Int,
        height: Int,
    ) {
        if (width <= 0 || height <= 0) return
        viewWidth = width
        viewHeight = height
        applyViewport(renditions())
    }

    private fun applyViewport(renditions: List<VideoTrack>) {
        val stream = hls ?: return
        if (renditions.isEmpty()) return
        val cap = if (viewWidth > 0) bestHlsRenditionFor(viewWidth, viewHeight, renditions.map { it.width to it.height }) else NO_HLS_RENDITION_CAP
        stream.capAt(cap)
    }

    /** The view's limit and the pinned rendition, on the renditions there are now: they may be new, or fewer. */
    private fun applyRenditions() {
        val stream = hls ?: return
        val renditions = renditions()
        applyViewport(renditions)
        val wanted = pinned ?: return
        if (renditions.isEmpty() || stream.isPinned()) return
        // hls.js lets go of a rendition that keeps failing, and picks another by itself.
        val index =
            if (pinnedOn === stream) {
                -1
            } else {
                renditions.indexOfFirst { it.width == wanted.width && it.height == wanted.height && it.bitrate == wanted.bitrate }
            }
        pinnedOn = stream
        if (index < 0) pinned = null else stream.pin(index)
    }

    // The stream the pin was last applied to.
    private var pinnedOn: HlsStream? = null

    // Captions

    // The published files come first in [textTracks], then the stream's own subtitles.
    private var captionFiles: List<CaptionFile> = emptyList()
    private var streamCaptions: List<TextTrack> = emptyList()
    private var selectedCaptions = 0

    val hasCaptionFiles: Boolean get() = captionFiles.isNotEmpty()

    /** Captions published beside the video (NIP-71 `text-track`), which the shared UI draws from [cues]. */
    fun setCaptionFiles(files: List<CaptionFile>) {
        captionFiles = files
        selectedCaptions = 0
        applyStreamCaptions()
        notify { onTracksChanged() }
        sync()
    }

    override val textTracks: List<TextTrack>
        get() =
            captionFiles.mapIndexed { index, file ->
                TextTrack(id = index.toString(), language = file.language, label = file.label, selected = index == selectedCaptions)
            } +
                streamCaptions.mapIndexed { index, track ->
                    val position = captionFiles.size + index
                    track.copy(id = position.toString(), selected = position == selectedCaptions)
                }

    /** Re-reads the stream's subtitles, and has it load the selected ones only. */
    private fun applyStreamCaptions() {
        val stream = hls
        val tracks = stream?.subtitles()
        streamCaptions =
            (0 until (tracks?.length ?: 0)).mapNotNull { index ->
                tracks?.get(index)?.let { TextTrack(id = "", language = it.language.ifEmpty { null }, label = it.name.ifEmpty { null }, selected = false) }
            }
        val index = selectedCaptions - captionFiles.size
        stream?.selectSubtitles(if (captionsEnabled && index in streamCaptions.indices) index else -1)
    }

    override fun selectTextTrack(track: TextTrack?) {
        if (track != null) selectedCaptions = track.id.toIntOrNull() ?: return
        captionsEnabled = track != null
        applyStreamCaptions()
        notify { onTracksChanged() }
        sync()
    }

    override var captionsEnabled: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            applyStreamCaptions()
            notify { onTracksChanged() }
            sync()
        }

    override val cues: List<String> get() = lastCues

    private fun cuesNow(): List<String> {
        if (!captionsEnabled) return emptyList()
        val file = captionFiles.getOrNull(selectedCaptions)
        if (file != null) return CaptionFileParser.linesAt(file.cues, currentPosition)
        if (streamCaptions.isEmpty()) return emptyList()
        return hls
            ?.cues()
            ?.lines()
            ?.filter { it.isNotBlank() }
            .orEmpty()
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

            "loadedmetadata" -> if (triedReading && !asksForReading) serversWithoutCors += serverOf(source)

            "error" -> if (mediaErrorCode(element) != 0) onMediaError(failureOf(mediaErrorCode(element), mediaErrorMessage(element)))

            "leavepictureinpicture" -> onPictureInPictureEnded?.invoke()
        }
        sync()
    }

    private fun onMediaError(newFailure: PlayerFailure) {
        when {
            asksForReading && element.readyState < HAVE_METADATA -> loadWithoutReading()
            hls == null -> fail(failureOfHls?.takeIf { !hasPicture } ?: newFailure)
            !recoverStream() -> failStream(newFailure)
        }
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
        val renditions = renditions()
        if (tracks != lastTracks || renditions != lastVideoTracks) {
            lastTracks = tracks
            lastVideoTracks = renditions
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
        closeStream()
        disposeMedia(element, listening)
    }

    private companion object {
        const val TAG = "WebAmethystPlayer"

        val serversWithoutCors = HashSet<String>()

        fun serverOf(url: String): String = url.substringAfter("://").substringBefore('/')

        const val HLS_TYPE = "application/vnd.apple.mpegurl"
        const val MAX_AUTO_PLAYS = 5

        // Decoder errors in a row, without this much played between them, before a stream has failed.
        const val MAX_RECOVERIES = 2
        const val RECOVERY_PROGRESS_MS = 3_000L

        /** What the last stream measured, in bits per second: the next one starts at a fitting quality. */
        private var measuredBandwidth = 0.0

        /** `manifestLoadError` as MANIFEST_LOAD_ERROR, like the other platforms' codes. */
        fun upperSnakeCase(name: String): String = name.replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").uppercase()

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
