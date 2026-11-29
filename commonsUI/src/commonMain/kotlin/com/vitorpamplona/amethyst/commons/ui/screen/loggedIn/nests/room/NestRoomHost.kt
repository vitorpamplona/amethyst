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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.nests.room

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.viewmodels.NestUiState
import com.vitorpamplona.amethyst.commons.viewmodels.NestViewModel
import com.vitorpamplona.nestsclient.NestsRoomConfig
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import kotlinx.coroutines.CoroutineScope

/**
 * What the shared audio-room screen ([NestRoomScreen]) needs from the platform that hosts it:
 * Android's `NestActivity` (a task of its own, a foreground service, Picture-in-Picture) or the
 * iOS room layer drawn over the app (an `AVAudioSession`, a mini player).
 */
@Stable
interface NestRoomHost {
    /** The room's [NestViewModel] over this platform's HTTP, QUIC and audio stack. */
    fun createViewModel(
        room: NestsRoomConfig,
        signer: NostrSigner,
    ): NestViewModel

    /**
     * Outlives the room screen and the account, so the final "left the room" presence and the
     * MoQ cleanup still go out after the screen closes or the user logs out.
     */
    val leaveScope: CoroutineScope

    /** Whether a connected room can collapse (Android's Picture-in-Picture, iOS's mini player). */
    val canMinimize: Boolean

    /**
     * Where a tap inside the room goes (a mention in the chat, a zap's manual split payment).
     * Android bounces it to the main activity; iOS collapses the room over the app's own nav.
     */
    @Composable
    fun rememberRoomNav(): INav

    /** Opens [pubkeyHex]'s profile from the participant sheet. False when nothing could open it. */
    fun openProfile(pubkeyHex: String): Boolean

    /**
     * Keeps the device awake while the room is connected, as a call does. Composed only while
     * connected; leaving the composition releases it.
     */
    @Composable
    fun KeepScreenOn()

    /**
     * The platform's effects tied to the room's live state, for as long as the room is up: the
     * foreground service and the PiP actions on Android, nothing more on iOS (its audio session
     * follows the room's lifetime instead).
     */
    @Composable
    fun SessionEffects(
        viewModel: NestViewModel,
        ui: NestUiState,
    ) {}
}

/** The [NestRoomHost] of the room on screen, for the room's sheets and bars. */
val LocalNestRoomHost = staticCompositionLocalOf<NestRoomHost> { error("No NestRoomHost provided: compose the room through NestRoomScreen") }
