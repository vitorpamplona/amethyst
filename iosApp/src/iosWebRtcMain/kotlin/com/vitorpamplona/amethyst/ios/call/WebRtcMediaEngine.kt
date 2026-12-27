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
package com.vitorpamplona.amethyst.ios.call

import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.IceServerSpec
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.CallMediaEngine
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.CaptureFormat
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.RtcPeer
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.RtcPeerListener
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCAudioSource
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCAudioTrack
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCCameraVideoCapturer
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCConfiguration
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCContinualGatheringPolicyGatherContinually
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCDefaultVideoDecoderFactory
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCDefaultVideoEncoderFactory
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCIceServer
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCMediaConstraints
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCPeerConnectionFactory
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCSdpSemanticsUnifiedPlan
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCVideoSource
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCVideoTrack
import com.vitorpamplona.quartz.nipACWebRtcCalls.tags.CallType
import com.vitorpamplona.quartz.utils.Log
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVCaptureDeviceFormat
import platform.AVFoundation.AVCaptureDevicePositionBack
import platform.AVFoundation.AVCaptureDevicePositionFront
import platform.AVFoundation.AVFrameRateRange
import platform.AVFoundation.position
import platform.CoreMedia.CMVideoFormatDescriptionGetDimensions
import kotlin.math.abs

private const val TAG = "WebRtcMediaEngine"

/**
 * One call's WebRTC media on iOS, as Android's `CallMediaManager`: the peer-connection factory,
 * the microphone track, and the camera track from [RTCCameraVideoCapturer]. Audio input and output
 * run through `RTCAudioSession`, which CallKit activates ([IosWebRtc.audioSessionDidActivate]).
 */
@OptIn(ExperimentalForeignApi::class)
internal class WebRtcMediaEngine : CallMediaEngine<RTCVideoTrack> {
    private var factory: RTCPeerConnectionFactory? = null
    private var audioSource: RTCAudioSource? = null
    private var audioTrack: RTCAudioTrack? = null
    private var videoSource: RTCVideoSource? = null
    private var videoTrack: RTCVideoTrack? = null
    private var capturer: RTCCameraVideoCapturer? = null
    private var capture = CaptureFormat(1280, 720, 30)
    private var usingFrontCamera = true

    private val _localVideoTrack = MutableStateFlow<RTCVideoTrack?>(null)
    override val localVideoTrack: StateFlow<RTCVideoTrack?> = _localVideoTrack.asStateFlow()

    private val _isVideoEnabled = MutableStateFlow(false)
    override val isVideoEnabled: StateFlow<Boolean> = _isVideoEnabled.asStateFlow()

    private val _isFrontCamera = MutableStateFlow(true)
    override val isFrontCamera: StateFlow<Boolean> = _isFrontCamera.asStateFlow()

    override val isInitialized: Boolean get() = factory != null

    override fun initialize(
        callType: CallType,
        capture: CaptureFormat,
    ) {
        if (factory != null) return
        this.capture = capture
        val created =
            RTCPeerConnectionFactory(
                encoderFactory = RTCDefaultVideoEncoderFactory(),
                decoderFactory = RTCDefaultVideoDecoderFactory(),
            )
        factory = created
        val source = created.audioSourceWithConstraints(null)
        audioSource = source
        audioTrack = created.audioTrackWithSource(source, trackId = "audio0")
        if (callType == CallType.VIDEO) enableVideo()
    }

    override fun createPeer(
        iceServers: List<IceServerSpec>,
        maxVideoBitrateBps: Int?,
        listener: RtcPeerListener<RTCVideoTrack>,
    ): RtcPeer {
        val factory = factory ?: throw IllegalStateException("PeerConnectionFactory not initialized")
        val config =
            RTCConfiguration().apply {
                this.iceServers = iceServers.map { RTCIceServer(uRLStrings = listOf(it.url), username = it.username, credential = it.credential) }
                sdpSemantics = RTCSdpSemanticsUnifiedPlan
                continualGatheringPolicy = RTCContinualGatheringPolicyGatherContinually
            }
        val peer = WebRtcPeer(listener) { this.videoTrack.takeIf { _isVideoEnabled.value } }
        val connection =
            factory.peerConnectionWithConfiguration(
                config,
                constraints = RTCMediaConstraints(mandatoryConstraints = null, optionalConstraints = null),
                delegate = peer.observer,
            ) ?: throw IllegalStateException("peerConnectionWithConfiguration returned nil")
        peer.attach(connection)
        audioTrack?.let { peer.addAudio(it) }
        if (_isVideoEnabled.value) peer.attachLocalVideo(maxVideoBitrateBps)
        return peer
    }

    override fun setAudioMuted(muted: Boolean) {
        audioTrack?.isEnabled = !muted
    }

    override fun enableVideo() {
        val factory = factory ?: return
        if (videoTrack == null) {
            val source = factory.videoSource()
            videoSource = source
            videoTrack = factory.videoTrackWithSource(source, trackId = "video0")
        }
        videoTrack?.isEnabled = true
        _localVideoTrack.value = videoTrack
        _isVideoEnabled.value = true
        startCamera()
    }

    override fun disableVideo() {
        videoTrack?.isEnabled = false
        stopCamera()
        _isVideoEnabled.value = false
    }

    override fun switchCamera() {
        if (capturer == null) return
        usingFrontCamera = !usingFrontCamera
        stopCamera()
        startCamera()
        _isFrontCamera.value = usingFrontCamera
    }

    private fun startCamera() {
        if (capturer != null) return
        val source = videoSource ?: return
        val devices = RTCCameraVideoCapturer.captureDevices().filterIsInstance<AVCaptureDevice>()
        val wanted = if (usingFrontCamera) AVCaptureDevicePositionFront else AVCaptureDevicePositionBack
        val device = devices.firstOrNull { it.position == wanted } ?: devices.firstOrNull()
        if (device == null) {
            // The simulator has no camera: the call goes on without local video.
            Log.w(TAG) { "No camera to capture from" }
            return
        }
        val format = bestFormat(device) ?: return
        val fps =
            format.videoSupportedFrameRateRanges
                .filterIsInstance<AVFrameRateRange>()
                .maxOfOrNull { it.maxFrameRate }
                ?.let { minOf(it, capture.fps.toDouble()) }
                ?.toLong() ?: capture.fps.toLong()
        val created = RTCCameraVideoCapturer(delegate = source)
        capturer = created
        created.startCaptureWithDevice(device, format = format, fps = fps) { error ->
            if (error != null) Log.w(TAG) { "Camera capture failed: ${error.localizedDescription}" }
        }
    }

    /** The format closest to the call settings' resolution. */
    private fun bestFormat(device: AVCaptureDevice): AVCaptureDeviceFormat? =
        RTCCameraVideoCapturer
            .supportedFormatsForDevice(device)
            .filterIsInstance<AVCaptureDeviceFormat>()
            .minByOrNull { format ->
                CMVideoFormatDescriptionGetDimensions(format.formatDescription).useContents {
                    abs(width - capture.width) + abs(height - capture.height)
                }
            }

    private fun stopCamera() {
        capturer?.stopCapture()
        capturer = null
    }

    override fun dispose() {
        stopCamera()
        audioTrack?.isEnabled = false
        videoTrack?.isEnabled = false
        audioTrack = null
        audioSource = null
        videoTrack = null
        videoSource = null
        factory = null
        _localVideoTrack.value = null
        _isVideoEnabled.value = false
    }
}
