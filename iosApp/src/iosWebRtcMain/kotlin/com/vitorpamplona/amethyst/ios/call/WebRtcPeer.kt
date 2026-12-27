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

import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.IceCandidateData
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.SdpType
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.SignalingState
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.RtcPeer
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.RtcPeerListener
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCAudioTrack
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCDataChannel
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCIceCandidate
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCIceConnectionState
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCIceConnectionStateConnected
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCIceConnectionStateFailed
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCIceGatheringState
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCMediaConstraints
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCMediaStream
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCPeerConnection
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCPeerConnectionDelegateProtocol
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCRtpEncodingParameters
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCRtpReceiver
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCRtpSender
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCSdpTypeAnswer
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCSdpTypeOffer
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCSdpTypeRollback
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCSessionDescription
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCSignalingState
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCSignalingStateClosed
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCSignalingStateHaveLocalOffer
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCSignalingStateHaveLocalPrAnswer
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCSignalingStateHaveRemoteOffer
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCSignalingStateHaveRemotePrAnswer
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCSignalingStateStable
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCVideoFrame
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCVideoRendererProtocol
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCVideoTrack
import com.vitorpamplona.quartz.utils.Log
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCSignatureOverride
import platform.CoreGraphics.CGSize
import platform.Foundation.NSError
import platform.Foundation.NSNumber
import platform.darwin.NSObject
import kotlin.concurrent.Volatile

private const val TAG = "WebRtcPeer"

private val RECEIVE_ALL = mapOf<Any?, Any?>("OfferToReceiveAudio" to "true", "OfferToReceiveVideo" to "true")

/**
 * One RTCPeerConnection, as Android's `WebRtcCallSession` + `WebRtcPeerSessionAdapter`: unified
 * plan, continual gathering, one ICE restart on failure before giving up, and the remote camera
 * reported with a frame counter so the shared session can tell a live camera from a frozen one.
 *
 * WebRTC calls [observer] on its signaling thread; [listener] hops to the call's scope.
 */
