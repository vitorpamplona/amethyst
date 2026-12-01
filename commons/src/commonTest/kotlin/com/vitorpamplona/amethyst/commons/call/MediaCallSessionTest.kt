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

import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.CallAudioRouter
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.CallMediaEngine
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.CaptureFormat
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.MediaCallSession
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.RtcPeer
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.RtcPeerListener
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.EphemeralGiftWrapEvent
import com.vitorpamplona.quartz.nipACWebRtcCalls.events.CallAnswerEvent
import com.vitorpamplona.quartz.nipACWebRtcCalls.events.CallIceCandidateEvent
import com.vitorpamplona.quartz.nipACWebRtcCalls.events.CallOfferEvent
import com.vitorpamplona.quartz.nipACWebRtcCalls.tags.CallType
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * [MediaCallSession] (the shared media half of a call, which iOS runs) against a fake engine:
 * the same signaling CallManager runs in the app, with real keys, and no WebRTC.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MediaCallSessionTest {
    private val aliceSigner = NostrSignerInternal(KeyPair())
    private val bobSigner = NostrSignerInternal(KeyPair())
    private val alice = aliceSigner.pubKey
    private val bob = bobSigner.pubKey
    private val callId = "550e8400-e29b-41d4-a716-446655440000"
    private var counter = 0

    private class FakeRtcPeer(
        val listener: RtcPeerListener<String>,
        val sendsVideo: Boolean,
        private val signaling: FakePeerSession = FakePeerSession(),
    ) : RtcPeer,
        PeerSession by signaling {
        var videoAttached = sendsVideo
        var iceRestarts = 0

        val fake get() = signaling

        override fun attachLocalVideo(maxVideoBitrateBps: Int?) {
            videoAttached = true
        }

        override fun detachLocalVideo() {
            videoAttached = false
        }

        override fun triggerIceRestart() {
            iceRestarts++
        }
    }

    private class FakeEngine : CallMediaEngine<String> {
        var initializedWith: CallType? = null
        var muted = false
        var disposed = false
        var failToInitialize = false
        val peers = mutableListOf<FakeRtcPeer>()
        private val video = MutableStateFlow(false)
        override val isInitialized get() = initializedWith != null
        override val localVideoTrack = MutableStateFlow<String?>(null)
        override val isVideoEnabled: StateFlow<Boolean> = video
        override val isFrontCamera = MutableStateFlow(true)

        override fun initialize(
            callType: CallType,
            capture: CaptureFormat,
        ) {
            if (failToInitialize) throw IllegalStateException("no camera")
            initializedWith = callType
            if (callType == CallType.VIDEO) enableVideo()
        }

        override fun createPeer(
            iceServers: List<IceServerSpec>,
            maxVideoBitrateBps: Int?,
            listener: RtcPeerListener<String>,
        ): RtcPeer = FakeRtcPeer(listener, video.value).also { peers += it }

        override fun setAudioMuted(muted: Boolean) {
            this.muted = muted
        }

        override fun enableVideo() {
            video.value = true
            localVideoTrack.value = "local"
        }

        override fun disableVideo() {
            video.value = false
        }

        override fun switchCamera() {
            isFrontCamera.value = !isFrontCamera.value
        }

        override fun dispose() {
            disposed = true
        }
    }

    private object Router : CallAudioRouter {
        override val audioRoute = MutableStateFlow(AudioRoute.EARPIECE)

        override fun cycleAudioRoute() {
            audioRoute.value = if (audioRoute.value == AudioRoute.EARPIECE) AudioRoute.SPEAKER else AudioRoute.EARPIECE
        }
    }

    private class Setup(
        val manager: CallManager,
        val session: MediaCallSession<String>,
        val engine: FakeEngine,
        val published: MutableList<EphemeralGiftWrapEvent>,
    )

    private fun TestScope.setup(
        localSigner: NostrSignerInternal = bobSigner,
        followed: Set<HexKey> = setOf(alice, bob),
    ): Setup {
        val published = mutableListOf<EphemeralGiftWrapEvent>()
        val manager = CallManager(localSigner, backgroundScope, { it in followed }, { published += it })
        val engine = FakeEngine()
        val settings = AccountSettings(KeyPair())
        val session =
            MediaCallSession(
                callManager = manager,
                scope = backgroundScope,
                engine = engine,
                audioRouter = Router,
                publishWrap = { published += it },
                signerProvider = { localSigner },
                localPubKey = localSigner.pubKey,
                settingsProvider = { settings },
                mediaDispatcher = StandardTestDispatcher(testScheduler),
                nowMs = { testScheduler.currentTime },
            )
        runCurrent()
        return Setup(manager, session, engine, published)
    }

    private fun offer(
        from: HexKey,
        to: HexKey,
        type: CallType = CallType.VOICE,
    ): CallOfferEvent {
        val t = CallOfferEvent.build("offer-sdp", to, callId, type)
        return CallOfferEvent("offer${counter++}", from, TimeUtils.now(), t.tags, t.content, "sig")
    }

    private fun answer(
        from: HexKey,
        to: HexKey,
        callId: String,
    ): CallAnswerEvent {
        val t = CallAnswerEvent.build("answer-sdp", to, callId)
        return CallAnswerEvent("answer${counter++}", from, TimeUtils.now(), t.tags, t.content, "sig")
    }

    private fun ice(
        from: HexKey,
        to: HexKey,
        callId: String,
    ): CallIceCandidateEvent {
        val json = CallIceCandidateEvent.serializeCandidate("candidate:1", "0", 0)
        val t = CallIceCandidateEvent.build(json, to, callId)
        return CallIceCandidateEvent("ice${counter++}", from, TimeUtils.now(), t.tags, t.content, "sig")
    }

    @Test
    fun outgoingCallOffersAppliesTheAnswerAndConnects() =
        runTest {
            val s = setup(localSigner = aliceSigner)
            s.session.initiate(setOf(bob), CallType.VOICE)
            runCurrent()

            assertEquals(CallType.VOICE, s.engine.initializedWith)
            assertEquals(1, s.engine.peers.size)
            val offering = assertIs<CallState.Offering>(s.manager.state.value)
            assertEquals(setOf(bob), offering.peerPubKeys)
            assertTrue(s.published.isNotEmpty(), "the offer goes out to bob")

            // ICE from bob before his answer waits for the remote description.
            s.manager.onSignalingEvent(ice(bob, alice, offering.callId))
            runCurrent()
            assertTrue(
                s.engine.peers[0]
                    .fake.addedCandidates
                    .isEmpty(),
            )

            s.manager.onSignalingEvent(answer(bob, alice, offering.callId))
            runCurrent()
            val peer = s.engine.peers[0]
            assertEquals(SdpType.ANSWER to "answer-sdp", peer.fake.lastRemoteDescription)
            assertEquals(1, peer.fake.addedCandidates.size, "the buffered candidate is flushed")

            peer.listener.onConnected()
            runCurrent()
            assertIs<CallState.Connected>(s.manager.state.value)

            // A local candidate goes out as a gift wrap.
            val before = s.published.size
            peer.listener.onIceCandidate(IceCandidateData("candidate:2", "0", 0))
            runCurrent()
            assertEquals(before + 1, s.published.size)

            s.session.close()
            assertTrue(peer.fake.disposed)
            assertTrue(s.engine.disposed)
        }

    @Test
    fun acceptingAnIncomingCallAnswersTheOffer() =
        runTest {
            val s = setup()
            s.manager.onSignalingEvent(offer(alice, bob, CallType.VIDEO))
            runCurrent()
            val ringing = assertIs<CallState.IncomingCall>(s.manager.state.value)

            s.session.accept(ringing.sdpOffer)
            runCurrent()

            assertEquals(CallType.VIDEO, s.engine.initializedWith)
            val peer = s.engine.peers.single()
            assertEquals(SdpType.OFFER to "offer-sdp", peer.fake.lastRemoteDescription)
            assertEquals("fake-answer-sdp", peer.fake.lastCreatedAnswer)
            assertTrue(peer.sendsVideo, "a video call sends the camera from the start")
            assertIs<CallState.Connecting>(s.manager.state.value)
            assertTrue(s.published.isNotEmpty(), "the answer is published")
            s.session.close()
        }

    @Test
    fun controlsReachTheEngineAndThePeers() =
        runTest {
            val s = setup(localSigner = aliceSigner)
            s.session.initiate(setOf(bob), CallType.VOICE)
            runCurrent()
            val peer = s.engine.peers.single()

            s.session.toggleMute()
            assertTrue(s.engine.muted)
            assertTrue(s.session.isAudioMuted.value)

            // Hold mutes; resuming brings the mute the call had back.
            s.session.toggleMute()
            s.session.setOnHold(true)
            assertTrue(s.engine.muted)
            s.session.setOnHold(false)
            assertFalse(s.engine.muted)

            // Muting during a hold sticks when the call resumes: the peer must not hear the mic
            // while the screen says muted.
            s.session.setOnHold(true)
            s.session.setMuted(true)
            assertTrue(s.engine.muted)
            assertTrue(s.session.isAudioMuted.value)
            s.session.setOnHold(false)
            assertTrue(s.engine.muted)

            // Unmuting during a hold keeps the held call silent, then applies on resume.
            s.session.setOnHold(true)
            s.session.setMuted(false)
            assertTrue(s.engine.muted)
            assertFalse(s.session.isAudioMuted.value)
            s.session.setOnHold(false)
            assertFalse(s.engine.muted)

            assertFalse(peer.videoAttached)
            s.session.toggleVideo()
            assertTrue(s.session.isVideoEnabled.value)
            assertTrue(peer.videoAttached)
            s.session.toggleVideo()
            assertFalse(s.session.isVideoEnabled.value)
            assertFalse(peer.videoAttached)

            s.session.cycleAudioRoute()
            assertEquals(AudioRoute.SPEAKER, s.session.audioRoute.value)
            s.session.cycleAudioRoute()

            s.session.close()
        }

    @Test
    fun remoteVideoIsActiveOnlyWhileFramesArrive() =
        runTest {
            val s = setup(localSigner = aliceSigner)
            s.session.initiate(setOf(bob), CallType.VIDEO)
            runCurrent()
            val peer = s.engine.peers.single()

            peer.listener.onRemoteVideoTrack("bob-video")
            runCurrent()
            assertEquals(mapOf(bob to "bob-video"), s.session.remoteVideoTracks.value)
            assertEquals(setOf(bob), s.session.remoteVideoPeers.value)

            peer.listener.onRemoteVideoFrame()
            advanceTimeBy(1_600)
            assertEquals(setOf(bob), s.session.activePeerVideos.value)

            // No frames for longer than the timeout: the camera reads as off.
            advanceTimeBy(3_100)
            assertTrue(
                s.session.activePeerVideos.value
                    .isEmpty(),
            )

            s.session.disposePeerSession(bob)
            assertTrue(
                s.session.remoteVideoPeers.value
                    .isEmpty(),
            )
            assertNull(s.session.remoteVideoTracks.value[bob])
            s.session.close()
        }

    @Test
    fun iceFailureOnTheOnlyPeerHangsUp() =
        runTest {
            val s = setup(localSigner = aliceSigner)
            s.session.initiate(setOf(bob), CallType.VOICE)
            runCurrent()
            val offering = assertIs<CallState.Offering>(s.manager.state.value)
            s.manager.onSignalingEvent(answer(bob, alice, offering.callId))
            runCurrent()
            s.engine.peers
                .single()
                .listener
                .onDisconnected()
            runCurrent()
            assertIs<CallState.Ended>(s.manager.state.value)
            s.session.close()
        }

    @Test
    fun failuresAreTypedForTheScreenToWord() =
        runTest {
            val failing = setup(localSigner = aliceSigner)
            failing.engine.failToInitialize = true
            failing.session.initiate(setOf(bob), CallType.VIDEO)
            runCurrent()
            assertEquals(CallFailure.START, failing.session.failure.value)
            failing.session.clearError()
            assertNull(failing.session.failure.value)
            failing.session.close()

            val s = setup(localSigner = aliceSigner)
            s.session.initiate(setOf(bob), CallType.VOICE)
            runCurrent()
            assertNull(s.session.failure.value)
            s.engine.peers
                .single()
                .listener
                .onError("SDP error: bad m-line")
            assertEquals(CallFailure.CONNECTION, s.session.failure.value)
            s.session.close()
        }
}
