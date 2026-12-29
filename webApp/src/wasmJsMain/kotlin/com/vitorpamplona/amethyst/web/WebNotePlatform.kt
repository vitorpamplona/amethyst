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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.amethyst.commons.audio.BrowserVoiceRecorder
import com.vitorpamplona.amethyst.commons.audio.VoiceRecorder
import com.vitorpamplona.amethyst.commons.audio.canRecordVoice
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.failed_to_save_the_image
import com.vitorpamplona.amethyst.commons.richtext.MediaUrlImage
import com.vitorpamplona.amethyst.commons.service.http.MediaFileTypes
import com.vitorpamplona.amethyst.commons.service.http.decryptBlob
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.amethyst.commons.ui.note.platform.SkikoNotePlatform
import com.vitorpamplona.amethyst.commons.ui.platform.downloadFile
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.web.playback.WebTrimPreviewPlayer
import kotlinx.coroutines.launch

/** The web's note media: the shared [SkikoNotePlatform]. Voice messages are recorded by the browser. */
class WebNotePlatform(
    private val modules: WebAppModules,
) : SkikoNotePlatform() {
    override val canRecordAudio: Boolean get() = canRecordVoice()

    @Composable
    override fun rememberVoiceRecorder(): VoiceRecorder? = if (canRecordAudio) remember { BrowserVoiceRecorder() } else null

    @Composable
    override fun LoadCityName(
        geohashStr: String,
        onLoading: (@Composable () -> Unit)?,
        content: @Composable (String) -> Unit,
    ) = WebLoadCityName(geohashStr, onLoading, content)

    override val canPlayTrimPreview: Boolean get() = true

    @Composable
    override fun TrimPreviewPlayer(
        videoUri: String,
        startMs: Long,
        endMs: Long,
        durationMs: Long,
        onPositionMs: (Long) -> Unit,
        modifier: Modifier,
    ) = WebTrimPreviewPlayer(videoUri, startMs, endMs, onPositionMs, modifier)

    /** Saves the picture to the browser's downloads, which shows it to the user itself. */
    @Composable
    override fun rememberImageSave(accountViewModel: AccountViewModel): ((MediaUrlImage) -> Unit)? =
        remember(accountViewModel) {
            { image ->
                accountViewModel.viewModelScope.launch {
                    val keys = modules.keyCache.get(image.url)
                    val bytes = modules.downloadImageBytes(image.url)?.let { if (keys != null) keys.decryptBlob(it) else it }
                    val type = MediaFileTypes.resolve(keys?.mimeType ?: image.mimeType, bytes ?: ByteArray(0))
                    val name = MediaFileTypes.fileNameFor(image.url, type, fallbackBase = "image")
                    if (bytes != null) {
                        downloadFile(name, type ?: "application/octet-stream", bytes)
                    } else {
                        accountViewModel.toastManager.toast(loadStringRes(Res.string.failed_to_save_the_image), name)
                    }
                }
            }
        }
}