@OptIn(ExperimentalForeignApi::class)
internal class WebRtcPeer(
    private val listener: RtcPeerListener<RTCVideoTrack>,
    private val localVideo: () -> RTCVideoTrack?,
) : RtcPeer {
    @Volatile private var connection: RTCPeerConnection? = null

    @Volatile private var iceRestartAttempted = false
    private var videoSender: RTCRtpSender? = null
    private var remoteVideo: RTCVideoTrack? = null

    /** Counts the remote camera's frames; the frames themselves go to the video views. */
    private val frameCounter =
        object : NSObject(), RTCVideoRendererProtocol {
            override fun setSize(size: CValue<CGSize>) {}

            override fun renderFrame(frame: RTCVideoFrame?) {
                if (frame != null) listener.onRemoteVideoFrame()
            }
        }

    val observer = Observer()

    fun attach(connection: RTCPeerConnection) {
        this.connection = connection
    }

    fun addAudio(track: RTCAudioTrack) {
        connection?.addTrack(track, streamIds = emptyList<String>())
    }

    override fun attachLocalVideo(maxVideoBitrateBps: Int?) {
        if (videoSender != null) return
        val track = localVideo() ?: return
        val sender = connection?.addTrack(track, streamIds = emptyList<String>()) ?: return
        if (maxVideoBitrateBps != null) {
            val params = sender.parameters
            params.encodings.filterIsInstance<RTCRtpEncodingParameters>().forEach { it.maxBitrateBps = NSNumber(int = maxVideoBitrateBps) }
            sender.parameters = params
        }
        videoSender = sender
    }

    override fun detachLocalVideo() {
        val sender = videoSender ?: return
        videoSender = null
        connection?.removeTrack(sender)
    }

    // ---- PeerSession ----

    override fun getSignalingState(): SignalingState? =
        when (connection?.signalingState) {
            null -> null
            RTCSignalingStateStable -> SignalingState.STABLE
            RTCSignalingStateHaveLocalOffer -> SignalingState.HAVE_LOCAL_OFFER
            RTCSignalingStateHaveRemoteOffer -> SignalingState.HAVE_REMOTE_OFFER
            RTCSignalingStateHaveLocalPrAnswer -> SignalingState.HAVE_LOCAL_PRANSWER
            RTCSignalingStateHaveRemotePrAnswer -> SignalingState.HAVE_REMOTE_PRANSWER
            RTCSignalingStateClosed -> SignalingState.CLOSED
            else -> null
        }

    override fun setRemoteDescription(
        type: SdpType,
        sdp: String,
    ) {
        val rtcType = if (type == SdpType.OFFER) RTCSdpTypeOffer else RTCSdpTypeAnswer
        connection?.setRemoteDescription(RTCSessionDescription(type = rtcType, sdp = sdp)) { error ->
            if (error != null) {
                Log.e(TAG) { "setRemoteDescription($type) failed: ${error.localizedDescription}" }
                listener.onError("SDP error: ${error.localizedDescription}")
            }
        }
    }

    override fun addIceCandidate(candidate: IceCandidateData) {
        val rtcCandidate = RTCIceCandidate(sdp = candidate.sdp, sdpMLineIndex = candidate.sdpMLineIndex, sdpMid = candidate.sdpMid)
        connection?.addIceCandidate(rtcCandidate) { error ->
            if (error != null) Log.d(TAG) { "addIceCandidate failed: ${error.localizedDescription}" }
        }
    }

    override fun createOffer(onSdpCreated: (String) -> Unit) = describe(offer = true, RECEIVE_ALL, "offer", onSdpCreated)

    override fun createAnswer(onSdpCreated: (String) -> Unit) = describe(offer = false, RECEIVE_ALL, "answer", onSdpCreated)

    /** Creates an offer or answer, sets it as the local description, and hands its SDP on. */
    private fun describe(
        offer: Boolean,
        mandatory: Map<Any?, Any?>,
        label: String,
        onSdpCreated: (String) -> Unit,
        onFailure: () -> Unit = {},
    ) {
        val pc = connection ?: return
        val constraints = RTCMediaConstraints(mandatoryConstraints = mandatory, optionalConstraints = null)
        val completion = { sdp: RTCSessionDescription?, error: NSError? ->
            if (sdp == null) {
                Log.e(TAG) { "Create $label failed: ${error?.localizedDescription}" }
                listener.onError("Create $label failed: ${error?.localizedDescription}")
                onFailure()
            } else {
                pc.setLocalDescription(sdp) { setError ->
                    if (setError != null) {
                        Log.e(TAG) { "setLocalDescription($label) failed: ${setError.localizedDescription}" }
                        listener.onError("SDP error: ${setError.localizedDescription}")
                    }
                }
                onSdpCreated(sdp.sdp)
            }
        }
        if (offer) pc.offerForConstraints(constraints, completion) else pc.answerForConstraints(constraints, completion)
    }

    override fun rollback(onDone: () -> Unit) {
        connection?.setLocalDescription(RTCSessionDescription(type = RTCSdpTypeRollback, sdp = "")) { error ->
            if (error == null) {
                onDone()
            } else {
                Log.e(TAG) { "Rollback failed: ${error.localizedDescription}" }
                listener.onError("Rollback failed: ${error.localizedDescription}")
            }
        }
    }

    private fun restartIce() {
        describe(
            offer = true,
            mandatory = RECEIVE_ALL + ("IceRestart" to "true"),
            label = "ICE restart offer",
            onSdpCreated = { listener.onIceRestartOffer(it) },
            onFailure = {
                listener.onError("Connection failed - check network")
                listener.onDisconnected()
            },
        )
    }

    override fun triggerIceRestart() {
        iceRestartAttempted = false
        restartIce()
    }

    override fun dispose() {
        val pc = connection ?: return
        connection = null
        remoteVideo?.removeRenderer(frameCounter)
        remoteVideo = null
        videoSender = null
        pc.delegate = null
        pc.close()
    }

    // ---- RTCPeerConnectionDelegate ----

    inner class Observer :
        NSObject(),
        RTCPeerConnectionDelegateProtocol {
        @ObjCSignatureOverride
        override fun peerConnection(
            peerConnection: RTCPeerConnection,
            didChangeSignalingState: RTCSignalingState,
        ) {
            Log.d(TAG) { "Signaling state: $didChangeSignalingState" }
        }

        @ObjCSignatureOverride
        override fun peerConnection(
            peerConnection: RTCPeerConnection,
            didAddStream: RTCMediaStream,
        ) {
            didAddStream.videoTracks
                .filterIsInstance<RTCVideoTrack>()
                .firstOrNull()
                ?.let { onRemoteVideo(it) }
        }

        @ObjCSignatureOverride
        override fun peerConnection(
            peerConnection: RTCPeerConnection,
            didRemoveStream: RTCMediaStream,
        ) {
            // Plan-B only; unified plan reports receivers.
        }

        override fun peerConnectionShouldNegotiate(peerConnection: RTCPeerConnection) {
            listener.onRenegotiationNeeded()
        }

        @ObjCSignatureOverride
        override fun peerConnection(
            peerConnection: RTCPeerConnection,
            didChangeIceConnectionState: RTCIceConnectionState,
        ) {
            Log.d(TAG) { "ICE connection state: $didChangeIceConnectionState" }
            when (didChangeIceConnectionState) {
                RTCIceConnectionStateConnected -> {
                    iceRestartAttempted = false
                    listener.onConnected()
                }

                RTCIceConnectionStateFailed -> {
                    if (!iceRestartAttempted) {
                        iceRestartAttempted = true
                        restartIce()
                    } else {
                        listener.onError("Connection failed - check network")
                        listener.onDisconnected()
                    }
                }

                else -> {}
            }
        }

        @ObjCSignatureOverride
        override fun peerConnection(
            peerConnection: RTCPeerConnection,
            didChangeIceGatheringState: RTCIceGatheringState,
        ) {
            Log.d(TAG) { "ICE gathering state: $didChangeIceGatheringState" }
        }

        override fun peerConnection(
            peerConnection: RTCPeerConnection,
            didGenerateIceCandidate: RTCIceCandidate,
        ) {
            listener.onIceCandidate(IceCandidateData(didGenerateIceCandidate.sdp, didGenerateIceCandidate.sdpMid ?: "", didGenerateIceCandidate.sdpMLineIndex))
        }

        override fun peerConnection(
            peerConnection: RTCPeerConnection,
            didRemoveIceCandidates: List<*>,
        ) {
            // Diagnostic only: ICE state changes drive reconnects.
        }

        override fun peerConnection(
            peerConnection: RTCPeerConnection,
            didOpenDataChannel: RTCDataChannel,
        ) {
            // No data channels: calls carry audio and video only.
        }

        override fun peerConnection(
            peerConnection: RTCPeerConnection,
            didAddReceiver: RTCRtpReceiver,
            streams: List<*>,
        ) {
            (didAddReceiver.track as? RTCVideoTrack)?.let { onRemoteVideo(it) }
        }
    }

    private fun onRemoteVideo(track: RTCVideoTrack) {
        if (remoteVideo === track) return
        remoteVideo?.removeRenderer(frameCounter)
        remoteVideo = track
        track.addRenderer(frameCounter)
        listener.onRemoteVideoTrack(track)
    }
}
