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

import com.vitorpamplona.quartz.utils.Log
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCSignatureOverride
import platform.AVFAudio.AVAudioSession
import platform.CallKit.CXAnswerCallAction
import platform.CallKit.CXCallAction
import platform.CallKit.CXCallController
import platform.CallKit.CXCallEndedReasonAnsweredElsewhere
import platform.CallKit.CXCallEndedReasonDeclinedElsewhere
import platform.CallKit.CXCallEndedReasonFailed
import platform.CallKit.CXCallEndedReasonRemoteEnded
import platform.CallKit.CXCallEndedReasonUnanswered
import platform.CallKit.CXCallUpdate
import platform.CallKit.CXEndCallAction
import platform.CallKit.CXHandle
import platform.CallKit.CXHandleTypeGeneric
import platform.CallKit.CXProvider
import platform.CallKit.CXProviderConfiguration
import platform.CallKit.CXProviderDelegateProtocol
import platform.CallKit.CXSetHeldCallAction
import platform.CallKit.CXSetMutedCallAction
import platform.CallKit.CXStartCallAction
import platform.CallKit.CXTransaction
import platform.Foundation.NSDate
import platform.Foundation.NSUUID
import platform.darwin.NSObject
import objcnames.classes.AVAudioSession as ForwardAVAudioSession

private const val TAG = "IosCallKit"

/** Why a call ended, as CallKit's recents and lock screen name it. */
internal enum class CallKitEndReason(
    val code: Long,
) {
    REMOTE_ENDED(CXCallEndedReasonRemoteEnded),
    UNANSWERED(CXCallEndedReasonUnanswered),
    FAILED(CXCallEndedReasonFailed),
    ANSWERED_ELSEWHERE(CXCallEndedReasonAnsweredElsewhere),
    DECLINED_ELSEWHERE(CXCallEndedReasonDeclinedElsewhere),
}

/** What the system call UI asks the app to do. Called on the main thread. */
internal interface CallKitActions {
    /** The system approved our outgoing call. */
    fun onStartCall(callId: String)

    /** The user answered in the system UI (or ours, through [IosCallKit.requestAnswer]); false fails the action. */
    fun onAnswer(callId: String): Boolean

    /** The user ended or declined the call in the system UI (or ours, through [IosCallKit.requestEnd]). */
    fun onEnd(callId: String)

    fun onSetMuted(
        callId: String,
        muted: Boolean,
    )

    /** Another call (a phone call) put ours on hold, or gave the line back. */
    fun onSetHeld(
        callId: String,
        onHold: Boolean,
    )

    fun onAudioActivated(session: AVAudioSession)

    fun onAudioDeactivated(session: AVAudioSession)

    /** CallKit dropped every call (the provider was reset). */
    fun onReset()
}

/**
 * The CallKit provider: the native ringing screen, the lock-screen call UI, the green status pill,
 * and the system's arbitration with phone calls. One per process, made only where
 * [CallKitAvailability.isCallKitAllowed] (never on the China storefront).
 *
 * A NIP-AC call id names the call to the app; CallKit wants a UUID, so each call gets a fresh one,
 * kept beside its id (a call id need not be a UUID). Calls are not written to the phone's Recents:
 * a call's peers are Nostr keys, and Android's calls stay out of its call log too.
 *
 * Main thread only: the provider delivers its delegate calls on the main queue.
 */
