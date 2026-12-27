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
package com.vitorpamplona.amethyst.commons.nests.room

import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import com.vitorpamplona.amethyst.commons.viewmodels.NestViewModel
import com.vitorpamplona.nestsclient.NestsRoomConfig
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The audio room the user is in, where the app itself hosts it (iOS, the web): what Android's
 * `NestActivity` and `NestForegroundService` hold. One room at a time, owned here rather than by a
 * screen, so it keeps playing while the user browses the app (minimized).
 *
 * - [open] starts a room (the lobby's Join, a room card, a live bubble); opening another room
 *   leaves the first, as Android's single-task `NestActivity` does.
 * - The room's ViewModels live in its own [ActiveRoom.viewModelStore], cleared by [leave], which is
 *   what finishing the Activity does on Android.
 *
 * The front end brings the network and audio stack ([createViewModel]) and whatever its system needs
 * while a room is up ([onRoomOpened], [onRoomLeft]). All calls on the main thread.
 */
abstract class NestRoomCoordinator(
    /** Outlives the room and the account, so the last presence and the cleanup still go out. */
    val cleanupScope: CoroutineScope,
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

    /** The room's ViewModel over this platform's HTTP, transport and audio stack. */
    abstract fun createViewModel(
        room: NestsRoomConfig,
        signer: NostrSigner,
    ): NestViewModel

    /** A room is about to start, still inside the user's tap. */
    protected abstract fun onRoomOpened()

    /** The user is out of the room; its ViewModel closes the speaker and the listener on [cleanupScope]. */
    protected abstract fun onRoomLeft()

    /** Opens [addressValue]'s room full screen, leaving any other room first. */
    fun open(addressValue: String) {
        val current = _active.value
        if (current?.addressValue == addressValue) {
            _minimized.value = false
            return
        }
        if (current != null) leave()
        onRoomOpened()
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
     * microphone (and the system's sign that it is on) is released at once, then clears the room's
     * ViewModels.
     */
    fun leave() {
        val room = _active.value ?: return
        _viewModel.value?.leave()
        _viewModel.value = null
        _active.value = null
        _minimized.value = false
        room.viewModelStore.clear()
        onRoomLeft()
    }

    fun attach(viewModel: NestViewModel) {
        _viewModel.value = viewModel
    }

    fun detach(viewModel: NestViewModel) {
        if (_viewModel.value === viewModel) _viewModel.value = null
    }
}
