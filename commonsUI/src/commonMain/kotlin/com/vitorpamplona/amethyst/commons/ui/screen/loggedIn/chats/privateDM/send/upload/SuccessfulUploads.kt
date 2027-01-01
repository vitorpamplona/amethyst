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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.privateDM.send.upload

import androidx.compose.runtime.Stable
import com.vitorpamplona.amethyst.commons.service.image.BlurhashWrapper
import com.vitorpamplona.amethyst.commons.service.image.ThumbhashWrapper
import com.vitorpamplona.amethyst.commons.service.upload.FileHeader
import com.vitorpamplona.amethyst.commons.service.uploads.UploadOrchestrator
import com.vitorpamplona.crypto.aes.AESGCM
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag
import com.vitorpamplona.quartz.nip92IMeta.imetaTagBuilder
import com.vitorpamplona.quartz.nip94FileMetadata.alt
import com.vitorpamplona.quartz.nip94FileMetadata.blurhash
import com.vitorpamplona.quartz.nip94FileMetadata.dims
import com.vitorpamplona.quartz.nip94FileMetadata.hash
import com.vitorpamplona.quartz.nip94FileMetadata.magnet
import com.vitorpamplona.quartz.nip94FileMetadata.mimeType
import com.vitorpamplona.quartz.nip94FileMetadata.originalHash
import com.vitorpamplona.quartz.nip94FileMetadata.sensitiveContent
import com.vitorpamplona.quartz.nip94FileMetadata.size
import com.vitorpamplona.quartz.nip94FileMetadata.tags.DimensionTag
import com.vitorpamplona.quartz.nip94FileMetadata.thumbhash
import com.vitorpamplona.quartz.utils.Hex

@Stable
class SuccessfulUploads(
    val result: UploadOrchestrator.OrchestratorResult.ServerResult,
    val caption: String?,
    val contentWarningReason: String?,
    val cipher: AESGCM?,
)

private const val HELD_FILE_PROPERTY = "amethyst-nip17-held-file"
private const val ENCRYPTION_ALGORITHM_PROPERTY = "encryption-algorithm"
private const val DECRYPTION_KEY_PROPERTY = "decryption-key"
private const val DECRYPTION_NONCE_PROPERTY = "decryption-nonce"
private const val UPLOADED_HASH_PROPERTY = "uploaded-hash"

/**
 * The private NIP-37 representation of a file already uploaded but not yet sent. A real send still
 * uses [ChatFileSender]'s usual kind 15 (encrypted) or kind 14 (plain) events; this imeta never
 * replaces those recipient-facing events. The marker distinguishes held files from linked images.
 */
fun SuccessfulUploads.toDraftIMeta(): IMetaTag =
    imetaTagBuilder(result.url) {
        add(HELD_FILE_PROPERTY, "true")
        hash(result.fileHeader.hash)
        size(result.fileHeader.size)
        (result.mimeTypeBeforeEncryption ?: result.fileHeader.mimeType)?.let { mimeType(it) }
        result.fileHeader.dim
            ?.takeIf { it.hasSize() }
            ?.let { dims(it) }
        result.fileHeader.blurHash?.let { blurhash(it.blurhash) }
        result.fileHeader.thumbHash?.let { thumbhash(it.thumbhash) }
        result.magnet?.let { magnet(it) }
        result.hashBeforeEncryption?.let { originalHash(it) }
        result.uploadedHash?.let { add(UPLOADED_HASH_PROPERTY, it) }
        caption?.let { alt(it) }
        contentWarningReason?.let { sensitiveContent(it) }
        cipher?.let {
            add(ENCRYPTION_ALGORITHM_PROPERTY, it.name())
            add(DECRYPTION_KEY_PROPERTY, it.keyBytes.toHexKey())
            add(DECRYPTION_NONCE_PROPERTY, it.nonce.toHexKey())
        }
    }

/** Rebuilds the held upload, including the key material needed for a manual encrypted-file resend. */
fun IMetaTag.toHeldUploadOrNull(): SuccessfulUploads? {
    if (properties[HELD_FILE_PROPERTY]?.singleOrNull() != "true") return null

    fun property(name: String) = properties[name]?.singleOrNull()

    val hash = property("x") ?: return null
    val size = property("size")?.toIntOrNull() ?: return null
    val key = property(DECRYPTION_KEY_PROPERTY)
    val nonce = property(DECRYPTION_NONCE_PROPERTY)
    if ((key == null) != (nonce == null)) return null

    val cipher =
        if (key != null && nonce != null) {
            runCatching { AESGCM(Hex.decode(key), Hex.decode(nonce)) }.getOrNull()?.also {
                if (property(ENCRYPTION_ALGORITHM_PROPERTY) != it.name()) return null
            }
        } else {
            null
        }

    val mimeType = property("m")
    return SuccessfulUploads(
        result =
            UploadOrchestrator.OrchestratorResult.ServerResult(
                fileHeader =
                    FileHeader(
                        mimeType = mimeType,
                        hash = hash,
                        size = size,
                        dim = property("dim")?.let(DimensionTag::parse),
                        blurHash = property("blurhash")?.let(::BlurhashWrapper),
                        thumbHash = property("thumbhash")?.let(::ThumbhashWrapper),
                    ),
                url = url,
                magnet = property("magnet"),
                uploadedHash = property(UPLOADED_HASH_PROPERTY),
                mimeTypeBeforeEncryption = mimeType,
                hashBeforeEncryption = property("ox"),
            ),
        caption = property("alt"),
        contentWarningReason = property("content-warning"),
        cipher = cipher,
    )
}
