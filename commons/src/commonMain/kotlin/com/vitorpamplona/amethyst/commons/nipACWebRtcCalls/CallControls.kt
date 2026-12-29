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
package com.vitorpamplona.amethyst.commons.nipACWebRtcCalls

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

private val ALWAYS: StateFlow<Boolean> = MutableStateFlow(true)

/**
 * What the shared call screen reads and drives on a platform's media session: Android's
 * `CallSession` and the iOS one ([com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.MediaCallSession])
 * both implement it. Video itself is drawn by the platform (see `CallVideoSlots` in commonsUI);
 * this only says which peers have a video track.
 */
interface CallControls {
    /** Why the call's media failed, for the screen to word; the technical detail goes to the log. */
    val failure: StateFlow<CallFailure?>
    val isAudioMuted: StateFlow<Boolean>
    val isVideoEnabled: StateFlow<Boolean>
    val isScreenSharing: StateFlow<Boolean>
    val isFrontCamera: StateFlow<Boolean>
    val audioRoute: StateFlow<AudioRoute>

    /** False hides the camera switch: a computer with one webcam has nothing to switch to. */
    val canSwitchCamera: StateFlow<Boolean> get() = ALWAYS

    /** False hides the sound output button: a browser may have one output, or not let a page choose. */
    val canCycleAudioRoute: StateFlow<Boolean> get() = ALWAYS

    /** The peers a remote video track arrived from. */
    val remoteVideoPeers: StateFlow<Set<HexKey>>

    /** The peers whose video frames are still arriving. */
    val activePeerVideos: StateFlow<Set<HexKey>>

    fun accept(sdpOffer: String)

    fun toggleMute()

    fun toggleVideo()

    fun switchCamera()

    fun cycleAudioRoute()

    fun stopScreenShare()

    fun invitePeer(peerPubKey: HexKey)

    fun hangup()

    fun clearError()
}

/** A media failure the call screen tells the user about (commonsUI words each one). */
enum class CallFailure {
    /** The camera, microphone or connections for an outgoing call could not be set up. */
    START,

    /** The media for an incoming call could not be set up. */
    ACCEPT,

    /** A peer's connection failed or its session description was refused. */
    CONNECTION,

    /** Screen sharing could not start. */
    SCREEN_SHARE,
}
