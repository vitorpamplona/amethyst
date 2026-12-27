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

import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.CallManager
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.CallAudioRouter
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.MediaCallSession
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCAudioSession
import com.vitorpamplona.amethyst.ios.webrtc.cinterop.RTCInitializeSSL
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.EphemeralGiftWrapEvent
import com.vitorpamplona.quartz.utils.Log
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineScope
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryOptionAllowBluetooth
import platform.AVFAudio.AVAudioSessionCategoryPlayAndRecord
import platform.AVFAudio.AVAudioSessionModeVoiceChat

private const val TAG = "IosWebRtc"

/**
 * The WebRTC binding: Google's WebRTC for iOS (stasel/WebRTC's prebuilt `WebRTC.xcframework`,
 * BSD-3-Clause; tools/webrtc-ios), through the `webrtc` cinterop that only a Mac can run. The
 * stand-in elsewhere is `src/iosNoWebRtcMain/.../IosWebRtc.kt`.
 */
@OptIn(ExperimentalForeignApi::class)
internal object IosWebRtc : IosCallMediaFactory {
    private val sslReady by lazy { RTCInitializeSSL() }

    override val available: Boolean get() = true

    override fun createSession(
        callManager: CallManager,
        scope: CoroutineScope,
        audioRouter: CallAudioRouter,
        publishWrap: suspend (EphemeralGiftWrapEvent) -> Unit,
        signerProvider: suspend () -> NostrSigner,
        localPubKey: HexKey,
        settingsProvider: () -> AccountSettings,
    ): IosCallMedia {
        if (!sslReady) Log.w(TAG) { "RTCInitializeSSL failed" }
        configureAudioSession()
        val session =
            MediaCallSession(
                callManager = callManager,
                scope = scope,
                engine = WebRtcMediaEngine(),
                audioRouter = audioRouter,
                publishWrap = publishWrap,
                signerProvider = signerProvider,
                localPubKey = localPubKey,
                settingsProvider = settingsProvider,
            )
        return IosCallMedia(session, IosCallVideo(session))
    }

    /** The voice-chat category WebRTC wants (play and record), set before CallKit or WebRTC activates it. */
    private fun configureAudioSession() {
        // RTCAudioSessionConfiguration.webRTCConfiguration()'s category, mode and options, set on the
        // AVAudioSession RTCAudioSession wraps: its setConfiguration lives in an Objective-C category
        // the cinterop imports as an extension, and AVFAudio's call is the same thing.
        val rtc = RTCAudioSession.sharedInstance()
        rtc.lockForConfiguration()
        try {
            val set =
                AVAudioSession.sharedInstance().setCategory(
                    AVAudioSessionCategoryPlayAndRecord,
                    mode = AVAudioSessionModeVoiceChat,
                    options = AVAudioSessionCategoryOptionAllowBluetooth,
                    error = null,
                )
            if (!set) Log.w(TAG) { "Could not set the call's audio session category" }
        } finally {
            rtc.unlockForConfiguration()
        }
    }

    override fun useCallKitAudio(callKit: Boolean) {
        val rtc = RTCAudioSession.sharedInstance()
        rtc.useManualAudio = callKit
        // With CallKit the audio unit waits for provider(_:didActivate:); without it, it starts with the call.
        rtc.isAudioEnabled = !callKit
    }

    override fun audioSessionDidActivate(session: AVAudioSession) {
        val rtc = RTCAudioSession.sharedInstance()
        rtc.audioSessionDidActivate(session)
        rtc.isAudioEnabled = true
    }

    override fun audioSessionDidDeactivate(session: AVAudioSession) {
        val rtc = RTCAudioSession.sharedInstance()
        rtc.audioSessionDidDeactivate(session)
        rtc.isAudioEnabled = false
    }
}
