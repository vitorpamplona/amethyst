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
package com.vitorpamplona.amethyst.commons.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import com.vitorpamplona.amethyst.commons.service.uploads.MediaUri
import com.vitorpamplona.amethyst.commons.service.uploads.mediaUriOfFile
import com.vitorpamplona.amethyst.commons.ui.platform.ShareOutcome
import com.vitorpamplona.amethyst.commons.ui.platform.canCopyImage
import com.vitorpamplona.amethyst.commons.ui.platform.canShareFile
import com.vitorpamplona.amethyst.commons.ui.platform.copyPng
import com.vitorpamplona.amethyst.commons.ui.platform.shareFile
import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import com.vitorpamplona.amethyst.commons.util.platformTempDirectory
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.time.Clock

private const val PNG = "image/png"

/** The browser's share sheet where it takes a picture, the clipboard otherwise. */
private object BrowserImageSharer : ImageSharer {
    override val opensShareSheet by lazy { canShareFile("note.png", PNG) }

    override val canShare get() = opensShareSheet || canCopyImage()

    override suspend fun writePng(image: ImageBitmap): MediaUri {
        val path = platformTempDirectory / fileName()
        platformFileSystem.write(path) { write(image.encodePng()) }
        return mediaUriOfFile(path)
    }

    override suspend fun share(
        image: ImageBitmap,
        chooserTitle: String,
    ): Boolean {
        val png = image.encodePng()
        if (!opensShareSheet) return canCopyImage() && copyPng(png)
        val outcome =
            suspendCancellableCoroutine { continuation ->
                shareFile(fileName(), PNG, png) { if (continuation.isActive) continuation.resume(it) }
            }
        // Closing the sheet is the user's choice, not a refusal.
        return outcome != ShareOutcome.FAILED
    }

    private fun fileName() = "amethyst_share_${Clock.System.now().toEpochMilliseconds()}.png"
}

@Composable
actual fun rememberImageSharer(): ImageSharer = BrowserImageSharer
