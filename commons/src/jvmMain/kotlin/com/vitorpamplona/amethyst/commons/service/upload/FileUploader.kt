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

import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerName
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerType
import com.vitorpamplona.amethyst.commons.notices.UploadNotice
import com.vitorpamplona.amethyst.commons.service.http.HttpBody
import com.vitorpamplona.amethyst.commons.service.uploads.ServerUploader
import com.vitorpamplona.amethyst.commons.service.uploads.UploadAccount
import com.vitorpamplona.amethyst.commons.service.uploads.UploadBlob
import com.vitorpamplona.amethyst.commons.service.uploads.UploadFailedException
import com.vitorpamplona.amethyst.commons.service.uploads.serverResultOrThrow
import com.vitorpamplona.crypto.SymmetricCipher
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nipB7Blossom.BlossomServerUrl
import com.vitorpamplona.quartz.nipB7Blossom.BlossomUploadResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import com.vitorpamplona.amethyst.commons.service.uploads.UploadOrchestrator as UploadProgress

data class UploadResult(
    val blossom: BlossomUploadResult,
    val metadata: MediaMetadata,
    /** Where the upload went when it was not simply the chosen server taking these bytes. */
    val notices: List<UploadNotice> = emptyList(),
    /** The server that took it: the chosen one, or a fallback when that one refused. */
    val server: String? = null,
)

data class EncryptedUploadResult(
    val blossom: BlossomUploadResult,
    val metadata: MediaMetadata,
    val encryptedHash: String,
    val encryptedSize: Int,
    /** Where the upload went when it was not the chosen server. */
    val notices: List<UploadNotice> = emptyList(),
    /** The server that took it: the chosen one, or a fallback when that one refused. */
    val server: String? = null,
)

/**
 * A JVM file to Blossom servers through the shared [ServerUploader], for callers that hold a
 * [File] and a signer rather than an account: amy's verbs, tests, tools. The file is prepared as
 * [withPreparedMediaFile] says, then [ServerUploader] runs what every app runs: the fallback
 * servers in order with one token, the served file checked, a held or identical copy counted.
 * A failure throws [UploadFailedException].
 */
class FileUploader(
    private val blossomFor: (serverBaseUrl: String) -> BlossomClient,
    private val readMetadata: suspend (File) -> MediaMetadata = { MediaMetadataReader.compute(it) },
    servedAttempts: Int = 15,
    servedRetryMs: Long = 1000,
) {
    private val servers =
        ServerUploader(
            blossomFor = blossomFor,
            describeImage = { bytes, mime -> withContext(Dispatchers.IO) { MediaMetadataReader.compute(bytes, mime ?: UploadBlob.OCTET_STREAM).previewHashes() } },
            servedAttempts = servedAttempts,
            servedRetryMs = servedRetryMs,
        )

    suspend fun upload(
        file: File,
        alt: String?,
        serverBaseUrl: String,
        signer: NostrSigner,
        stripExif: Boolean = true,
        quality: ImageCompressionTarget? = null,
        preCompressed: File? = null,
        fallbackServerBaseUrls: List<String> = emptyList(),
        onProgress: ((bytesWritten: Long, totalBytes: Long) -> Unit)? = null,
    ): UploadResult =
        withPreparedMediaFile(file, stripExif, quality, readMetadata, preCompressed) { ready, metadata ->
            val blob = UploadBlob(HttpBody.file(ready, metadata.mimeType, onProgress), metadata.sha256, file.name, metadata.previewHashes())
            val result = send(blob, alt ?: "Uploading ${file.name}", serverBaseUrl, fallbackServerBaseUrls, signer)
            val header = result.fileHeader
            UploadResult(
                blossom = BlossomUploadResult(url = result.url, sha256 = result.uploadedHash, size = header.size.toLong(), type = header.mimeType),
                // An identical copy the server already held is what the link serves: describe it.
                metadata =
                    metadata.copy(
                        sha256 = header.hash,
                        size = header.size.toLong(),
                        mimeType = header.mimeType ?: metadata.mimeType,
                        width = header.dim?.width ?: metadata.width,
                        height = header.dim?.height ?: metadata.height,
                        blurhash = header.blurHash?.blurhash ?: metadata.blurhash,
                        thumbhash = header.thumbHash?.thumbhash ?: metadata.thumbhash,
                    ),
                notices = result.notices,
                server = serverOf(result.notices, serverBaseUrl, fallbackServerBaseUrls),
            )
        }

    /**
     * [file] encrypted with [cipher] (AES-GCM for NIP-17 DMs, ChaCha20-Poly1305 for MIP-04 media)
     * and sent as an opaque octet stream, or with its real type when [declareRealMimeType] (for
     * strict servers that refuse octet streams). The metadata describes the plaintext.
     */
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
    ): EncryptedUploadResult =
        withPreparedMediaFile(file, stripExif, quality, readMetadata) { ready, metadata ->
            val plain = withContext(Dispatchers.IO) { ready.readBytes() }
            val encrypted = cipher.encrypt(plain)
            val encryptedHash = sha256(encrypted).toHexKey()
            val type = if (declareRealMimeType) metadata.mimeType else UploadBlob.OCTET_STREAM
            val blob = UploadBlob(HttpBody.of(encrypted, type, onProgress), encryptedHash, null, metadata.previewHashes(), metadata.mimeType, metadata.sha256)
            val result = send(blob, "Encrypted upload", serverBaseUrl, fallbackServerBaseUrls, signer)
            EncryptedUploadResult(
                blossom = BlossomUploadResult(url = result.url, sha256 = result.uploadedHash, size = encrypted.size.toLong(), type = type),
                metadata = metadata,
                encryptedHash = encryptedHash,
                encryptedSize = encrypted.size,
                notices = result.notices,
                server = serverOf(result.notices, serverBaseUrl, fallbackServerBaseUrls),
            )
        }

    private suspend fun send(
        blob: UploadBlob,
        alt: String,
        serverBaseUrl: String,
        fallbacks: List<String>,
        signer: NostrSigner,
    ): UploadProgress.OrchestratorResult.ServerResult {
        val account =
            object : UploadAccount {
                override val signer = signer
                override val offeredServers = (listOf(serverBaseUrl) + fallbacks).map { ServerName(it, it, ServerType.Blossom) }
                override val mirrorServers = emptyList<String>()
                override val optimizeMedia = false
                override val mirrorUploads = false
                override val mirrorScope: CoroutineScope? = null
            }
        return servers.upload(UploadProgress(), blob, ServerName(serverBaseUrl, serverBaseUrl, ServerType.Blossom), account, alt).serverResultOrThrow()
    }

    /** The server that took it: the one a fallback notice names, else the chosen one. */
    private fun serverOf(
        notices: List<UploadNotice>,
        chosen: String,
        fallbacks: List<String>,
    ): String {
        val used = notices.filterIsInstance<UploadNotice.UploadedToAnotherServer>().firstOrNull()?.usedServer ?: return chosen
        return fallbacks.firstOrNull { BlossomServerUrl.domain(it) == used } ?: chosen
    }
}
