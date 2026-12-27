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

package com.vitorpamplona.amethyst.web.call

import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.IceServerSpec
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.CallMediaEngine
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.CaptureFormat
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.RtcPeer
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.RtcPeerListener
import com.vitorpamplona.quartz.nipACWebRtcCalls.tags.CallType
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny

private const val TAG = "WebCallMediaEngine"

/** What the browser answered when asked for a microphone, a camera or a screen. */
internal enum class DeviceAnswer {
    OPEN,

    /** The user said no, now or on an earlier visit. */
    BLOCKED,

    /** There is none, or another app holds it. */
    UNAVAILABLE,
}

/**
 * One call's media in a browser, as Android's `CallMediaManager`: the microphone, the camera, a
 * shared screen, and the connections they go out on.
 *
 * A browser asks the user for a device while it opens it, and answers later, so [open] and
 * [openCamera] do both before the shared session's [initialize] or [enableVideo] use them.
 */
internal class WebCallMediaEngine : CallMediaEngine<MediaTrack> {
    private var capture = CaptureFormat(1280, 720, 30)
    private var microphone: MediaTrack? = null
    private var camera: MediaTrack? = null
    private var screen: MediaTrack? = null
    private var outputId = ""
    private var muted = false
    private var switching = false
    private var disposed = false
    private var cameraWatch: JsAny? = null
    private val peers = LinkedHashSet<WebRtcPeer>()

    override var isInitialized = false
        private set

    private val _localVideoTrack = MutableStateFlow<MediaTrack?>(null)
    override val localVideoTrack: StateFlow<MediaTrack?> = _localVideoTrack.asStateFlow()

    private val _isVideoEnabled = MutableStateFlow(false)
    override val isVideoEnabled: StateFlow<Boolean> = _isVideoEnabled.asStateFlow()

    private val _isFrontCamera = MutableStateFlow(true)
    override val isFrontCamera: StateFlow<Boolean> = _isFrontCamera.asStateFlow()

    private val _isScreenSharing = MutableStateFlow(false)
    val isScreenSharing: StateFlow<Boolean> = _isScreenSharing.asStateFlow()

    /** Whether there is more than one camera. */
    private val _canSwitchCamera = MutableStateFlow(false)
    val canSwitchCamera: StateFlow<Boolean> = _canSwitchCamera.asStateFlow()

    /** The browser took the camera away: it was unplugged, or its permission withdrawn. */
    var onCameraLost: () -> Unit = {}

    /** The same for the microphone in use. */
    var onMicrophoneLost: () -> Unit = {}

    // One question to the user at a time: a call accepted while another waits for the devices uses what that one gets.
    private val devices = Mutex()

    // ---- Devices ----

    /** Opens the microphone, and the camera [withCamera]. A video call without a camera goes on with sound only. */
    suspend fun open(
        withCamera: Boolean,
        capture: CaptureFormat,
    ): DeviceAnswer =
        devices.withLock {
            this.capture = capture
            val wantsCamera = withCamera && camera == null
            if (disposed) return DeviceAnswer.UNAVAILABLE
            if (microphone != null && !wantsCamera) return DeviceAnswer.OPEN
            val answer = ask(microphone = microphone == null, camera = wantsCamera)
            if (answer != DeviceAnswer.UNAVAILABLE || !wantsCamera || disposed) return answer
            if (microphone != null) DeviceAnswer.OPEN else ask(microphone = true, camera = false)
        }

    /** Opens the camera for [enableVideo]. */
    suspend fun openCamera(capture: CaptureFormat): DeviceAnswer =
        devices.withLock {
            this.capture = capture
            when {
                disposed -> DeviceAnswer.UNAVAILABLE
                camera != null -> DeviceAnswer.OPEN
                else -> ask(microphone = false, camera = true)
            }
        }

    /** After [onMicrophoneLost]: goes on with the microphone the browser picks next. */
    suspend fun reopenMicrophone(): DeviceAnswer = devices.withLock { if (disposed) DeviceAnswer.OPEN else ask(microphone = true, camera = false) }

    private suspend fun ask(
        microphone: Boolean,
        camera: Boolean,
    ): DeviceAnswer =
        suspendCancellableCoroutine { continuation ->
            openDevices(
                microphone,
                camera,
                capture.width,
                capture.height,
                capture.fps,
                onOpened = { sound, picture ->
                    if (disposed) {
                        // The call ended while the browser was asking.
                        sound?.stop()
                        picture?.stop()
                    } else {
                        sound?.let(::keepMicrophone)
                        picture?.let(::keepCamera)
                    }
                    if (continuation.isActive) continuation.resume(if (disposed) DeviceAnswer.UNAVAILABLE else DeviceAnswer.OPEN)
                },
                onFailed = { name ->
                    Log.w(TAG) { "No device (microphone=$microphone, camera=$camera): $name" }
                    if (continuation.isActive) continuation.resume(answerOf(name))
                },
            )
        }

