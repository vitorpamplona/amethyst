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
package com.vitorpamplona.amethyst.service.uploads.hls

import com.vitorpamplona.amethyst.Amethyst
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerName
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerType
import com.vitorpamplona.amethyst.commons.service.http.HttpBody
import com.vitorpamplona.amethyst.commons.service.http.OkHttpPort
import com.vitorpamplona.amethyst.commons.service.upload.BlossomClient
import com.vitorpamplona.amethyst.commons.service.upload.file
import com.vitorpamplona.amethyst.commons.service.uploads.MediaUploadResult
import com.vitorpamplona.amethyst.commons.service.uploads.ServerUploader
import com.vitorpamplona.amethyst.commons.service.uploads.UploadAccount
import com.vitorpamplona.amethyst.commons.service.uploads.UploadBlob
import com.vitorpamplona.amethyst.commons.service.uploads.UploadOrchestrator
import com.vitorpamplona.amethyst.commons.service.uploads.nip96.HttpPortNip96
import com.vitorpamplona.amethyst.commons.service.uploads.serverResultOrThrow
import com.vitorpamplona.crypto.sha2.sha256StreamWithCount
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Turns a user-chosen [ServerName] into an [HlsBlobUploader]: each playlist and rendition goes
 * through the shared [ServerUploader], Blossom or NIP-96 alike, as every other upload does, so it
 * gets the same served-file check and typed errors. Keeps the pipeline free of direct
 * Amethyst/account wiring so it stays unit-testable.
 *
 * Every file of one video goes to the chosen server only: no fallback (the playlists must sit with
 * their renditions), no mirror and no `/media` (the server must keep the bytes as sent).
 *
 * HLS uploads get a dedicated OkHttp client derived from the shared upload client: write and
 * read timeouts are disabled so a slow rendition trickling through at a few hundred KB/s is
 * not killed mid-stream, and server-side hashing/scanning that blocks the response for minutes
 * does not fire the read timeout while the request is still in flight. A generous per-call
 * timeout remains in place as a hard cap so a silently dead connection eventually errors out.
 */
object HlsBlobUploaderFactory {
    private const val CALL_TIMEOUT_MINUTES = 15L

    private fun okHttpClientForHlsUploads(serverBaseUrl: String): OkHttpClient =
        Amethyst.instance.roleBasedHttpClientBuilder
            .okHttpClientForUploads(serverBaseUrl)
            .newBuilder()
            .writeTimeout(0, TimeUnit.MILLISECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .callTimeout(CALL_TIMEOUT_MINUTES, TimeUnit.MINUTES)
            .build()

    private val servers by lazy {
        val port = OkHttpPort(::okHttpClientForHlsUploads)
        ServerUploader(blossomFor = { BlossomClient(port) }, nip96 = HttpPortNip96(port))
    }

    fun create(
        server: ServerName,
        account: Account,
    ): HlsBlobUploader {
        require(server.type != ServerType.BuzzWorkspace) { "HLS publishing does not target a Buzz workspace's media server" }
        val target =
            object : UploadAccount {
                override val signer = account.signer
                override val offeredServers = listOf(server)
                override val mirrorServers = emptyList<String>()
                override val optimizeMedia = false
                override val mirrorUploads = false
                override val mirrorScope: CoroutineScope? = null
            }
        return HlsBlobUploader { file, contentType, onProgress ->
            val hash = withContext(Dispatchers.IO) { file.inputStream().use { sha256StreamWithCount(it).first.toHexKey() } }
            val blob = UploadBlob(HttpBody.file(file, contentType, onProgress), hash, file.name)
            val result = servers.upload(UploadOrchestrator(), blob, server, target).serverResultOrThrow()
            MediaUploadResult(
                url = result.url,
                sha256 = result.uploadedHash ?: result.fileHeader.hash,
                size = result.fileHeader.size.toLong(),
                type = result.fileHeader.mimeType ?: contentType,
                magnet = result.magnet,
            )
        }
    }
}
