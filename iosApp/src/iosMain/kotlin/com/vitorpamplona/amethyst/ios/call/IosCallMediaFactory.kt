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
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.ui.CallVideoSlots
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.EphemeralGiftWrapEvent
import kotlinx.coroutines.CoroutineScope
import platform.AVFAudio.AVAudioSession

/** One call's media: the shared session over WebRTC, and how its video is drawn. */
internal class IosCallMedia(
    val session: MediaCallSession<*>,
    val video: CallVideoSlots,
)

/**
 * What the WebRTC binding gives the call layer. Two objects named `IosWebRtc` implement it: the
 * real one in `src/iosWebRtcMain` (compiled on a Mac, where the WebRTC framework's cinterop runs)
 * and a stand-in in `src/iosNoWebRtcMain` (elsewhere), whose [available] is false, so a Linux build
 * of `:iosApp` compiles and simply offers no calls.
 */
internal interface IosCallMediaFactory {
    /** Whether calls can run: false in a build without the WebRTC framework. */
    val available: Boolean

    /** Opens the media session for one call; null when WebRTC is missing. */
    fun createSession(
        callManager: CallManager,
        scope: CoroutineScope,
        audioRouter: CallAudioRouter,
        publishWrap: suspend (EphemeralGiftWrapEvent) -> Unit,
        signerProvider: suspend () -> NostrSigner,
        localPubKey: HexKey,
        settingsProvider: () -> AccountSettings,
    ): IosCallMedia?

    /**
     * CallKit owns the audio session ([callKit] true): WebRTC waits for CallKit's activation
     * (`RTCAudioSession.useManualAudio`) instead of activating it itself, as Apple asks. Without
     * CallKit (China, or a call CallKit refused) WebRTC activates it when the call's audio starts.
     */
    fun useCallKitAudio(callKit: Boolean)

    /** CallKit activated the audio session (`provider(_:didActivate:)`). */
    fun audioSessionDidActivate(session: AVAudioSession)

    /** CallKit deactivated it (`provider(_:didDeactivate:)`). */
    fun audioSessionDidDeactivate(session: AVAudioSession)
}
