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
@file:OptIn(ExperimentalUuidApi::class)

package com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media

import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.AnswerRouteAction
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.AudioRoute
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.CallControls
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.CallFailure
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.CallIceServers
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.CallManager
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.CallSessionEvent
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.CallState
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.IceCandidateData
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.PeerSession
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.PeerSessionManager
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.SdpType
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.SignalingState
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.logSignerErrors
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.EphemeralGiftWrapEvent
import com.vitorpamplona.quartz.nipACWebRtcCalls.WebRtcCallFactory
import com.vitorpamplona.quartz.nipACWebRtcCalls.events.CallIceCandidateEvent
import com.vitorpamplona.quartz.nipACWebRtcCalls.events.CallRenegotiateEvent
import com.vitorpamplona.quartz.nipACWebRtcCalls.tags.CallType
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

private const val TAG = "MediaCallSession"
private const val FRAME_TIMEOUT_MS = 2000L
private const val POLL_INTERVAL_MS = 1500L

/**
 * The platform-neutral half of a call's media session: it opens one [RtcPeer] per remote peer
 * through the platform's [CallMediaEngine], answers [CallManager]'s signaling (answers, ICE,
 * callee-to-callee mesh, mid-call offers, renegotiation glare) and sends the local ICE candidates.
 *
 * It is the orchestration of Android's `CallSession` (amethyst `ui/call/session/CallSession.kt`)
 * without the Android pieces (foreground service, notification, proximity sensor, screen share,
 * connectivity callback). iOS and the web app run on it today; Android still runs its own copy of the same steps,
 * whose move onto this class is the next step of the extraction.
 *
 * Everything runs on [scope], which must be single-threaded (the main dispatcher in the apps): the
 * peer listeners hop onto it. Media setup that can block runs on [mediaDispatcher].
 *
 * Created when a call starts or rings and closed ([close]) once it has ended, exactly once.
 */
