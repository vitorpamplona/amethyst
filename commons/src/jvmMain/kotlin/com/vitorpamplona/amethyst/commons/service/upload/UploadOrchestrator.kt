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
package com.vitorpamplona.amethyst.commons.service.upload

import com.vitorpamplona.crypto.SymmetricCipher
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import java.io.File

/**
 * Deprecated: use [FileUploader], which runs the shared [com.vitorpamplona.amethyst.commons.service.uploads.ServerUploader]
 * every app runs, and [withPreparedMediaFile]. This thin delegate keeps the old call shape for the
 * one caller left (amy's `dm send-file`) until it moves; it is not marked `@Deprecated` because
 * warnings fail the build and that caller would then not compile. Failures now throw
 * [UploadFailedException] instead of the client's own exceptions.
 */
class UploadOrchestrator(
    client: BlossomClient,
    readMetadata: suspend (File) -> MediaMetadata = { MediaMetadataReader.compute(it) },
    clientFor: (serverBaseUrl: String) -> BlossomClient = { client },
) {
    private val files = FileUploader(clientFor, readMetadata)

    suspend fun upload(
        file: File,
        alt: String?,
        serverBaseUrl: String,
        signer: NostrSigner,
        stripExif: Boolean = true,
        quality: ImageCompressionTarget? = null,
        bypassReencode: Boolean = false,
        preCompressed: File? = null,
        fallbackServerBaseUrls: List<String> = emptyList(),
        onProgress: ((bytesWritten: Long, totalBytes: Long) -> Unit)? = null,
    ): UploadResult = files.upload(file, alt, serverBaseUrl, signer, stripExif, if (bypassReencode) null else quality, preCompressed, fallbackServerBaseUrls, onProgress)

    suspend fun uploadEncrypted(
        file: File,
        cipher: SymmetricCipher,
        serverBaseUrl: String,
        signer: NostrSigner,
        stripExif: Boolean = false,
        quality: ImageCompressionTarget? = null,
        declareRealMimeType: Boolean = false,
        fallbackServerBaseUrls: List<String> = emptyList(),
        onProgress: ((bytesWritten: Long, totalBytes: Long) -> Unit)? = null,
    ): EncryptedUploadResult = files.uploadEncrypted(file, cipher, serverBaseUrl, signer, stripExif, quality, declareRealMimeType, fallbackServerBaseUrls, onProgress)

    companion object {
        /** Deprecated: [withPreparedMediaFile]. */
        suspend fun <T> withPreparedFile(
            file: File,
            stripExif: Boolean,
            quality: ImageCompressionTarget?,
            readMetadata: suspend (File) -> MediaMetadata = { MediaMetadataReader.compute(it) },
            block: suspend (prepared: File, metadata: MediaMetadata) -> T,
        ): T = withPreparedMediaFile(file, stripExif, quality, readMetadata, block = block)
    }
}