internal class IosCallKit(
    private val actions: CallKitActions,
) {
    private val uuids = mutableMapOf<String, NSUUID>()
    private val delegate = Delegate()
    private val controller = CXCallController()
    private val provider =
        CXProvider(
            CXProviderConfiguration().apply {
                supportsVideo = true
                maximumCallGroups = 1u
                maximumCallsPerCallGroup = 1u
                supportedHandleTypes = setOf(CXHandleTypeGeneric)
                includesCallsInRecents = false
            },
        ).also { it.setDelegate(delegate, null) }

    /** Whether CallKit knows [callId] (it was reported or started here, and has not ended). */
    fun knows(callId: String): Boolean = callId in uuids

    private fun uuidFor(callId: String): NSUUID = uuids.getOrPut(callId) { NSUUID() }

    private fun callIdOf(uuid: NSUUID): String? = uuids.entries.firstOrNull { it.value.isEqual(uuid) }?.key

    private fun update(
        displayName: String,
        handle: String,
        hasVideo: Boolean,
    ) = CXCallUpdate().apply {
        remoteHandle = CXHandle(type = CXHandleTypeGeneric, value = handle)
        localizedCallerName = displayName
        this.hasVideo = hasVideo
        supportsHolding = true
        supportsGrouping = false
        supportsUngrouping = false
        supportsDTMF = false
    }

    /** Shows the system's incoming-call UI. [onResult] gets false when iOS refused it (Do Not Disturb, a blocked caller). */
    fun reportIncoming(
        callId: String,
        displayName: String,
        handle: String,
        hasVideo: Boolean,
        onResult: (Boolean) -> Unit,
    ) {
        val uuid = uuidFor(callId)
        provider.reportNewIncomingCallWithUUID(uuid, update(displayName, handle, hasVideo)) { error ->
            if (error != null) {
                Log.w(TAG) { "CallKit refused the incoming call: ${error.localizedDescription}" }
                uuids.remove(callId)
            }
            onResult(error == null)
        }
    }

    /** Asks the system to start our outgoing call; [CallKitActions.onStartCall] follows on approval. */
    fun startOutgoing(
        callId: String,
        displayName: String,
        handle: String,
        hasVideo: Boolean,
        onResult: (Boolean) -> Unit,
    ) {
        val uuid = uuidFor(callId)
        val action =
            CXStartCallAction(uuid, CXHandle(type = CXHandleTypeGeneric, value = handle)).apply {
                video = hasVideo
            }
        controller.requestTransaction(CXTransaction(action)) { error ->
            if (error != null) {
                Log.w(TAG) { "CallKit refused the outgoing call: ${error.localizedDescription}" }
                uuids.remove(callId)
                onResult(false)
            } else {
                // The start action only carries the handle: give the call its name.
                provider.reportCallWithUUID(uuid, updated = update(displayName, handle, hasVideo))
                onResult(true)
            }
        }
    }

    fun reportOutgoingConnecting(callId: String) {
        val uuid = uuids[callId] ?: return
        provider.reportOutgoingCallWithUUID(uuid, startedConnectingAtDate = NSDate())
    }

    fun reportOutgoingConnected(callId: String) {
        val uuid = uuids[callId] ?: return
        provider.reportOutgoingCallWithUUID(uuid, connectedAtDate = NSDate())
    }

    /** Answers through CallKit, so the system UI and the audio session follow (our Accept button). */
    fun requestAnswer(callId: String) = request(callId) { CXAnswerCallAction(it) }

    /** Ends through CallKit (our Hang up button), so the system UI drops the call. */
    fun requestEnd(callId: String) = request(callId) { CXEndCallAction(it) }

    /** Mutes through CallKit (our Mute button), so the system UI shows the same state. */
    fun requestMuted(
        callId: String,
        muted: Boolean,
    ) = request(callId) { CXSetMutedCallAction(it, muted) }

    private fun request(
        callId: String,
        action: (NSUUID) -> CXCallAction,
    ) {
        val uuid = uuids[callId] ?: return
        controller.requestTransaction(CXTransaction(action(uuid))) { error ->
            if (error != null) Log.w(TAG) { "CallKit transaction failed: ${error.localizedDescription}" }
        }
    }

    /** The call ended on the other side or by itself: the system UI drops it. */
    fun reportEnded(
        callId: String,
        reason: CallKitEndReason,
    ) {
        val uuid = uuids.remove(callId) ?: return
        provider.reportCallWithUUID(uuid, endedAtDate = NSDate(), reason = reason.code)
    }

    /** Forgets a call CallKit already ended (its end action ran). */
    fun forget(callId: String) {
        uuids.remove(callId)
    }

    private inner class Delegate :
        NSObject(),
        CXProviderDelegateProtocol {
        override fun providerDidReset(provider: CXProvider) {
            uuids.clear()
            actions.onReset()
        }

        override fun provider(
            provider: CXProvider,
            performStartCallAction: CXStartCallAction,
        ) {
            val callId = callIdOf(performStartCallAction.callUUID)
            if (callId == null) {
                performStartCallAction.fail()
                return
            }
            actions.onStartCall(callId)
            performStartCallAction.fulfill()
        }

        override fun provider(
            provider: CXProvider,
            performAnswerCallAction: CXAnswerCallAction,
        ) {
            val callId = callIdOf(performAnswerCallAction.callUUID)
            if (callId != null && actions.onAnswer(callId)) {
                performAnswerCallAction.fulfill()
            } else {
                performAnswerCallAction.fail()
            }
        }

        override fun provider(
            provider: CXProvider,
            performEndCallAction: CXEndCallAction,
        ) {
            val callId = callIdOf(performEndCallAction.callUUID)
            if (callId != null) {
                uuids.remove(callId)
                actions.onEnd(callId)
            }
            performEndCallAction.fulfill()
        }

        override fun provider(
            provider: CXProvider,
            performSetMutedCallAction: CXSetMutedCallAction,
        ) {
            val callId = callIdOf(performSetMutedCallAction.callUUID)
            if (callId != null) actions.onSetMuted(callId, performSetMutedCallAction.muted)
            performSetMutedCallAction.fulfill()
        }

        override fun provider(
            provider: CXProvider,
            performSetHeldCallAction: CXSetHeldCallAction,
        ) {
            val callId = callIdOf(performSetHeldCallAction.callUUID)
            if (callId != null) actions.onSetHeld(callId, performSetHeldCallAction.onHold)
            performSetHeldCallAction.fulfill()
        }

        // CallKit's header forward-declares AVAudioSession; the object is the real one, and Kotlin/Native
        // checks the cast against its runtime class (the compiler only sees the forward declaration).
        @Suppress("CAST_NEVER_SUCCEEDS")
        @OptIn(ExperimentalForeignApi::class)
        @ObjCSignatureOverride
        override fun provider(
            provider: CXProvider,
            didActivateAudioSession: ForwardAVAudioSession,
        ) {
            actions.onAudioActivated(didActivateAudioSession as AVAudioSession)
        }

        // CallKit's header forward-declares AVAudioSession; the object is the real one, and Kotlin/Native
        // checks the cast against its runtime class (the compiler only sees the forward declaration).
        @Suppress("CAST_NEVER_SUCCEEDS")
        @OptIn(ExperimentalForeignApi::class)
        @ObjCSignatureOverride
        override fun provider(
            provider: CXProvider,
            didDeactivateAudioSession: ForwardAVAudioSession,
        ) {
            actions.onAudioDeactivated(didDeactivateAudioSession as AVAudioSession)
        }
    }
}
