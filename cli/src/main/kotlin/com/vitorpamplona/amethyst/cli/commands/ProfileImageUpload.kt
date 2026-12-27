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

import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerName
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerType
import com.vitorpamplona.amethyst.commons.service.http.HttpBody
import com.vitorpamplona.amethyst.commons.service.upload.file
import com.vitorpamplona.amethyst.commons.service.uploads.ServerUploader
import com.vitorpamplona.amethyst.commons.service.uploads.UploadAccount
import com.vitorpamplona.amethyst.commons.service.uploads.UploadBlob
import com.vitorpamplona.amethyst.commons.service.uploads.UploadOrchestrator
import com.vitorpamplona.amethyst.commons.service.uploads.UploadingState
import com.vitorpamplona.crypto.sha2.sha256StreamWithCount
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip68Picture.PictureMeta
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files

/** Uploads a profile's picture or banner with the app's uploader and describes it for the kind:0 (NIP-68). */
internal class ProfileImageUpload(
    private val ctx: Context,
    private val server: String?,
) {
    suspend fun upload(file: File): PictureMeta {
        val mime = runCatching { Files.probeContentType(file.toPath()) }.getOrNull()
        require(mime != null && mime.startsWith("image/")) { "not an image: $file" }
        val listed = ctx.accountBlossomServers()
        val chosen = server ?: listed.firstOrNull() ?: throw CliFailure("no_servers", "no --server given and no Blossom server in your kind:10063 list")
        val account =
            object : UploadAccount {
                override val signer = ctx.signer
                override val offeredServers = listed.map { ServerName(it, it, ServerType.Blossom) }
                override val mirrorServers = listed
                override val optimizeMedia = false
                override val mirrorUploads = false
                override val mirrorScope: CoroutineScope? = null
            }
        val hash = withContext(Dispatchers.IO) { file.inputStream().use { sha256StreamWithCount(it).first.toHexKey() } }
        val state =
            ServerUploader(blossomFor = { ctx.blossom }).upload(
                progress = UploadOrchestrator(),
                blob = UploadBlob(HttpBody.file(file, mime), hash, file.name),
                server = ServerName(chosen, chosen, ServerType.Blossom),
                account = account,
                alt = file.name,
            )
        return when (state) {
            is UploadingState.Finished -> {
                val result = state.result as UploadOrchestrator.OrchestratorResult.ServerResult
                val header = result.fileHeader
                PictureMeta(
                    url = result.url,
                    mimeType = header.mimeType ?: mime,
                    blurhash = header.blurHash?.blurhash,
                    dimension = header.dim,
                    hash = header.hash,
                    size = header.size,
                    thumbhash = header.thumbHash?.thumbhash,
                )
            }

            is UploadingState.Error -> {
                throw CliFailure("upload_failed", "$chosen did not take $file (${state.error}): ${state.params.joinToString()}")
            }
        }
    }
}
