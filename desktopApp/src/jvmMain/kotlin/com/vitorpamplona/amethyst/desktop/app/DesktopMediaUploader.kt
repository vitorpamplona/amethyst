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
package com.vitorpamplona.amethyst.desktop.app

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.vitorpamplona.amethyst.commons.notices.UserNoticeSink
import com.vitorpamplona.amethyst.commons.service.http.IRoleBasedHttpClientBuilder
import com.vitorpamplona.amethyst.commons.service.http.OkHttpPort
import com.vitorpamplona.amethyst.commons.service.upload.BlossomClient
import com.vitorpamplona.amethyst.commons.service.upload.MediaMetadata
import com.vitorpamplona.amethyst.commons.service.upload.video.FfmpegVideoCompressor
import com.vitorpamplona.amethyst.commons.service.upload.video.VideoCompressor
import com.vitorpamplona.amethyst.commons.service.uploads.JvmMediaUploader
import com.vitorpamplona.amethyst.commons.service.uploads.nip96.HttpPortNip96
import com.vitorpamplona.amethyst.commons.service.uploads.readJvmUploadMetadata
import com.vitorpamplona.amethyst.commons.ui.uploads.uploadFailureText
import java.awt.image.BufferedImage
import java.io.File
import org.jetbrains.skia.Image as SkiaImage

/**
 * The desktop's [JvmMediaUploader]: the JVM pipeline with Skia reading what ImageIO cannot, the
 * app's NIP-96 client and its translated failure text.
 */
fun desktopMediaUploader(
    clientFor: (serverBaseUrl: String) -> BlossomClient,
    httpClients: IRoleBasedHttpClientBuilder,
    notices: UserNoticeSink = UserNoticeSink {},
    videoCompressor: VideoCompressor = FfmpegVideoCompressor(),
) = JvmMediaUploader(
    clientFor = clientFor,
    httpClients = httpClients,
    nip96 = HttpPortNip96(OkHttpPort(httpClients::okHttpClientForUploads)),
    notices = notices,
    videoCompressor = videoCompressor,
    decodeImage = ::decodeImageWithSkia,
    failureText = ::uploadFailureText,
)

/** [readJvmUploadMetadata] with the desktop's decoders. */
internal suspend fun readDesktopUploadMetadata(
    file: File,
    displaySize: suspend (File) -> Pair<Int, Int>?,
): MediaMetadata = readJvmUploadMetadata(file, displaySize, ::decodeImageWithSkia)

/** Skia decodes what ImageIO cannot, WebP above all: the same decoder the previews draw with. */
internal fun decodeImageWithSkia(bytes: ByteArray): BufferedImage? = runCatching { SkiaImage.makeFromEncoded(bytes).use { it.toComposeImageBitmap().toAwtImage() } }.getOrNull()