    private fun answerOf(errorName: String) = if (errorName == "NotAllowedError" || errorName == "SecurityError") DeviceAnswer.BLOCKED else DeviceAnswer.UNAVAILABLE

    private fun keepMicrophone(track: MediaTrack) {
        track.enabled = !muted
        microphone?.takeIf { it != track }?.stop()
        microphone = track
        onTrackEnded(track) { if (!disposed && microphone == track) onMicrophoneLost() }
        peers.forEach { it.replaceMicrophone(track) }
    }

    private fun keepCamera(track: MediaTrack) {
        camera?.takeIf { it != track }?.stop()
        camera = track
        _isFrontCamera.value = !looksAway(track)
        onTrackEnded(track) { if (camera == track) onCameraLost() }
        // Counted only now: before the permission, browsers show at most one camera.
        if (cameraWatch == null) cameraWatch = watchCameras { _canSwitchCamera.value = it > 1 }
    }

    // ---- CallMediaEngine ----

    override fun initialize(
        callType: CallType,
        capture: CaptureFormat,
    ) {
        if (isInitialized) return
        check(microphone != null) { "The microphone is not open" }
        isInitialized = true
        if (callType == CallType.VIDEO && camera != null) enableVideo()
    }

    override fun createPeer(
        iceServers: List<IceServerSpec>,
        maxVideoBitrateBps: Int?,
        listener: RtcPeerListener<MediaTrack>,
    ): RtcPeer {
        val sound = checkNotNull(microphone) { "The microphone is not open" }
        val peer = WebRtcPeer(iceServers, listener, camera = { camera }, screen = { screen }, onDisposed = { peers.remove(it) })
        peers += peer
        peer.addMicrophone(sound)
        if (outputId.isNotEmpty()) peer.playOn(outputId)
        peer.capVideo(maxVideoBitrateBps)
        if (_isVideoEnabled.value) peer.attachLocalVideo(maxVideoBitrateBps) else peer.updateVideo()
        return peer
    }

    override fun setAudioMuted(muted: Boolean) {
        this.muted = muted
        microphone?.enabled = !muted
    }

    override fun enableVideo() {
        val track = camera ?: return
        _localVideoTrack.value = track
        _isVideoEnabled.value = true
    }

    /** Closes the camera, so its light goes out. */
    override fun disableVideo() {
        _isVideoEnabled.value = false
        _localVideoTrack.value = null
        camera?.stop()
        camera = null
    }

    override fun switchCamera() {
        val current = camera ?: return
        if (switching) return
        switching = true
        openOtherCamera(
            current,
            capture.width,
            capture.height,
            capture.fps,
            onOpened = { track ->
                switching = false
                // Turned off, or the call over, while it opened.
                if (disposed || camera != current) {
                    track.stop()
                } else {
                    keepCamera(track)
                    if (_isVideoEnabled.value) _localVideoTrack.value = track
                    peers.forEach { it.updateVideo() }
                }
            },
            onFailed = { name ->
                switching = false
                Log.w(TAG) { "No camera to switch to: $name" }
                if (!disposed && camera == current) onCameraLost()
            },
        )
    }

    // ---- Screen ----

    /** Shares what the user picks in place of the camera, as on Android. */
    suspend fun startScreenShare(): DeviceAnswer {
        if (screen != null) return DeviceAnswer.OPEN
        return suspendCancellableCoroutine { continuation ->
            openScreen(
                onOpened = { track ->
                    if (disposed) {
                        track.stop()
                    } else {
                        screen = track
                        _isScreenSharing.value = true
                        onTrackEnded(track) { if (screen == track) stopScreenShare() }
                        peers.forEach { it.updateVideo() }
                    }
                    if (continuation.isActive) continuation.resume(DeviceAnswer.OPEN)
                },
                onFailed = { name ->
                    Log.d(TAG) { "No screen to share: $name" }
                    if (continuation.isActive) continuation.resume(answerOf(name))
                },
            )
        }
    }

    fun stopScreenShare() {
        val track = screen ?: return
        screen = null
        _isScreenSharing.value = false
        peers.forEach { it.updateVideo() }
        track.stop()
    }

    // ---- Sound ----

    fun playOn(outputId: String) {
        this.outputId = outputId
        peers.forEach { it.playOn(outputId) }
    }

    override fun dispose() {
        if (disposed) return
        disposed = true
        cameraWatch?.let(::stopWatchingDevices)
        cameraWatch = null
        stopScreenShare()
        disableVideo()
        microphone?.stop()
        microphone = null
        isInitialized = false
    }
}
