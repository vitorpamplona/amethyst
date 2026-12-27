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
package com.vitorpamplona.amethyst.ios.nests

import com.vitorpamplona.amethyst.commons.nests.room.NestRoomCoordinator
import com.vitorpamplona.amethyst.commons.service.http.RoleBasedKtorClients
import com.vitorpamplona.amethyst.commons.viewmodels.NestAudioFocusBus
import com.vitorpamplona.amethyst.commons.viewmodels.NestAudioFocusState
import com.vitorpamplona.amethyst.commons.viewmodels.NestViewModel
import com.vitorpamplona.nestsclient.KtorNestsClient
import com.vitorpamplona.nestsclient.NestsRoomConfig
import com.vitorpamplona.nestsclient.audio.AVAudioEngineCapture
import com.vitorpamplona.nestsclient.audio.AVAudioEnginePlayer
import com.vitorpamplona.nestsclient.audio.AudioToolboxOpusDecoder
import com.vitorpamplona.nestsclient.audio.AudioToolboxOpusEncoder
import com.vitorpamplona.nestsclient.audio.RoomAudioSession
import com.vitorpamplona.nestsclient.transport.QuicWebTransportFactory
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import platform.AVFAudio.AVAudioSessionInterruptionNotification
import platform.AVFAudio.AVAudioSessionInterruptionTypeBegan
import platform.AVFAudio.AVAudioSessionInterruptionTypeEnded
import platform.AVFAudio.AVAudioSessionInterruptionTypeKey
import platform.AVFAudio.AVAudioSessionRouteChangeNotification
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.darwin.NSObjectProtocol

/**
 * The audio room the user is in, on iOS: the shared [NestRoomCoordinator] over AudioToolbox,
 * AVAudioEngine and quic-kmp. The room also plays on while the user is out of the app (the `audio`
 * background mode, with the session active).
 *
 * - Opening a room activates the play-and-record audio session; leaving releases it a moment later.
 * - Interruptions (a phone call, Siri, an alarm) reach the room through [NestAudioFocusBus], as
 *   Android's audio-focus losses do: the room goes silent and mutes the mic, then comes back. The
 *   AVAudioEngine players restart themselves once iOS lets them.
 */
internal class IosNestRoomCoordinator(
    private val httpClients: RoleBasedKtorClients,
    private val userAgent: String,
    cleanupScope: CoroutineScope,
) : NestRoomCoordinator(cleanupScope) {
    private val observers = mutableListOf<NSObjectProtocol>()
    private var interrupted = false

    override fun onRoomOpened() = startAudioSession()

    override fun onRoomLeft() = stopAudioSession()

    /** The room's ViewModel over iOS's stack: Ktor (NSURLSession) for the token, quic-kmp, AudioToolbox, AVAudioEngine. */
    override fun createViewModel(
        room: NestsRoomConfig,
        signer: NostrSigner,
    ): NestViewModel =
        NestViewModel(
            httpClient = KtorNestsClient(httpClient = httpClients::ktorClientForVideo),
            transport = QuicWebTransportFactory(userAgent = userAgent),
            decoderFactory = { channelCount, sampleRate -> AudioToolboxOpusDecoder(channelCount = channelCount, sampleRate = sampleRate) },
            playerFactory = { channelCount, sampleRate -> AVAudioEnginePlayer(channelCount = channelCount, sampleRate = sampleRate) },
            signer = signer,
            room = room,
            captureFactory = { AVAudioEngineCapture() },
            encoderFactory = { AudioToolboxOpusEncoder() },
            cleanupScope = cleanupScope,
        )

    private fun startAudioSession() {
        if (!RoomAudioSession.activate()) Log.w(TAG, "The audio session did not activate; the players retry when they start")
        if (observers.isNotEmpty()) return
        val center = NSNotificationCenter.defaultCenter
        val main = NSOperationQueue.mainQueue
        observers +=
            center.addObserverForName(AVAudioSessionInterruptionNotification, null, main) { note ->
                val type = (note?.userInfo?.get(AVAudioSessionInterruptionTypeKey) as? NSNumber)?.unsignedLongValue
                when (type) {
                    AVAudioSessionInterruptionTypeBegan -> {
                        Log.i(TAG, "Audio interrupted (a call, Siri, an alarm): the room goes silent")
                        interrupted = true
                        NestAudioFocusBus.publish(NestAudioFocusState.TransientLoss)
                    }

                    AVAudioSessionInterruptionTypeEnded -> {
                        Log.i(TAG, "Audio interruption ended: the room comes back")
                        resumeAfterInterruption()
                    }

                    else -> {}
                }
            }
        // iOS does not always send the end of an interruption (the other app never released the
        // session); coming back to the app is the user's way to resume.
        observers +=
            center.addObserverForName(UIApplicationDidBecomeActiveNotification, null, main) { _ ->
                if (interrupted) resumeAfterInterruption()
            }
        observers +=
            center.addObserverForName(AVAudioSessionRouteChangeNotification, null, main) { _ ->
                Log.i(TAG, "Audio route changed (a headset in or out): the engines restart on their own")
            }
    }

    private fun resumeAfterInterruption() {
        if (!RoomAudioSession.activate()) return
        interrupted = false
        NestAudioFocusBus.publish(NestAudioFocusState.Granted)
    }

    private fun stopAudioSession() {
        observers.forEach { NSNotificationCenter.defaultCenter.removeObserver(it) }
        observers.clear()
        interrupted = false
        NestAudioFocusBus.publish(NestAudioFocusState.Granted)
        // The players and the microphone close on the cleanup scope; give them a moment, so the
        // session is not deactivated under a running engine (iOS refuses that), unless another
        // room started meanwhile.
        cleanupScope.launch(Dispatchers.Main) {
            delay(SESSION_RELEASE_DELAY_MS)
            if (active.value == null) RoomAudioSession.deactivate()
        }
    }

    private companion object {
        const val TAG = "IosNestRoom"
        const val SESSION_RELEASE_DELAY_MS = 1_500L
    }
}
