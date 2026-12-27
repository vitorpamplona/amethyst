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

import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.CallControls
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.CallManager
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.CallState
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.EndReason
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.MediaCallSession
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.ui.CallVideoSlots
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nipACWebRtcCalls.tags.CallType
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import platform.AVFAudio.AVAudioSession
import platform.AudioToolbox.AudioServicesPlaySystemSound
import platform.AudioToolbox.kSystemSoundID_Vibrate

private const val TAG = "IosCallCoordinator"
private const val VIBRATE_INTERVAL_MS = 2_000L

/** The call on screen: what the call layer draws. */
internal class ActiveIosCall(
    val accountViewModel: AccountViewModel,
    val callManager: CallManager,
    val controls: CallControls,
    val video: CallVideoSlots,
)

/**
 * Runs calls on iOS: one per process, beside the shared [CallManager] (the NIP-AC state machine
 * every account already has). It opens the WebRTC media for a call when one starts or rings, tells
 * CallKit about it, and closes it all when the call ends.
 *
 * CallKit ([IosCallKit]) shows the native ringing and in-call UI where it is allowed
 * ([CallKitAvailability]: not on the China storefront). Where it is not, or where iOS refuses a
 * call (Do Not Disturb), the call still runs, on the app's own call screen only, and an incoming
 * call vibrates instead of ringing.
 *
 * No PushKit: there is no VoIP push server, so a call rings only while the app runs and its relay
 * connections are up (in the foreground, or briefly after leaving it). An offer that arrives later
 * is ignored by [CallManager] as too old, and the caller sees the call time out.
 *
 * Main thread only.
 */
