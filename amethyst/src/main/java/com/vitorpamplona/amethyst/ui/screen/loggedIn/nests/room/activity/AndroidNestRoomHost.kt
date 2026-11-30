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
package com.vitorpamplona.amethyst.ui.screen.loggedIn.nests.room.activity

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.core.net.toUri
import com.vitorpamplona.amethyst.Amethyst
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.nests.room.NestRoomHost
import com.vitorpamplona.amethyst.commons.viewmodels.NestUiState
import com.vitorpamplona.amethyst.commons.viewmodels.NestViewModel
import com.vitorpamplona.amethyst.ui.MainActivity
import com.vitorpamplona.amethyst.ui.navigation.navs.BouncingIntentNav
import com.vitorpamplona.amethyst.ui.screen.loggedIn.nests.room.lifecycle.NestForegroundServiceLifecycle
import com.vitorpamplona.amethyst.ui.screen.loggedIn.nests.room.lifecycle.PipBridge
import com.vitorpamplona.nestsclient.NestsRoomConfig
import com.vitorpamplona.nestsclient.OkHttpNestsClient
import com.vitorpamplona.nestsclient.audio.AudioRecordCapture
import com.vitorpamplona.nestsclient.audio.AudioTrackPlayer
import com.vitorpamplona.nestsclient.audio.MediaCodecOpusDecoder
import com.vitorpamplona.nestsclient.audio.MediaCodecOpusEncoder
import com.vitorpamplona.nestsclient.transport.QuicWebTransportFactory
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import kotlinx.coroutines.CoroutineScope
import com.vitorpamplona.amethyst.ui.call.KeepScreenOn as KeepWindowOn

/**
 * [NestActivity]'s answers to the shared room screen: the Android audio
 * stack (OkHttp HTTP, pure-Kotlin QUIC, MediaCodec Opus, AudioTrack +
 * AudioRecord on the speaker side), Picture-in-Picture, the foreground
 * service, and the bounce back to [MainActivity] for anything the room
 * opens.
 */
@Stable
internal class AndroidNestRoomHost(
    private val activity: NestActivity,
    override val canMinimize: Boolean,
    private val onMuteState: (Boolean) -> Unit,
    private val onConnectedChange: (Boolean) -> Unit,
) : NestRoomHost {
    override val leaveScope: CoroutineScope get() = Amethyst.instance.applicationIOScope

    override fun createViewModel(
        room: NestsRoomConfig,
        signer: NostrSigner,
    ): NestViewModel =
        NestViewModel(
            // Named parameter — `OkHttpNestsClient`'s primary constructor
            // declares `callTimeoutMs` first with a default, so the
            // function reference must be passed explicitly to the
            // `httpClient` slot rather than as the first positional arg.
            httpClient = OkHttpNestsClient(httpClient = Amethyst.instance.roleBasedHttpClientBuilder::okHttpClientForVideo),
            transport = QuicWebTransportFactory(userAgent = Amethyst.instance.appAgent),
            decoderFactory = { channelCount, sampleRate ->
                MediaCodecOpusDecoder(channelCount = channelCount, sampleRate = sampleRate)
            },
            playerFactory = { channelCount, sampleRate ->
                AudioTrackPlayer(channelCount = channelCount, sampleRate = sampleRate)
            },
            signer = signer,
            room = room,
            captureFactory = { AudioRecordCapture() },
            encoderFactory = { MediaCodecOpusEncoder() },
            cleanupScope = Amethyst.instance.applicationIOScope,
        )

    /**
     * Routes the zap button can reach (UpdateZapAmount, ManualZapSplitPayment)
     * and the chat panel's tap-on-mention nav bounce through MainActivity;
     * routes that don't map to a `nostr:` URI are no-ops.
     */
    @Composable
    override fun rememberRoomNav(): INav {
        val scope = rememberCoroutineScope()
        return remember(activity, scope) { BouncingIntentNav(activity, scope) }
    }

    /**
     * NestActivity is a separate Android Activity without its own nav
     * stack, so the deep-link path goes through MainActivity. Launching
     * `nostr:npub1...` via ACTION_VIEW lets the existing MainActivity URI
     * handler route to Route.Profile (matches the path an external app or
     * clicked link inside the feed takes). NEW_TASK + REORDER_TO_FRONT
     * brings the already-running MainActivity instance forward; the
     * audio-room foreground service keeps audio alive while the user is
     * on the profile screen.
     */
    override fun openProfile(pubkeyHex: String): Boolean {
        val npub = NPub.create(pubkeyHex)
        return runCatching {
            activity.startActivity(
                Intent(Intent.ACTION_VIEW).apply {
                    data = "nostr:$npub".toUri()
                    setClass(activity, MainActivity::class.java)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                },
            )
        }.isSuccess
    }

    @Composable
    override fun KeepScreenOn() = KeepWindowOn()

    @Composable
    override fun SessionEffects(
        viewModel: NestViewModel,
        ui: NestUiState,
    ) {
        // System bridges: PIP overlay actions + foreground service.
        PipBridge(ui, activity.toggleMuteSignal, viewModel, onMuteState, onConnectedChange)
        NestForegroundServiceLifecycle(ui)

        // Tell NestActivity how to tear the session down when the user
        // closes PIP. Both close paths in PIP — the overlay's Leave
        // action and a swipe-dismiss while in PIP — invoke this so the
        // speaker handle close (releases AudioRecord and clears the
        // system mic indicator) and the listener close run on
        // cleanupScope (the application scope) before the activity destruction
        // queue eats viewModelScope.
        DisposableEffect(activity, viewModel) {
            activity.setPipCleanupAction { viewModel.leave() }
            onDispose { activity.setPipCleanupAction(null) }
        }
    }
}
