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
package com.vitorpamplona.amethyst.web

import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nests.room.NestRoomCoordinator
import com.vitorpamplona.amethyst.commons.service.connectivity.ConnectivityStatus
import com.vitorpamplona.amethyst.commons.service.connectivity.networkIdentityChanges
import com.vitorpamplona.amethyst.commons.service.http.RoleBasedKtorClients
import com.vitorpamplona.amethyst.commons.viewmodels.BroadcastUiState
import com.vitorpamplona.amethyst.commons.viewmodels.NestAudioFocusBus
import com.vitorpamplona.amethyst.commons.viewmodels.NestAudioFocusState
import com.vitorpamplona.amethyst.commons.viewmodels.NestNetworkChangeBus
import com.vitorpamplona.amethyst.commons.viewmodels.NestViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.buildParticipantGrid
import com.vitorpamplona.amethyst.web.playback.WebPlayerPool
import com.vitorpamplona.nestsclient.KtorNestsClient
import com.vitorpamplona.nestsclient.NestsRoomConfig
import com.vitorpamplona.nestsclient.audio.BrowserRoomAudio
import com.vitorpamplona.nestsclient.audio.WebCodecsOpusDecoder
import com.vitorpamplona.nestsclient.audio.WebCodecsOpusEncoder
import com.vitorpamplona.nestsclient.audio.hasAudioWorklet
import com.vitorpamplona.nestsclient.audio.hasMicrophoneAccess
import com.vitorpamplona.nestsclient.audio.hasWebCodecsDecoder
import com.vitorpamplona.nestsclient.audio.hasWebCodecsEncoder
import com.vitorpamplona.nestsclient.transport.BrowserWebTransportFactory
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.MeetingSpaceEvent
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** Whether this browser can play an audio room. It may still have no way to speak: [WebNestRoomCoordinator] then offers none. */
internal fun canPlayAudioRooms(): Boolean = hasWebCodecsDecoder() && hasAudioWorklet()

/**
 * The audio room the user is in, in the browser: the shared [NestRoomCoordinator] over the browser's
 * WebTransport (or a WebSocket), WebCodecs' Opus and Web Audio.
 *
 * A hidden tab keeps playing and speaking: the sound arrives by messages, which a browser does not
 * slow down as it does timers. What stops there is Compose, which draws nothing, so [followWhileHidden]
 * does what the room's screen would.
 */
class WebNestRoomCoordinator(
    private val httpClients: RoleBasedKtorClients,
    connectivity: Flow<ConnectivityStatus>,
    /** A voice or video call is on screen: the room goes silent, microphone included, until it ends. */
    callUp: Flow<Boolean>,
    cleanupScope: CoroutineScope,
) : NestRoomCoordinator(cleanupScope) {
    private val audio = BrowserRoomAudio()
    private val canSpeak = hasWebCodecsEncoder() && hasMicrophoneAccess()

    init {
        cleanupScope.launch(Dispatchers.Main) {
            // The session sits on the old network's address: start it again now rather than after its idle timeout.
            launch { connectivity.networkIdentityChanges().collect { if (active.value != null) NestNetworkChangeBus.publish() } }
            launch { callUp.collect { NestAudioFocusBus.publish(if (it) NestAudioFocusState.TransientLoss else NestAudioFocusState.Granted) } }
            active.collectLatest { room ->
                if (room == null) return@collectLatest
                coroutineScope {
                    launch { followWhileHidden(room) }
                    launch { reconnectAfterFreeze() }
                }
            }
        }
        // Closing the tab by mistake would cut the user off mid-sentence.
        warnBeforeUnloadWhile { viewModel.value?.uiState?.value?.broadcast is BroadcastUiState.Broadcasting }
    }

    override fun onRoomOpened() {
        WebPlayerPool.pauseAll()
        audio.open()
    }

    override fun onRoomLeft() = audio.close()

    override fun createViewModel(
        room: NestsRoomConfig,
        signer: NostrSigner,
    ): NestViewModel =
        NestViewModel(
            httpClient = KtorNestsClient(httpClient = httpClients::ktorClientForVideo),
            transport = BrowserWebTransportFactory(),
            decoderFactory = { channelCount, sampleRate -> WebCodecsOpusDecoder(channelCount = channelCount, sampleRate = sampleRate) },
            playerFactory = { channelCount, sampleRate -> audio.player(channelCount = channelCount, sampleRate = sampleRate) },
            signer = signer,
            room = room,
            captureFactory = if (canSpeak) ({ audio.microphone(onLost = { reason -> viewModel.value?.failBroadcast(reason) }) }) else null,
            encoderFactory = if (canSpeak) ({ WebCodecsOpusEncoder() }) else null,
            cleanupScope = cleanupScope,
        )

    /**
     * While the tab is hidden nothing is recomposed, and the room's screen learns there who is on
     * stage, that the host removed the user and that the room closed. Until it is back, this does.
     */
    private suspend fun followWhileHidden(room: ActiveRoom) {
        val viewModel = viewModel.filterNotNull().first()
        val note = LocalCache.getAddressableNoteIfExists(room.addressValue) ?: return
        val events = note.flow().metadata.stateFlow.map { it.note.event as? MeetingSpaceEvent }
        combine(events.filterNotNull(), viewModel.presences, viewModel.wasKicked) { event, presences, wasKicked -> Triple(event, presences, wasKicked) }
            .collect { (event, presences, wasKicked) ->
                if (isPageVisible() || active.value !== room) return@collect
                if (wasKicked || !event.isLive()) {
                    leave()
                    return@collect
                }
                val grid = buildParticipantGrid(event.participants(), presences, hostPubkey = event.pubKey, roleGrantSec = event.createdAt)
                viewModel.updateSpeakers(grid.onStage.mapTo(HashSet()) { it.pubkey })
            }
    }

    /**
     * A phone freezes a hidden page, and the relay gives up on it meanwhile. The page only learns
     * that much later, so once its own clock shows it stood still, it connects again.
     */
    private suspend fun reconnectAfterFreeze() {
        var lastTick = TimeSource.Monotonic.markNow()
        while (true) {
            delay(TICK)
            val slept = lastTick.elapsedNow()
            lastTick = TimeSource.Monotonic.markNow()
            // A hidden tab that isn't frozen still ticks at least once a minute.
            if (slept > FROZEN_AFTER) {
                Log.i(TAG) { "The page stood still for $slept: connecting to the room again" }
                NestNetworkChangeBus.publish()
            }
        }
    }

    private companion object {
        const val TAG = "WebNestRoom"
        val TICK = 5.seconds
        val FROZEN_AFTER = 90.seconds
    }
}