internal class IosCallCoordinator(
    private val media: IosCallMediaFactory,
) : CallKitActions {
    private val scope = MainScope()
    private val audioRouter by lazy { IosCallAudioRouter() }

    /** Made on the first call where CallKit is allowed, and kept: one provider per process. */
    private var callKit: IosCallKit? = null

    private val _active = MutableStateFlow<ActiveIosCall?>(null)
    val active: StateFlow<ActiveIosCall?> = _active.asStateFlow()

    private var session: MediaCallSession<*>? = null
    private var attached: AccountViewModel? = null
    private var watchJob: Job? = null
    private var vibrateJob: Job? = null

    /** The call id CallKit shows, while it does. */
    private var callKitCallId: String? = null
    private var outgoing = false

    /** Whether this build can place calls (false without the WebRTC framework). */
    val callsAvailable: Boolean get() = media.available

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
        callKitCallId?.let { callKit?.reportEnded(it, CallKitEndReason.FAILED) }
        leaveCall(accountViewModel.callManager)
        finishCall()
        _active.value = null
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

    /** Calls [peers] from the logged-in account; the call layer shows it at once. */
    fun startCall(
        peers: Set<HexKey>,
        callType: CallType,
    ) {
        val viewModel = attached ?: return
        if (!media.available) return
        if (viewModel.callManager.state.value !is CallState.Idle || session != null) return
        val opened = openMedia(viewModel) ?: return
        outgoing = true
        opened.initiate(peers, callType)
    }

    private fun openMedia(viewModel: AccountViewModel): MediaCallSession<*>? {
        session?.let { return it }
        val account = viewModel.account
        val opened =
            media.createSession(
                callManager = viewModel.callManager,
                scope = scope,
                audioRouter = audioRouter,
                publishWrap = { account.publishCallSignaling(it) },
                signerProvider = { account.signer },
                localPubKey = account.signer.pubKey,
                settingsProvider = { account.settings },
            ) ?: return null
        session = opened.session
        // Who owns the audio session is settled before WebRTC opens it: CallKit, unless this storefront forbids it.
        media.useCallKitAudio(CallKitAvailability.isCallKitAllowed())
        _active.value = ActiveIosCall(viewModel, viewModel.callManager, Controls(opened.session, viewModel.callManager), opened.video)
        return opened.session
    }

    /**
     * The call screen found no call to show (it reads Idle): a call that never got going (WebRTC
     * failed to open before the offer went out) is dropped here, since no state change will.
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
        when (state) {
            is CallState.Idle -> {
                finishCall()
                _active.value = null
            }

            is CallState.Offering -> {
                if (callKitCallId == null) reportOutgoing(viewModel, state.callId, state.peerPubKeys, state.callType)
            }

            is CallState.IncomingCall -> {
                if (!media.available) return
                if (openMedia(viewModel) == null) return
                outgoing = false
                reportIncoming(viewModel, state)
            }

            is CallState.Connecting -> {
                stopVibrating()
                if (outgoing) callKitCallId?.let { callKit?.reportOutgoingConnecting(it) }
            }

            is CallState.Connected -> {
                stopVibrating()
                if (outgoing) callKitCallId?.let { callKit?.reportOutgoingConnected(it) }
            }

            is CallState.Ended -> {
                stopVibrating()
                endInCallKit(state)
                // The screen keeps showing "Call ended" until Idle; the media goes now.
                finishCall()
            }
        }
    }

    private fun callKitOrNull(): IosCallKit? {
        if (!CallKitAvailability.isCallKitAllowed()) return null
        return callKit ?: IosCallKit(this).also { callKit = it }
    }

    private fun reportIncoming(
        viewModel: AccountViewModel,
        state: CallState.IncomingCall,
    ) {
        val kit = callKitOrNull()
        if (kit == null) {
            startVibrating()
            return
        }
        if (callKitCallId == state.callId) return
        callKitCallId = state.callId
        val others = state.groupMembers - viewModel.account.signer.pubKey
        kit.reportIncoming(state.callId, displayName(viewModel, others), state.callerPubKey, state.callType == CallType.VIDEO) { shown ->
            if (!shown) {
                // iOS said no (Do Not Disturb, Focus): the app's own screen rings instead.
                callKitCallId = null
                media.useCallKitAudio(false)
                if (viewModel.callManager.state.value is CallState.IncomingCall) startVibrating()
            }
        }
    }

    private fun reportOutgoing(
        viewModel: AccountViewModel,
        callId: String,
        peers: Set<HexKey>,
        callType: CallType,
    ) {
        val kit = callKitOrNull() ?: return
        callKitCallId = callId
        kit.startOutgoing(callId, displayName(viewModel, peers), peers.first(), callType == CallType.VIDEO) { started ->
            if (!started) {
                callKitCallId = null
                media.useCallKitAudio(false)
            }
        }
    }

    private fun endInCallKit(state: CallState.Ended) {
        val callId = callKitCallId ?: return
        callKitCallId = null
        val kit = callKit ?: return
        if (!kit.knows(callId)) return
        when (state.reason) {
            // Ended here (our buttons): an end action, as CallKit asks for a local hang-up.
            EndReason.HANGUP, EndReason.REJECTED -> kit.requestEnd(callId)

            EndReason.PEER_HANGUP, EndReason.PEER_REJECTED -> kit.reportEnded(callId, CallKitEndReason.REMOTE_ENDED)

            EndReason.TIMEOUT -> kit.reportEnded(callId, CallKitEndReason.UNANSWERED)

            EndReason.ERROR -> kit.reportEnded(callId, CallKitEndReason.FAILED)

            EndReason.ANSWERED_ELSEWHERE -> kit.reportEnded(callId, CallKitEndReason.ANSWERED_ELSEWHERE)
        }
    }

    private fun finishCall() {
        stopVibrating()
        session?.close()
        session = null
        outgoing = false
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

    // ---- Ringing without CallKit ----

    private fun startVibrating() {
        if (vibrateJob != null) return
        vibrateJob =
            scope.launch {
                while (isActive) {
                    AudioServicesPlaySystemSound(kSystemSoundID_Vibrate)
                    delay(VIBRATE_INTERVAL_MS)
                }
            }
    }

    private fun stopVibrating() {
        vibrateJob?.cancel()
        vibrateJob = null
    }

    // ---- CallKit's requests ----

    private fun currentState(callId: String): CallState? {
        val manager = attached?.callManager ?: return null
        return manager.state.value.takeIf { manager.currentCallId() == callId }
    }

    override fun onStartCall(callId: String) {
        Log.d(TAG) { "CallKit started ${callId.take(8)}" }
    }

    override fun onAnswer(callId: String): Boolean {
        val state = currentState(callId) as? CallState.IncomingCall ?: return false
        stopVibrating()
        session?.accept(state.sdpOffer) ?: return false
        return true
    }

    override fun onEnd(callId: String) {
        if (callKitCallId == callId) callKitCallId = null
        val manager = attached?.callManager ?: return
        val state = currentState(callId) ?: return
        scope.launch {
            if (state is CallState.IncomingCall) manager.rejectCall() else manager.hangup()
        }
    }

    override fun onSetMuted(
        callId: String,
        muted: Boolean,
    ) {
        session?.setMuted(muted)
    }

    override fun onSetHeld(
        callId: String,
        onHold: Boolean,
    ) {
        session?.setOnHold(onHold)
    }

    override fun onAudioActivated(session: AVAudioSession) {
        media.audioSessionDidActivate(session)
        audioRouter.refresh()
    }

    override fun onAudioDeactivated(session: AVAudioSession) {
        media.audioSessionDidDeactivate(session)
    }

    override fun onReset() {
        callKitCallId = null
        attached?.callManager?.let { manager -> scope.launch { manager.hangup() } }
    }

    /**
     * The call screen's buttons: where CallKit shows the call, Accept and Mute go through it, so
     * the system UI and the audio session follow; otherwise straight to the session.
     */
    private inner class Controls(
        private val session: MediaCallSession<*>,
        private val callManager: CallManager,
    ) : CallControls by session {
        private fun callKitCall(): String? = callManager.currentCallId()?.takeIf { it == callKitCallId && callKit?.knows(it) == true }

        override fun accept(sdpOffer: String) {
            val callId = callKitCall()
            if (callId != null) callKit?.requestAnswer(callId) else session.accept(sdpOffer)
            stopVibrating()
        }

        override fun toggleMute() {
            val callId = callKitCall()
            if (callId != null) callKit?.requestMuted(callId, !session.isAudioMuted.value) else session.toggleMute()
        }
    }
}
