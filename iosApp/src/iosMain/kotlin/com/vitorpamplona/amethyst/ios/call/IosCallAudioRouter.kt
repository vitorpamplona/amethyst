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

import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.AudioRoute
import com.vitorpamplona.amethyst.commons.nipACWebRtcCalls.media.CallAudioRouter
import com.vitorpamplona.quartz.utils.Log
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionPortBluetoothA2DP
import platform.AVFAudio.AVAudioSessionPortBluetoothHFP
import platform.AVFAudio.AVAudioSessionPortBluetoothLE
import platform.AVFAudio.AVAudioSessionPortBuiltInMic
import platform.AVFAudio.AVAudioSessionPortBuiltInSpeaker
import platform.AVFAudio.AVAudioSessionPortDescription
import platform.AVFAudio.AVAudioSessionPortOverrideNone
import platform.AVFAudio.AVAudioSessionPortOverrideSpeaker
import platform.AVFAudio.AVAudioSessionRouteChangeNotification
import platform.AVFAudio.availableInputs
import platform.AVFAudio.currentRoute
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.darwin.NSObjectProtocol

private const val TAG = "IosCallAudioRouter"

private val BLUETOOTH_PORTS = setOf(AVAudioSessionPortBluetoothHFP, AVAudioSessionPortBluetoothA2DP, AVAudioSessionPortBluetoothLE)

/**
 * The call's audio output on iOS, read from and set on the shared `AVAudioSession` (which WebRTC's
 * `RTCAudioSession` wraps). Cycles as Android's `CallAudioManager` does: earpiece, then Bluetooth
 * when a headset is there, then the speaker, then back. A route the user picks elsewhere (Control
 * Center, plugging a headset in) shows up through the route-change notification.
 */
@OptIn(ExperimentalForeignApi::class)
internal class IosCallAudioRouter : CallAudioRouter {
    private val _audioRoute = MutableStateFlow(AudioRoute.EARPIECE)
    override val audioRoute: StateFlow<AudioRoute> = _audioRoute.asStateFlow()

    private var observer: NSObjectProtocol? =
        NSNotificationCenter.defaultCenter.addObserverForName(
            name = AVAudioSessionRouteChangeNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue,
        ) { _ -> refresh() }

    init {
        refresh()
    }

    private val session get() = AVAudioSession.sharedInstance()

    private fun currentOutputs(): List<String> = session.currentRoute.outputs.mapNotNull { (it as? AVAudioSessionPortDescription)?.portType }

    private fun bluetoothInput(): AVAudioSessionPortDescription? = session.availableInputs?.firstNotNullOfOrNull { port -> (port as? AVAudioSessionPortDescription)?.takeIf { it.portType in BLUETOOTH_PORTS } }

    fun refresh() {
        val outputs = currentOutputs()
        _audioRoute.value =
            when {
                outputs.any { it == AVAudioSessionPortBuiltInSpeaker } -> AudioRoute.SPEAKER
                outputs.any { it in BLUETOOTH_PORTS } -> AudioRoute.BLUETOOTH
                else -> AudioRoute.EARPIECE
            }
    }

    override fun cycleAudioRoute() {
        val bluetooth = bluetoothInput()
        val ok =
            when (_audioRoute.value) {
                AudioRoute.EARPIECE -> {
                    if (bluetooth != null) {
                        session.overrideOutputAudioPort(AVAudioSessionPortOverrideNone, null) && session.setPreferredInput(bluetooth, null)
                    } else {
                        session.overrideOutputAudioPort(AVAudioSessionPortOverrideSpeaker, null)
                    }
                }

                AudioRoute.BLUETOOTH -> {
                    session.overrideOutputAudioPort(AVAudioSessionPortOverrideSpeaker, null)
                }

                AudioRoute.SPEAKER -> {
                    val builtInMic = session.availableInputs?.firstNotNullOfOrNull { port -> (port as? AVAudioSessionPortDescription)?.takeIf { it.portType == AVAudioSessionPortBuiltInMic } }
                    session.overrideOutputAudioPort(AVAudioSessionPortOverrideNone, null) && session.setPreferredInput(builtInMic, null)
                }
            }
        if (!ok) Log.w(TAG) { "Could not change the audio route from ${_audioRoute.value}" }
        refresh()
    }

    fun release() {
        observer?.let { NSNotificationCenter.defaultCenter.removeObserver(it) }
        observer = null
    }
}
