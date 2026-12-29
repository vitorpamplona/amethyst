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
package com.vitorpamplona.amethyst.ios

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.amethyst.commons.audio.VoiceRecorder
import com.vitorpamplona.amethyst.commons.richtext.MediaUrlImage
import com.vitorpamplona.amethyst.commons.ui.note.platform.SkikoNotePlatform
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.ios.playback.IosVoiceRecorder
import com.vitorpamplona.amethyst.ios.playback.cache.IosVideoCache
import kotlinx.coroutines.launch

/** iOS's note media: the shared [SkikoNotePlatform], with voice messages, video prefetching, Photos and place names. */
internal object IosNotePlatform : SkikoNotePlatform() {
    // Core Location's geocoder names a note's place.
    @Composable
    override fun LoadCityName(
        geohashStr: String,
        onLoading: (@Composable () -> Unit)?,
        content: @Composable (String) -> Unit,
    ) = IosLoadCityName(geohashStr, onLoading, content)

    // Voice messages: the shared recording UI over AVAudioRecorder.

    override val canRecordAudio: Boolean get() = true

    @Composable
    override fun rememberVoiceRecorder(): VoiceRecorder = remember { IosVoiceRecorder() }

    /**
     * As on Android: a video card's player opens its video as soon as the card is composed, so the
     * videos further down get their first bytes cached ahead ([IosVideoCache]), unless videos load
     * only on a tap.
     */
    override fun prefetchVideos(
        owner: Any,
        urls: List<String>,
        accountViewModel: AccountViewModel,
    ) {
        IosVideoCache.prefetch(owner, if (accountViewModel.settings.startVideoPlayback()) urls else emptyList())
    }

    /**
     * The image viewer's save: to Photos (or Files, for a picture Photos won't take), decrypted when
     * it is an encrypted attachment, then a toast saying where it went.
     */
    @Composable
    override fun rememberImageSave(accountViewModel: AccountViewModel): ((MediaUrlImage) -> Unit)? {
        // The app's scope, not the dialog's: closing the viewer must not cancel a save.
        val scope = accountViewModel.viewModelScope
        val messages = rememberSaveMessages()
        return remember(accountViewModel, messages) {
            { image ->
                scope.launch {
                    // Null: that picture is already being saved.
                    val result = IosMediaSaver.saveImage(image.url, image.mimeType) ?: return@launch
                    accountViewModel.toastManager.toast(messages.textFor(result), result.fileName)
                }
            }
        }
    }
}