class MediaCallSession<V : Any>(
    val callManager: CallManager,
    private val scope: CoroutineScope,
    private val engine: CallMediaEngine<V>,
    private val audioRouter: CallAudioRouter,
    private val publishWrap: suspend (EphemeralGiftWrapEvent) -> Unit,
    private val signerProvider: suspend () -> NostrSigner,
    localPubKey: HexKey,
    private val settingsProvider: () -> AccountSettings,
    private val mediaDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) : CallControls,
    AutoCloseable {
    private var peerSessionMgr = PeerSessionManager(localPubKey)
    private val callFactory = WebRtcCallFactory()

    private val _failure = MutableStateFlow<CallFailure?>(null)
    override val failure: StateFlow<CallFailure?> = _failure.asStateFlow()

    private val _isAudioMuted = MutableStateFlow(false)
    override val isAudioMuted: StateFlow<Boolean> = _isAudioMuted.asStateFlow()
    override val isVideoEnabled: StateFlow<Boolean> = engine.isVideoEnabled
    override val isScreenSharing: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()
    override val isFrontCamera: StateFlow<Boolean> = engine.isFrontCamera
    override val audioRoute: StateFlow<AudioRoute> = audioRouter.audioRoute
    val localVideoTrack: StateFlow<V?> = engine.localVideoTrack

    private val _remoteVideoTracks = MutableStateFlow<Map<HexKey, V>>(emptyMap())
    val remoteVideoTracks: StateFlow<Map<HexKey, V>> = _remoteVideoTracks.asStateFlow()

    private val _remoteVideoPeers = MutableStateFlow<Set<HexKey>>(emptySet())
    override val remoteVideoPeers: StateFlow<Set<HexKey>> = _remoteVideoPeers.asStateFlow()

    private val _activePeerVideos = MutableStateFlow<Set<HexKey>>(emptySet())
    override val activePeerVideos: StateFlow<Set<HexKey>> = _activePeerVideos.asStateFlow()

    private val frameLock = KmpLock()
    private val lastFrameMs = mutableMapOf<HexKey, Long>()
    private var videoMonitorJob: Job? = null

    /** The peers whose camera track we are sending. */
    private val videoAttached = mutableSetOf<HexKey>()
    private val pendingRenegotiation = mutableSetOf<HexKey>()

    /** True while CallKit holds the call: the microphone is off whatever [isAudioMuted] says. */
    private var onHold = false

    @Volatile private var closed = false

    private val jobs = mutableListOf<Job>()

    init {
        jobs +=
            scope.launch {
                callManager.sessionEvents.collect { event ->
                    if (closed) return@collect
                    when (event) {
                        is CallSessionEvent.AnswerReceived -> onCallAnswerReceived(event.event.pubKey, event.event.sdpAnswer())
                        is CallSessionEvent.IceCandidateReceived -> onIceCandidateReceived(event.event)
                        is CallSessionEvent.NewPeerInGroupCall -> onNewPeerInGroupCall(event.peerPubKey)
                        is CallSessionEvent.MidCallOfferReceived -> onMidCallOfferReceived(event.peerPubKey, event.sdpOffer)
                        is CallSessionEvent.PeerLeft -> disposePeerSession(event.peerPubKey)
                    }
                }
            }
        jobs +=
            scope.launch {
                callManager.renegotiationEvents.collect { event ->
                    if (!closed) onRenegotiationOfferReceived(event)
                }
            }
    }

    private fun captureFormat(): CaptureFormat {
        val resolution = settingsProvider().callVideoResolution
        return CaptureFormat(resolution.width, resolution.height, resolution.fps)
    }

    private fun maxBitrate(): Int = settingsProvider().callMaxBitrateBps

    // ---- Call initiation (caller side) ----

    fun initiate(
        peerPubKeys: Set<HexKey>,
        callType: CallType,
    ) {
        Log.d(TAG) { "initiate: peers=${peerPubKeys.map { it.take(8) }}, callType=$callType" }
        scope.launch {
            val callId = Uuid.random().toString()
            _failure.value = null
            try {
                withContext(mediaDispatcher) { engine.initialize(callType, captureFormat()) }
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                Log.e(TAG, "Failed to initialize WebRTC", e)
                _failure.value = CallFailure.START
                callManager.hangup()
                return@launch
            }

            callManager.beginOffering(callId, peerPubKeys, callType)

            var successCount = 0
            for (peerPubKey in peerPubKeys) {
                val peer = openPeer(peerPubKey) ?: continue
                peer.createOffer { sdp ->
                    scope.launch { callManager.publishOfferToPeer(peerPubKey, peerPubKeys, callType, callId, sdp) }
                }
                successCount++
            }
            if (successCount == 0) {
                Log.e(TAG, "All PeerConnection creations failed, hanging up")
                _failure.value = CallFailure.START
                callManager.hangup()
            }
        }
    }

    // ---- Accept incoming call (callee side) ----

    override fun accept(sdpOffer: String) {
        val state = callManager.state.value
        if (state !is CallState.IncomingCall) return
        val callerPubKey = state.callerPubKey
        scope.launch {
            _failure.value = null
            try {
                withContext(mediaDispatcher) { engine.initialize(state.callType, captureFormat()) }
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                Log.e(TAG, "Failed to initialize WebRTC", e)
                _failure.value = CallFailure.ACCEPT
                callManager.rejectCall()
                return@launch
            }

            val peer = openPeer(callerPubKey)
            if (peer == null) {
                Log.e(TAG) { "Failed to accept call: could not create the connection" }
                _failure.value = CallFailure.ACCEPT
                callManager.rejectCall()
                return@launch
            }
            peer.setRemoteDescription(SdpType.OFFER, sdpOffer)
            peerSessionMgr.flushPendingIceCandidates(callerPubKey)
            peer.createAnswer { sdp ->
                scope.launch { callManager.acceptCall(sdp) }
            }
        }
    }

    // ---- Answer routing ----

    fun onCallAnswerReceived(
        peerPubKey: HexKey,
        sdpAnswer: String,
    ) {
        when (peerSessionMgr.routeAnswer(peerPubKey, sdpAnswer)) {
            AnswerRouteAction.APPLIED -> {
                Log.d(TAG) { "Answer applied for ${peerPubKey.take(8)}" }
            }

            AnswerRouteAction.NO_SESSION -> {
                // Connected: another participant invited this peer mid-call and the invitee stays
                // passive, so we offer unconditionally. Still connecting: both callees see each
                // other's answers, so the lower-pubkey rule picks who offers (no glare).
                if (callManager.state.value is CallState.Connected) {
                    scope.launch { createAndOfferToPeer(peerPubKey) }
                } else {
                    onNewPeerInGroupCall(peerPubKey)
                }
            }

            AnswerRouteAction.IGNORED_WRONG_STATE -> {
                Log.d(TAG) { "Ignoring answer from ${peerPubKey.take(8)} (no pending local offer)" }
            }
        }
    }

    // ---- ICE ----

    fun onIceCandidateReceived(event: CallIceCandidateEvent) {
        try {
            val candidate = IceCandidateData(event.candidateSdp(), event.sdpMid(), event.sdpMLineIndex())
            peerSessionMgr.routeIceCandidate(event.pubKey, candidate)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse ICE candidate", e)
        }
    }

    private fun onLocalIceCandidate(
        peerPubKey: HexKey,
        candidate: IceCandidateData,
    ) {
        val callId = callManager.currentCallId() ?: return
        val candidateJson = CallIceCandidateEvent.serializeCandidate(candidate.sdp, candidate.sdpMid, candidate.sdpMLineIndex)
        scope.launch {
            // A refused candidate only loses that route; the remaining candidates still connect.
            logSignerErrors(TAG) {
                val result = callFactory.createIceCandidate(candidateJson, peerPubKey, callId, signerProvider())
                publishWrap(result.wrap)
            }
        }
    }

    // ---- Callee-to-callee mesh ----

    fun onNewPeerInGroupCall(peerPubKey: HexKey) {
        if (peerSessionMgr.hasSession(peerPubKey)) return
        scope.launch {
            if (peerSessionMgr.shouldInitiateOffer(peerPubKey)) {
                createAndOfferToPeer(peerPubKey)
            }
        }
    }

    private suspend fun createAndOfferToPeer(peerPubKey: HexKey) {
        if (!engine.isInitialized) return
        val peer = openPeer(peerPubKey) ?: return
        peer.createOffer { sdp ->
            scope.launch { callManager.publishOfferToPeer(peerPubKey, sdp) }
        }
    }

    fun onMidCallOfferReceived(
        peerPubKey: HexKey,
        sdpOffer: String,
    ) {
        if (peerSessionMgr.hasSession(peerPubKey)) return
        scope.launch {
            if (!engine.isInitialized) return@launch
            val peer = openPeer(peerPubKey) ?: return@launch
            peer.setRemoteDescription(SdpType.OFFER, sdpOffer)
            peerSessionMgr.flushPendingIceCandidates(peerPubKey)
            peer.createAnswer { sdp ->
                scope.launch { callManager.publishAnswerToPeer(peerPubKey, sdp) }
            }
        }
    }

    override fun invitePeer(peerPubKey: HexKey) {
        scope.launch {
            if (!engine.isInitialized) return@launch
            val peer = openPeer(peerPubKey) ?: return@launch
            peer.createOffer { sdp ->
                scope.launch { callManager.invitePeer(peerPubKey, sdp) }
            }
        }
    }

    // ---- Renegotiation ----

    private fun onRenegotiationOfferReceived(event: CallRenegotiateEvent) {
        val peerPubKey = event.pubKey
        val sdpOffer = event.sdpOffer()
        scope.launch {
            peerSessionMgr.resolveRenegotiationGlare(peerPubKey, sdpOffer) { entry ->
                applyRenegotiationOffer(entry.session, peerPubKey, sdpOffer)
            }
        }
    }

    private fun applyRenegotiationOffer(
        session: PeerSession,
        peerPubKey: HexKey,
        sdpOffer: String,
    ) {
        session.setRemoteDescription(SdpType.OFFER, sdpOffer)
        session.createAnswer { sdpAnswer ->
            scope.launch { callManager.sendRenegotiationAnswer(sdpAnswer, peerPubKey) }
        }
    }

    private fun performRenegotiation(peerPubKey: HexKey) {
        if (!pendingRenegotiation.add(peerPubKey)) return
        val peer = peer(peerPubKey)
        val state = callManager.state.value
        if (peer == null || (state !is CallState.Connected && state !is CallState.Connecting)) {
            pendingRenegotiation.remove(peerPubKey)
            return
        }
        peer.createOffer { sdp ->
            scope.launch {
                pendingRenegotiation.remove(peerPubKey)
                callManager.sendRenegotiation(sdp, peerPubKey)
            }
        }
    }

    /** Restarts ICE on every peer: the platform calls it when the network changes. */
    fun restartIceOnAllPeers() {
        val state = callManager.state.value
        if (state !is CallState.Connected && state !is CallState.Connecting) return
        peerSessionMgr.allSessionKeys().forEach { peer(it)?.triggerIceRestart() }
    }

    // ---- Controls ----

    override fun toggleMute() {
        setMuted(!_isAudioMuted.value)
    }

    /**
     * Sets the microphone mute; CallKit's mute button lands here too. While the call is on hold the
     * choice is only recorded: the held call stays silent, and resuming applies it.
     */
    fun setMuted(muted: Boolean) {
        _isAudioMuted.value = muted
        if (!onHold) engine.setAudioMuted(muted)
    }

    /**
     * A held call (CallKit: another call took the line) stops sending the microphone. Resuming
     * applies [isAudioMuted] as it is then, so a mute or unmute made during the hold holds.
     */
    fun setOnHold(onHold: Boolean) {
        if (onHold == this.onHold) return
        this.onHold = onHold
        engine.setAudioMuted(onHold || _isAudioMuted.value)
    }

    override fun toggleVideo() {
        if (!engine.isInitialized) return
        if (!engine.isVideoEnabled.value) {
            engine.enableVideo()
            peerSessionMgr.allSessionKeys().forEach { key ->
                if (videoAttached.add(key)) peer(key)?.attachLocalVideo(maxBitrate())
            }
        } else {
            peerSessionMgr.allSessionKeys().forEach { key ->
                if (videoAttached.remove(key)) peer(key)?.detachLocalVideo()
            }
            engine.disableVideo()
        }
    }

    override fun switchCamera() {
        engine.switchCamera()
    }

    override fun cycleAudioRoute() {
        audioRouter.cycleAudioRoute()
    }

    /** No screen sharing here: iOS needs a broadcast extension for it, and the web app does it in its own controls. */
    override fun stopScreenShare() {}

    override fun hangup() {
        scope.launch { callManager.hangup() }
    }

    override fun clearError() {
        _failure.value = null
    }

    // ---- Peers ----

    private fun peer(peerPubKey: HexKey): RtcPeer? = peerSessionMgr.getSession(peerPubKey)?.session as? RtcPeer

    /** Opens and registers a peer connection, or null (logged) when the platform refuses one. */
    private suspend fun openPeer(peerPubKey: HexKey): RtcPeer? {
        val peer =
            try {
                withContext(mediaDispatcher) {
                    engine.createPeer(
                        iceServers = CallIceServers.build(settingsProvider().callTurnServers),
                        maxVideoBitrateBps = maxBitrate(),
                        listener = PeerListener(peerPubKey),
                    )
                }
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                Log.e(TAG, "Failed to create PeerConnection for ${peerPubKey.take(8)}", e)
                return null
            }
        if (closed) {
            peer.dispose()
            return null
        }
        if (engine.isVideoEnabled.value) videoAttached.add(peerPubKey)
        peerSessionMgr.registerSession(peerPubKey, peer)
        return peer
    }

    private inner class PeerListener(
        private val peerPubKey: HexKey,
    ) : RtcPeerListener<V> {
        override fun onIceCandidate(candidate: IceCandidateData) {
            if (!closed) scope.launch { if (!closed) onLocalIceCandidate(peerPubKey, candidate) }
        }

        override fun onConnected() {
            if (closed) return
            Log.d(TAG) { "Peer ${peerPubKey.take(8)} connected" }
            scope.launch { if (!closed) callManager.onPeerConnected() }
        }

        override fun onRemoteVideoTrack(track: V) {
            if (!closed) scope.launch { if (!closed) addRemoteVideo(peerPubKey, track) }
        }

        override fun onRemoteVideoFrame() {
            val now = nowMs()
            frameLock.withLock { lastFrameMs[peerPubKey] = now }
        }

        override fun onDisconnected() {
            if (!closed) scope.launch { if (!closed) onPeerDisconnected(peerPubKey) }
        }

        override fun onError(message: String) {
            if (closed) return
            Log.w(TAG) { "Peer ${peerPubKey.take(8)} failed: $message" }
            _failure.value = CallFailure.CONNECTION
        }

        override fun onRenegotiationNeeded() {
            if (!closed) scope.launch { if (!closed) performRenegotiation(peerPubKey) }
        }

        override fun onIceRestartOffer(sdp: String) {
            if (!closed) scope.launch { callManager.sendRenegotiation(sdp, peerPubKey) }
        }
    }

    private fun onPeerDisconnected(peerPubKey: HexKey) {
        Log.d(TAG) { "Peer ${peerPubKey.take(8)} disconnected (ICE FAILED)" }
        val allDisconnected =
            peerSessionMgr.allSessionKeys().all { key ->
                key == peerPubKey ||
                    peerSessionMgr.getSession(key)?.session?.getSignalingState() == SignalingState.CLOSED ||
                    peerSessionMgr.getSession(key)?.remoteDescriptionSet != true
            }
        if (allDisconnected) {
            scope.launch { callManager.hangup() }
        }
    }

    fun disposePeerSession(peerPubKey: HexKey) {
        videoAttached.remove(peerPubKey)
        pendingRenegotiation.remove(peerPubKey)
        val entry = peerSessionMgr.removeSession(peerPubKey) ?: return
        try {
            entry.session.dispose()
        } catch (e: Exception) {
            Log.e(TAG, "disposePeerSession: dispose() failed for ${peerPubKey.take(8)}", e)
        }
        removeRemoteVideo(peerPubKey)
    }

    // ---- Remote video activity ----

    private fun addRemoteVideo(
        peerPubKey: HexKey,
        track: V,
    ) {
        _remoteVideoTracks.update { it + (peerPubKey to track) }
        _remoteVideoPeers.update { it + peerPubKey }
        frameLock.withLock { lastFrameMs[peerPubKey] = nowMs() }
        if (videoMonitorJob == null) {
            videoMonitorJob =
                scope.launch {
                    while (isActive) {
                        delay(POLL_INTERVAL_MS)
                        val now = nowMs()
                        _activePeerVideos.value =
                            frameLock.withLock {
                                lastFrameMs.filterValues { now - it < FRAME_TIMEOUT_MS }.keys.toSet()
                            }
                    }
                }
        }
    }

    private fun removeRemoteVideo(peerPubKey: HexKey) {
        frameLock.withLock { lastFrameMs.remove(peerPubKey) }
        _remoteVideoTracks.update { it - peerPubKey }
        _remoteVideoPeers.update { it - peerPubKey }
        _activePeerVideos.update { it - peerPubKey }
    }

    // ---- Close ----

    /** Releases every peer connection and the media engine. Safe to call more than once. */
    override fun close() {
        if (closed) return
        closed = true
        jobs.forEach { it.cancel() }
        jobs.clear()
        videoMonitorJob?.cancel()
        videoMonitorJob = null
        try {
            peerSessionMgr.disposeAll()
        } catch (e: Exception) {
            Log.e(TAG, "close: disposeAll() failed", e)
        }
        peerSessionMgr = PeerSessionManager(peerSessionMgr.localPubKey)
        try {
            engine.dispose()
        } catch (e: Exception) {
            Log.e(TAG, "close: engine.dispose() failed", e)
        }
        frameLock.withLock { lastFrameMs.clear() }
        _remoteVideoTracks.value = emptyMap()
        _remoteVideoPeers.value = emptySet()
        _activePeerVideos.value = emptySet()
        _isAudioMuted.value = false
        onHold = false
        videoAttached.clear()
        pendingRenegotiation.clear()
    }
}
