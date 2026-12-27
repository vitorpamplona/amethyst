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

import com.vitorpamplona.amethyst.commons.moderation.notifications.NotifKind
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationSpec
import com.vitorpamplona.amethyst.commons.moderation.notifications.PermissionState
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.CallControls
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.CallManager
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.CallState
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.CaptureFormat
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.MediaCallSession
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.ui.CallVideoSlots
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.call_incoming_video
import com.vitorpamplona.amethyst.commons.resources.call_incoming_voice
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.web.WebNotifications
import com.vitorpamplona.amethyst.web.isPageFocused
import com.vitorpamplona.amethyst.web.playback.WebPlayerPool
import com.vitorpamplona.amethyst.web.warnBeforeUnloadWhile
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nipACWebRtcCalls.tags.CallType
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny

private const val TAG = "WebCallCoordinator"

/** The call on screen: what [WebCallLayer] draws. */
class ActiveWebCall(
    val accountViewModel: AccountViewModel,
    val callManager: CallManager,
    val controls: CallControls,
    val video: CallVideoSlots,
    /** Null where the browser can't share the screen (phones). */
    val startScreenShare: (() -> Unit)?,
)

/** Why a call, or its camera, did not start: the browser said so before there was a call to show it on. */
enum class CallObstacle {
    /** The user blocked the microphone or the camera for this site. */
    BLOCKED,

    /** There is no microphone, or no camera, to use. */
    NO_DEVICE,
}

/**
 * Runs calls in the browser: one per page, beside the shared [CallManager] (the NIP-AC state machine
 * every account already has), as `IosCallCoordinator` does on iOS. It opens the media when a call
 * starts or rings, rings, and closes it all when the call ends.
 *
 * A call rings only while the page is open and its relays are connected, which a hidden tab keeps
 * only with notifications on; one that is up keeps them itself ([WebCallLayer]).
 */
