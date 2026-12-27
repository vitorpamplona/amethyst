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
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.EphemeralGiftWrapEvent
import kotlinx.coroutines.CoroutineScope
import platform.AVFAudio.AVAudioSession

/**
 * The stand-in for the WebRTC binding where its cinterop cannot run (any host but a Mac): the
 * framework's headers need the Apple SDK. `:iosApp` still compiles, and offers no calls.
 * The real one is `src/iosWebRtcMain/.../IosWebRtc.kt`.
 */
internal object IosWebRtc : IosCallMediaFactory {
    override val available: Boolean get() = false

    override fun createSession(
        callManager: CallManager,
        scope: CoroutineScope,
        audioRouter: CallAudioRouter,
        publishWrap: suspend (EphemeralGiftWrapEvent) -> Unit,
        signerProvider: suspend () -> NostrSigner,
        localPubKey: HexKey,
        settingsProvider: () -> AccountSettings,
    ): IosCallMedia? = null

    override fun useCallKitAudio(callKit: Boolean) {}

    override fun audioSessionDidActivate(session: AVAudioSession) {}

    override fun audioSessionDidDeactivate(session: AVAudioSession) {}
}
