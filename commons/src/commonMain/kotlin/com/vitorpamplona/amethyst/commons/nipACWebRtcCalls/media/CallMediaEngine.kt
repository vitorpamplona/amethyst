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
package com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media

import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.IceCandidateData
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.IceServerSpec
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.PeerSession
import com.vitorpamplona.quartz.nipACWebRtcCalls.tags.CallType
import kotlinx.coroutines.flow.StateFlow

/** The camera capture the call settings ask for. */
data class CaptureFormat(
    val width: Int,
    val height: Int,
    val fps: Int,
)

/**
 * A platform's WebRTC media stack, as [MediaCallSession] drives it: one peer-connection factory,
 * the local microphone and camera tracks, and a way to open a peer connection over them.
 *
 * [V] is the platform's video track type; it only passes through, to the platform's renderer.
 *
 * Calls come from [MediaCallSession]'s scope, except [initialize] and [createPeer], which run on
 * its media dispatcher because they can block (opening the factory, the camera).
 */
interface CallMediaEngine<V : Any> {
    /** Whether [initialize] has run and the factory is up. */
    val isInitialized: Boolean

    /** The local camera track, while there is one. */
    val localVideoTrack: StateFlow<V?>
    val isVideoEnabled: StateFlow<Boolean>
    val isFrontCamera: StateFlow<Boolean>

    /** Opens the factory and the microphone track, and the camera when [callType] is video. Throws on failure. */
    fun initialize(
        callType: CallType,
        capture: CaptureFormat,
    )

    /**
     * Opens a peer connection that sends the local audio track and, when the camera is on, the
     * local video track (capped at [maxVideoBitrateBps]). Throws when the platform refuses.
     */
    fun createPeer(
        iceServers: List<IceServerSpec>,
        maxVideoBitrateBps: Int?,
        listener: RtcPeerListener<V>,
    ): RtcPeer

    fun setAudioMuted(muted: Boolean)

    /** Turns the camera on, creating its track the first time. */
    fun enableVideo()

    /** Turns the camera off; [RtcPeer.detachLocalVideo] removes it from the peers. */
    fun disableVideo()

    fun switchCamera()

    /** Releases the camera, the tracks and the factory. */
    fun dispose()
}

/** One peer connection: the signaling [PeerSession] plus what the media session does to its tracks. */
interface RtcPeer : PeerSession {
    /** Starts sending the local camera track, if not already. */
    fun attachLocalVideo(maxVideoBitrateBps: Int?)

    /** Stops sending the camera, so the peer sees the track go instead of black frames. */
    fun detachLocalVideo()

    /** Re-gathers candidates and sends an ICE-restart offer (network change). */
    fun triggerIceRestart()
}

/**
 * What a peer connection reports. Called on WebRTC's threads: [MediaCallSession] moves each call
 * onto its own scope.
 */
interface RtcPeerListener<V : Any> {
    fun onIceCandidate(candidate: IceCandidateData)

    /** ICE reached CONNECTED. */
    fun onConnected()

    fun onRemoteVideoTrack(track: V)

    /** A frame of the remote video arrived: what tells an active camera from a frozen one. */
    fun onRemoteVideoFrame()

    /** ICE failed, after one restart. */
    fun onDisconnected()

    fun onError(message: String)

    fun onRenegotiationNeeded()

    /** The offer an ICE restart produced, already set as the local description. */
    fun onIceRestartOffer(sdp: String)
}