class WebCallCoordinator(
    private val notifications: WebNotifications,
    /** Another network, or this one back. */
    networkChanges: Flow<*>,
) {
    private val scope = MainScope()

    val callsAvailable: Boolean = canCall()

    private val _active = MutableStateFlow<ActiveWebCall?>(null)
    val active: StateFlow<ActiveWebCall?> = _active.asStateFlow()

    private val _obstacle = MutableStateFlow<CallObstacle?>(null)
    val obstacle: StateFlow<CallObstacle?> = _obstacle.asStateFlow()

    /** The name of the sound output just chosen, for the call screen to say. */
    private val _newOutput = MutableStateFlow<String?>(null)
    val newOutput: StateFlow<String?> = _newOutput.asStateFlow()

    private var attached: AccountViewModel? = null
    private var watchJob: Job? = null
    private var media: Media? = null
    private var ringing: JsAny? = null
    private var notifiedTag: String? = null

    /** The browser is asking for the devices of a call the user wants to place. */
    private var starting = false

    init {
        if (callsAvailable) {
            warnBeforeUnloadWhile { isCallUp() }
            onPageHide(::hangUpNow)
            scope.launch { networkChanges.collect { media?.session?.restartIceOnAllPeers() } }
        }
    }

    /** One call's devices, connections and controls. */
    private class Media(
        val session: MediaCallSession<MediaTrack>,
        val engine: WebCallMediaEngine,
        val audioRouter: WebCallAudioRouter,
        val shown: ActiveWebCall,
    ) {
        fun close() {
            audioRouter.stop()
            session.close()
        }
    }

    // ---- Following the logged-in account ----

    /** Follows [accountViewModel]'s calls, for as long as it is the logged-in account's. */
    fun attach(accountViewModel: AccountViewModel) {
        if (attached === accountViewModel) return
        attached?.let { detach(it) }
        attached = accountViewModel
        watchJob =
            scope.launch {
                accountViewModel.callManager.state.collect { onState(accountViewModel, it) }
            }
    }

    /** Stops following [accountViewModel] (logout, account switch), dropping its call. */
    fun detach(accountViewModel: AccountViewModel) {
        if (attached !== accountViewModel) return
        watchJob?.cancel()
        watchJob = null
        attached = null
        leaveCall(accountViewModel.callManager)
        finishCall()
        _active.value = null
    }

    /** The logged-in account is about to go: its call ends while the account can still sign that. */
    fun leaveCall() {
        attached?.let { leaveCall(it.callManager) }
    }

    /** Tells the others in the call, and leaves nothing that would refuse the account's next one as busy. */
    private fun leaveCall(callManager: CallManager) {
        when (callManager.state.value) {
            is CallState.Offering, is CallState.Connecting, is CallState.Connected -> {
                // Its start runs now, before the account is torn down.
                CoroutineScope(Dispatchers.Unconfined).launch { callManager.hangup() }
            }

            // It may still be answered on another device.
            is CallState.IncomingCall -> {
                callManager.reset()
            }

            else -> {}
        }
    }

    // ---- Starting a call ----

    /** Calls [peers] from the logged-in account, once the browser has given the devices for it. */
    fun startCall(
        peers: Set<HexKey>,
        callType: CallType,
    ) {
        val viewModel = attached ?: return
        val callManager = viewModel.callManager
        if (!callsAvailable || starting || media != null || callManager.state.value !is CallState.Idle) return
        val opened = openMedia(viewModel)
        starting = true
        scope.launch {
            val answer = opened.engine.open(withCamera = callType == CallType.VIDEO, captureFormat(viewModel))
            starting = false
            // Someone called in the meantime, on the same media, or the account was left.
            if (media !== opened || callManager.state.value !is CallState.Idle) return@launch
            if (answer == DeviceAnswer.OPEN) {
                opened.audioRouter.start()
                WebPlayerPool.pauseAll()
                _active.value = opened.shown
                opened.session.initiate(peers, callType)
            } else {
                finishCall()
                report(answer)
            }
        }
    }

    private fun openMedia(viewModel: AccountViewModel): Media {
        media?.let { return it }
        val account = viewModel.account
        val engine = WebCallMediaEngine()
        val audioRouter = WebCallAudioRouter(engine::playOn) { _newOutput.value = it.name }
        val session =
            MediaCallSession(
                callManager = viewModel.callManager,
                scope = scope,
                engine = engine,
                audioRouter = audioRouter,
                publishWrap = { account.publishCallSignaling(it) },
                signerProvider = { account.signer },
                localPubKey = account.signer.pubKey,
                settingsProvider = { account.settings },
            )
        val controls = Controls(viewModel, session, engine, audioRouter)
        engine.onCameraLost = { if (engine.isVideoEnabled.value) session.toggleVideo() }
        engine.onMicrophoneLost = {
            scope.launch {
                val answer = engine.reopenMicrophone()
                if (answer != DeviceAnswer.OPEN && media?.engine === engine) report(answer)
            }
        }
        val shown = ActiveWebCall(viewModel, viewModel.callManager, controls, WebCallVideo(session), if (canShareScreen()) controls::startScreenShare else null)
        return Media(session, engine, audioRouter, shown).also { media = it }
    }

    private fun captureFormat(viewModel: AccountViewModel): CaptureFormat {
        val resolution = viewModel.account.settings.callVideoResolution
        return CaptureFormat(resolution.width, resolution.height, resolution.fps)
    }

    private fun report(answer: DeviceAnswer) {
        _obstacle.value = if (answer == DeviceAnswer.BLOCKED) CallObstacle.BLOCKED else CallObstacle.NO_DEVICE
    }

    fun obstacleSeen() {
        _obstacle.value = null
    }

    fun newOutputSeen() {
        _newOutput.value = null
    }

    /**
     * The call screen found no call to show (it reads Idle): a call that never got going is dropped
     * here, since no state change will.
     */
    fun dismissIfIdle() {
        val call = _active.value ?: return
        if (call.callManager.state.value !is CallState.Idle) return
        finishCall()
        _active.value = null
    }

    // ---- The call's life ----

    private fun onState(
        viewModel: AccountViewModel,
        state: CallState,
    ) {
        if (state !is CallState.IncomingCall) withdrawNotification()
        when (state) {
            is CallState.Idle -> {
                // Not the devices of a call the user is placing right now.
                if (!starting) finishCall()
                _active.value = null
            }

            is CallState.Offering -> {
                ring(incoming = false)
            }

            is CallState.IncomingCall -> {
                if (!callsAvailable) return
                WebPlayerPool.pauseAll()
                _active.value = openMedia(viewModel).shown
                ring(incoming = true)
                if (!isPageFocused()) notifyOf(viewModel, state)
            }

            is CallState.Connecting, is CallState.Connected -> {
                stopRing()
            }

            is CallState.Ended -> {
                // The screen keeps showing "Call ended" until Idle; the media goes now.
                finishCall()
            }
        }
    }

    private fun finishCall() {
        stopRing()
        media?.close()
        media = null
    }

    private fun ring(incoming: Boolean) {
        if (ringing == null) ringing = startRinging(incoming)
    }

    private fun stopRing() {
        ringing?.let(::stopRinging)
        ringing = null
    }

    // ---- Notification ----

    /** The browser's notification for a call that rings in a tab nobody looks at; a click on it shows the tab. */
    private fun notifyOf(
        viewModel: AccountViewModel,
        state: CallState.IncomingCall,
    ) {
        if (!notifications.settings.enabled.value || notifications.dispatcher.permission.value != PermissionState.Granted) return
        val tag = "call-${state.callId}"
        notifiedTag = tag
        scope.launch {
            notifications.dispatcher.send(
                NotificationSpec(
                    title = displayName(viewModel, state.groupMembers + state.callerPubKey - viewModel.account.signer.pubKey),
                    body = loadStringRes(if (state.callType == CallType.VIDEO) Res.string.call_incoming_video else Res.string.call_incoming_voice),
                    kind = NotifKind.CALL,
                    threadId = tag,
                    account = viewModel.account.signer.pubKey,
                ),
            )
            // It stopped ringing while the browser was putting it up.
            if (notifiedTag != tag) closeNotificationsTagged(tag)
        }
    }

    private fun withdrawNotification() {
        notifiedTag?.let(::closeNotificationsTagged)
        notifiedTag = null
    }

    private fun displayName(
        viewModel: AccountViewModel,
        peers: Set<HexKey>,
    ): String {
        val names =
            peers.take(2).map {
                viewModel.account.cache
                    .getUserIfExists(it)
                    ?.toBestDisplayName() ?: it.take(8)
            }
        val more = peers.size - names.size
        return names.joinToString(", ") + if (more > 0) " +$more" else ""
    }

    // ---- The tab closes ----

    /** Whether the user is in a call that closing the tab would end. A ringing one may be answered on another device. */
    private fun isCallUp(): Boolean =
        when (attached?.callManager?.state?.value) {
            is CallState.Offering, is CallState.Connecting, is CallState.Connected -> true
            else -> false
        }

    /**
     * Tells the others that this side is gone, while the page is being closed: whatever isn't handed
     * to the relays' sockets before this event ends is lost, so it starts at once. A signer that
     * answers later (an extension, a bunker) is too late; the others then see the connection drop.
     */
    private fun hangUpNow() {
        val callManager = attached?.callManager ?: return
        if (!isCallUp()) return
        Log.d(TAG) { "The page closes: hanging up" }
        CoroutineScope(Dispatchers.Unconfined).launch { callManager.hangup() }
    }

    // ---- Buttons ----

    /** The call screen's buttons: the ones that need a device open it first. */
    private inner class Controls(
        private val viewModel: AccountViewModel,
        private val session: MediaCallSession<MediaTrack>,
        private val engine: WebCallMediaEngine,
        private val audioRouter: WebCallAudioRouter,
    ) : CallControls by session {
        private var asking = false

        override val isScreenSharing: StateFlow<Boolean> = engine.isScreenSharing
        override val canSwitchCamera: StateFlow<Boolean> = engine.canSwitchCamera
        override val canCycleAudioRoute: StateFlow<Boolean> = audioRouter.canCycle

        private fun withDevices(
            ask: suspend () -> DeviceAnswer,
            then: () -> Unit,
        ) {
            if (asking) return
            asking = true
            scope.launch {
                val answer = ask()
                asking = false
                // The call ended while the browser was asking.
                if (media?.session !== session) return@launch
                if (answer == DeviceAnswer.OPEN) then() else report(answer)
            }
        }

        override fun accept(sdpOffer: String) {
            val ringing = viewModel.callManager.state.value as? CallState.IncomingCall ?: return
            withDevices({ engine.open(withCamera = ringing.callType == CallType.VIDEO, captureFormat(viewModel)) }) {
                audioRouter.start()
                stopRing()
                session.accept(sdpOffer)
            }
        }

        override fun toggleVideo() {
            if (engine.isScreenSharing.value) return
            if (engine.isVideoEnabled.value) {
                session.toggleVideo()
            } else {
                withDevices({ engine.openCamera(captureFormat(viewModel)) }) { if (!engine.isVideoEnabled.value) session.toggleVideo() }
            }
        }

        fun startScreenShare() {
            if (asking) return
            asking = true
            // A browser says "not allowed" also when the user closes its picker: nothing to report.
            scope.launch {
                engine.startScreenShare()
                asking = false
            }
        }

        override fun stopScreenShare() = engine.stopScreenShare()

        override fun switchCamera() {
            if (!engine.isScreenSharing.value) session.switchCamera()
        }
    }
}
