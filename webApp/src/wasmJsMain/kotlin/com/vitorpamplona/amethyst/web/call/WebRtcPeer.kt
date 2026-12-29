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

import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.IceCandidateData
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.IceServerSpec
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.SdpType
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.SignalingState
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.RtcPeer
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.RtcPeerListener
import com.vitorpamplona.quartz.utils.Log
import kotlin.js.ExperimentalWasmJsInterop

private const val TAG = "WebRtcPeer"

/** How long the other side has to answer an ICE restart before the call ends. */
private const val RESTART_ANSWER_MS = 30_000
private val LOST = setOf("disconnected", "failed")

/**
 * One `RTCPeerConnection`, as Android's `WebRtcCallSession` and iOS' `WebRtcPeer`: one ICE restart
 * on failure before giving up, and the peer's picture reported with its frames, so the shared
 * session can tell a live camera from a frozen one.
 *
 * It sends [screen] while there is one, else the camera while the session wants it sent.
 */
internal class WebRtcPeer(
    iceServers: List<IceServerSpec>,
    private val listener: RtcPeerListener<MediaTrack>,
    private val camera: () -> MediaTrack?,
    private val screen: () -> MediaTrack?,
    private val onDisposed: (WebRtcPeer) -> Unit,
) : RtcPeer {
    private var connection: RtcConnection?
    private var iceRestartAttempted = false
    private var restartTimer: Int? = null
    private var wantsCamera = false
    private var maxVideoBitrateBps = 0
    private var sent: MediaTrack? = null

    init {
        val servers = newIceServers()
        iceServers.forEach { addIceServer(servers, it.url, it.username, it.credential) }
        connection =
            newRtcConnection(
                servers = servers,
                onIceCandidate = { sdp, mid, index -> listener.onIceCandidate(IceCandidateData(sdp, mid, index)) },
                onIceState = ::onIceState,
                onVideoTrack = listener::onRemoteVideoTrack,
                onVideoFrames = listener::onRemoteVideoFrame,
                onNegotiationNeeded = listener::onRenegotiationNeeded,
            ) ?: throw IllegalStateException("The browser opened no RTCPeerConnection")
    }

    fun addMicrophone(track: MediaTrack) {
        connection?.let { sendAudio(it, track) }
    }

    fun replaceMicrophone(track: MediaTrack) {
        connection?.let { replaceAudio(it, track) }
    }

    fun playOn(outputId: String) {
        connection?.let { playOn(it, outputId) }
    }

    /** Sends what there is to see now: another camera, a shared screen, or the end of one. */
    fun updateVideo() {
        val open = connection ?: return
        val track = screen() ?: camera().takeIf { wantsCamera }
        if (track == sent) return
        sent = track
        sendVideo(open, track, maxVideoBitrateBps)
    }

    override fun attachLocalVideo(maxVideoBitrateBps: Int?) {
        wantsCamera = true
        maxVideoBitrateBps?.let { this.maxVideoBitrateBps = it }
        updateVideo()
    }

    override fun detachLocalVideo() {
        wantsCamera = false
        updateVideo()
    }

    /** The bitrate cap for a shared screen, which can start with the camera never on. */
    fun capVideo(maxVideoBitrateBps: Int?) {
        maxVideoBitrateBps?.let { this.maxVideoBitrateBps = it }
    }

    // ---- PeerSession ----

    override fun getSignalingState(): SignalingState? =
        when (connection?.let(::signalingState)) {
            "stable" -> SignalingState.STABLE
            "have-local-offer" -> SignalingState.HAVE_LOCAL_OFFER
            "have-remote-offer" -> SignalingState.HAVE_REMOTE_OFFER
            "have-local-pranswer" -> SignalingState.HAVE_LOCAL_PRANSWER
            "have-remote-pranswer" -> SignalingState.HAVE_REMOTE_PRANSWER
            "closed" -> SignalingState.CLOSED
            else -> null
        }

    override fun setRemoteDescription(
        type: SdpType,
        sdp: String,
    ) {
        val open = connection ?: return
        applyRemote(open, type == SdpType.OFFER, sdp) { fail("setRemoteDescription($type)", it) }
    }

    override fun addIceCandidate(candidate: IceCandidateData) {
        connection?.let { addCandidate(it, candidate.sdp, candidate.sdpMid, candidate.sdpMLineIndex) }
    }

    override fun createOffer(onSdpCreated: (String) -> Unit) = make(offer = true, onSdpCreated = onSdpCreated)

    override fun createAnswer(onSdpCreated: (String) -> Unit) = make(offer = false, onSdpCreated = onSdpCreated)

    private fun make(
        offer: Boolean,
        onSdpCreated: (String) -> Unit,
    ) {
        val open = connection ?: return
        describe(open, offer, restartIce = false, onDescribed = { if (connection != null) onSdpCreated(it) }) {
            fail(if (offer) "createOffer" else "createAnswer", it)
        }
    }

    override fun rollback(onDone: () -> Unit) {
        val open = connection ?: return
        rollBack(open, onDone = { if (connection != null) onDone() }) { fail("rollback", it) }
    }

    private fun fail(
        step: String,
        error: String,
    ) {
        // What was still under way when the call ended.
        if (connection == null) return
        Log.e(TAG) { "$step failed: $error" }
        listener.onError("$step failed: $error")
    }

    // ---- ICE ----

    private fun onIceState(state: String) {
        Log.d(TAG) { "Connection state: $state" }
        when (state) {
            "connected" -> {
                iceRestartAttempted = false
                stopRestartTimer()
                listener.onConnected()
            }

            "failed" -> {
                if (!iceRestartAttempted) {
                    iceRestartAttempted = true
                    restartIce()
                } else {
                    giveUp()
                }
            }
        }
    }

    private fun restartIce() {
        val open = connection ?: return
        // An offer nobody answers changes nothing: no second "failed" comes to end the call.
        stopRestartTimer()
        restartTimer =
            startTimer(RESTART_ANSWER_MS) {
                restartTimer = null
                if (connection != null && connectionState(open) in LOST) giveUp()
            }
        describe(open, offer = true, restartIce = true, onDescribed = { if (connection != null) listener.onIceRestartOffer(it) }) {
            Log.w(TAG) { "ICE restart failed: $it" }
            if (connection != null) giveUp()
        }
    }

    private fun stopRestartTimer() {
        restartTimer?.let(::cancelTimer)
        restartTimer = null
    }

    private fun giveUp() {
        stopRestartTimer()
        listener.onError("Connection failed")
        listener.onDisconnected()
    }

    override fun triggerIceRestart() {
        iceRestartAttempted = false
        restartIce()
    }

    override fun dispose() {
        val open = connection ?: return
        connection = null
        sent = null
        stopRestartTimer()
        closeRtcConnection(open)
        onDisposed(this)
    }
}
