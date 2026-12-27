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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.quartz.nip68Picture.PictureMeta
import java.io.File

/** Uploads a profile's picture or banner as every other photo ([MediaUploads]) and describes it for the kind:0 (NIP-68). */
internal class ProfileImageUpload(
    private val ctx: Context,
    private val server: String?,
    private val keepMetadata: Boolean,
) {
    /** Uploads [file] as the profile's [field], and adds what was done to it to [report]. */
    suspend fun upload(
        file: File,
        field: String,
        report: MutableList<Map<String, Any?>>,
    ): PictureMeta {
        require(MediaUploads.mimeTypeOf(file).startsWith("image/")) { "not an image: $file" }
        val uploaded = MediaUploads.upload(ctx, file, MediaUploads.Options(server, mirror = false, keepMetadata = keepMetadata, quality = null, mimeType = null))
        val header = uploaded.header
        report += mapOf("field" to field, "url" to uploaded.url, "metadata" to uploaded.metadata.code)
        return PictureMeta(
            url = uploaded.url,
            mimeType = uploaded.mimeType,
            blurhash = header.blurHash?.blurhash,
            dimension = header.dim,
            hash = header.hash,
            size = header.size,
            thumbhash = header.thumbHash?.thumbhash,
        )
    }
}
