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
package com.vitorpamplona.amethyst.commons.marmot

import com.vitorpamplona.amethyst.commons.model.marmot.devices.MarmotHistoryBlobs
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotEmojiMediaPort
import com.vitorpamplona.amethyst.commons.service.http.uploadHttpPort
import com.vitorpamplona.amethyst.commons.service.upload.BlossomAuth
import com.vitorpamplona.amethyst.commons.service.upload.BlossomClient
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.utils.Log
import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.coroutines.cancellation.CancellationException

/**
 * [MarmotHistoryBlobs] over Ktor, for the targets without OkHttp (iOS): the same rules as the JVM's
 * `BlossomHistoryBlobs`. A bundle goes up as `application/octet-stream` to BUD-02 `/upload` (never
 * `/media`, which would re-encode the ciphertext) on up to four of the account's servers, signed
 * first by a key used for that bundle alone and only by the account when no server takes that.
 */
class KtorMarmotHistoryBlobs(
    /** The servers to upload to, the account's own list (kind 10063), in its order. */
    private val servers: suspend () -> List<String>,
    private val signer: NostrSigner,
    /** The client for a request to this URL: the upload role's, so a Tor-routed server gets Tor. */
    private val clientFor: (url: String) -> HttpClient,
) : MarmotHistoryBlobs {
    private val blossom = BlossomClient(uploadHttpPort(clientFor))

    override suspend fun upload(ciphertext: ByteArray): List<String>? {
        val targets = servers().distinct().take(MAX_SERVERS)
        if (targets.isEmpty()) return null
        val hash = sha256(ciphertext).toHexKey()
        val oneTime = KeyPair().privKey?.let { uploadAll(targets, ciphertext, hash, NostrSignerInternal(KeyPair(privKey = it))) }
        return oneTime ?: uploadAll(targets, ciphertext, hash, signer)
    }

    private suspend fun uploadAll(
        targets: List<String>,
        ciphertext: ByteArray,
        hash: String,
        by: NostrSigner,
    ): List<String>? {
        val auth = BlossomAuth.createUploadAuth(hash, ciphertext.size.toLong(), "Uploading $hash", by)
        val held =
            coroutineScope {
                targets.map { server -> async { uploadTo(server, ciphertext, hash, auth) } }.awaitAll().filterNotNull()
            }
        return held.ifEmpty { null }
    }

    private suspend fun uploadTo(
        server: String,
        bytes: ByteArray,
        hash: String,
        auth: String,
    ): String? =
        try {
            val result = blossom.upload(bytes = bytes, contentType = OPAQUE, serverBaseUrl = server, authHeader = auth, onProgress = null)
            server.takeIf { result.url != null && (result.sha256 == null || result.sha256.equals(hash, ignoreCase = true)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "could not upload a Marmot blob to $server", e)
            null
        }

    override suspend fun fetch(
        url: String,
        maxBytes: Long,
    ): ByteArray? =
        try {
            readCapped(clientFor(url), url, maxBytes)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "could not fetch a Marmot blob from $url", e)
            null
        }

    companion object {
        private const val TAG = "KtorMarmotHistoryBlobs"
        private const val MAX_SERVERS = 4
    }
}

/**
 * [MarmotEmojiMediaPort] over Ktor, for the targets without OkHttp (iOS): the emoji picture comes
 * through the image role's client and its ciphertext goes up through the upload role's, as the
 * JVM's `MarmotEmojiMediaService` does.
 */
class KtorMarmotEmojiMediaService(
    /** The account's default file server, where the ciphertext goes; blank for none. */
    private val defaultServer: () -> String,
    private val uploadAuth: suspend (hash: String, size: Long) -> String,
    private val imageClientFor: (url: String) -> HttpClient,
    private val uploadClientFor: (url: String) -> HttpClient,
) : MarmotEmojiMediaPort {
    override suspend fun download(url: String): MarmotEmojiMediaPort.Image? =
        try {
            imageClientFor(url).prepareGet(url).execute { response ->
                if (!response.status.isSuccess()) return@execute null
                // Capped while reading: the URL comes from an emoji pack, and a host that serves an
                // endless body would otherwise fill the heap first.
                val bytes = readCapped(response.bodyAsChannel(), MAX_EMOJI_BYTES.toLong()) ?: return@execute null
                if (bytes.isEmpty()) null else MarmotEmojiMediaPort.Image(bytes, response.headers[HttpHeaders.ContentType])
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "could not download the emoji at $url", e)
            null
        }

    override suspend fun uploadCiphertext(ciphertext: ByteArray): String? {
        val server = defaultServer().ifBlank { return null }
        val hash = sha256(ciphertext).toHexKey()
        val auth = uploadAuth(hash, ciphertext.size.toLong())
        return BlossomClient(uploadHttpPort(uploadClientFor))
            .upload(bytes = ciphertext, contentType = OPAQUE, serverBaseUrl = server, authHeader = auth, onProgress = null)
            .url
    }

    companion object {
        private const val TAG = "KtorMarmotEmojiMedia"

        /** Custom emoji are icons; anything bigger than this is not worth re-uploading per message. */
        private const val MAX_EMOJI_BYTES = 2 * 1024 * 1024
    }
}

private const val OPAQUE = "application/octet-stream"

/** The body at [url], at most [maxBytes] of it; null for an unsuccessful answer or a longer body. */
private suspend fun readCapped(
    client: HttpClient,
    url: String,
    maxBytes: Long,
): ByteArray? =
    client.prepareGet(url).execute { response ->
        if (!response.status.isSuccess()) null else readCapped(response.bodyAsChannel(), maxBytes)
    }

private suspend fun readCapped(
    channel: ByteReadChannel,
    maxBytes: Long,
): ByteArray? {
    val out = ArrayList<ByteArray>()
    var total = 0L
    val buffer = ByteArray(CHUNK)
    while (true) {
        val read = channel.readAvailable(buffer, 0, buffer.size)
        if (read == -1) break
        if (read == 0) continue
        total += read
        if (total > maxBytes) return null
        out += buffer.copyOf(read)
    }
    val result = ByteArray(total.toInt())
    var at = 0
    out.forEach { part ->
        part.copyInto(result, at)
        at += part.size
    }
    return result
}

private const val CHUNK = 64 * 1024
