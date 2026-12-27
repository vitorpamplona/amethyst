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

import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
 * The audio room the user is in, on iOS: what Android's `NestActivity` and `NestForegroundService`
 * hold. One room at a time, owned here rather than by a screen, so it keeps playing while the user
 * browses the app (minimized) or leaves it (the `audio` background mode, with the session active).
 *
 * - [open] starts a room (the lobby's Join, a room card, a live bubble) and activates the
 *   play-and-record audio session; opening another room leaves the first, as Android's
 *   single-task `NestActivity` does.
 * - The room's ViewModels live in its own [ActiveRoom.viewModelStore], cleared by [leave], which is
 *   what finishing the Activity does on Android.
 * - Interruptions (a phone call, Siri, an alarm) reach the room through [NestAudioFocusBus], as
 *   Android's audio-focus losses do: the room goes silent and mutes the mic, then comes back. The
 *   AVAudioEngine players restart themselves once iOS lets them.
 *
 * All calls on the main thread.
 */
internal class IosNestRoomCoordinator(
    private val httpClients: RoleBasedKtorClients,
    private val userAgent: String,
    internal val cleanupScope: CoroutineScope,
) {
    /** One room the user joined, and the ViewModel store its screens build into. */
    class ActiveRoom(
        val addressValue: String,
    ) : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }

    private val _active = MutableStateFlow<ActiveRoom?>(null)

    /** The room the user is in, or null. */
    val active: StateFlow<ActiveRoom?> = _active.asStateFlow()

    private val _minimized = MutableStateFlow(false)

    /** Whether the room is collapsed to the mini player over the app. */
    val minimized: StateFlow<Boolean> = _minimized.asStateFlow()

    private val _viewModel = MutableStateFlow<NestViewModel?>(null)

    /** The room's ViewModel once its screen has built it: the mini player's mute and leave. */
    val viewModel: StateFlow<NestViewModel?> = _viewModel.asStateFlow()

    private val observers = mutableListOf<NSObjectProtocol>()
    private var interrupted = false

    /** Opens [addressValue]'s room full screen, leaving any other room first. */
    fun open(addressValue: String) {
        val current = _active.value
        if (current?.addressValue == addressValue) {
            _minimized.value = false
            return
        }
        if (current != null) leave()
        startAudioSession()
        _minimized.value = false
        _active.value = ActiveRoom(addressValue)
    }

    /** Collapses the room to the mini player; the audio goes on. */
    fun minimize() {
        if (_active.value != null) _minimized.value = true
    }

    /** Brings the minimized room back full screen. */
    fun expand() {
        _minimized.value = false
    }

    /**
     * Leaves the room: closes the speaker and the listener on the cleanup scope first, so the
     * microphone (and its orange dot) is released at once, then clears the room's ViewModels and,
     * a moment later, the audio session.
     */
    fun leave() {
        val room = _active.value ?: return
        _viewModel.value?.leave()
        _viewModel.value = null
        _active.value = null
        _minimized.value = false
        room.viewModelStore.clear()
        stopAudioSession()
    }

    internal fun attach(viewModel: NestViewModel) {
        _viewModel.value = viewModel
    }

    internal fun detach(viewModel: NestViewModel) {
        if (_viewModel.value === viewModel) _viewModel.value = null
    }

    /** The room's ViewModel over iOS's stack: Ktor (NSURLSession) for the token, quic-kmp, AudioToolbox, AVAudioEngine. */
    fun createViewModel(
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
            if (_active.value == null) RoomAudioSession.deactivate()
        }
    }

    private companion object {
        const val TAG = "IosNestRoom"
        const val SESSION_RELEASE_DELAY_MS = 1_500L
    }
}
