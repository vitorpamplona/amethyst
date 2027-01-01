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
package com.vitorpamplona.amethyst.commons.model.marmot.devices

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.service.http.IRoleBasedHttpClientBuilder
import com.vitorpamplona.amethyst.commons.service.upload.BlossomAuth
import com.vitorpamplona.amethyst.commons.service.upload.BlossomClient
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.marmot.features.ratchetTreeReference.RatchetTreeBlobs
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

actual fun marmotHistoryBlobsOf(
    account: Account,
    httpClients: IRoleBasedHttpClientBuilder,
): MarmotHistoryBlobs? = BlossomHistoryBlobs({ account.blossomServers.flow.value }, account.signer) { url -> httpClients.okHttpClientForUploads(url) }

/**
 * [MarmotHistoryBlobs] and [RatchetTreeBlobs] over Blossom: the upload follows the rules of every
 * Marmot attachment (`application/octet-stream`, no alt text beyond the hash, BUD-02 `/upload`, never
 * `/media`, which would re-encode the ciphertext), and a fetch reads no more than it is allowed to.
 */
class BlossomHistoryBlobs(
    /** The servers to upload to, the account's own list (kind 10063), in its order. */
    private val servers: suspend () -> List<String>,
    /** The account's signer, for a history upload no server takes from a one-time key. */
    private val signer: NostrSigner,
    private val clientFor: (url: String) -> OkHttpClient,
) : MarmotHistoryBlobs,
    RatchetTreeBlobs {
    /**
     * A history bundle, authorized first by a fresh key for this bundle alone, as MDK does since
     * #4493: the host cannot tie the upload to the account or to the other bundles of the same
     * history, and an account on a remote or external signer is not asked to sign in the background
     * for it. Nothing deletes a history blob (`account-sync.md`, "Blobs are not deleted"), so
     * the key is not kept. Only when no server takes it (one that admits listed keys only) does the
     * account sign, so such a server still carries the history.
     */
    override suspend fun upload(ciphertext: ByteArray): List<String>? {
        val targets = servers().distinct().take(MAX_SERVERS)
        if (targets.isEmpty()) return null
        val hash = sha256(ciphertext).toHexKey()
        val oneTime = KeyPair().privKey?.let { uploadAll(targets, ciphertext, hash, keySigner(it)) }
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
                targets
                    .map { server ->
                        async { uploadTo(server, ciphertext, hash, auth) }
                    }.awaitAll()
                    .filterNotNull()
            }
        return held.ifEmpty { null }
    }

    /** A backup blob, to the first of the account's servers that takes it, authorized by the account. */
    override suspend fun uploadAsAccount(bytes: ByteArray): String? = uploadAsAccount(bytes) { }

    /** [uploadAsAccount], naming each server to [before] ahead of its PUT. */
    override suspend fun uploadAsAccount(
        bytes: ByteArray,
        before: suspend (server: String) -> Unit,
    ): String? {
        val targets = servers().map { it.trimEnd('/') }.distinct()
        // No server: nothing to authorize, so a remote or external signer is not asked to sign.
        if (targets.isEmpty()) return null
        val hash = sha256(bytes).toHexKey()
        val auth = BlossomAuth.createUploadAuth(hash, bytes.size.toLong(), "Uploading $hash", signer)
        for (server in targets) {
            before(server)
            uploadTo(server, bytes, hash, auth)?.let { return it }
        }
        return null
    }

    override suspend fun deleteAsAccount(
        server: String,
        sha256: String,
    ): Boolean =
        try {
            val root = server.trimEnd('/')
            val auth = BlossomAuth.createDeleteAuth(sha256, "Deleting $sha256", signer, listOf(root))
            BlossomClient(clientFor(root)).delete(sha256, root, auth, "")
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "could not delete a backup blob from $server", e)
            false
        }

    /** [upload] with a fresh key nobody keeps: such a blob is left to expire on its host. */
    override suspend fun upload(
        blob: ByteArray,
        preferredServers: List<String>,
    ): List<String> = upload(blob, preferredServers, KeyPair().privKey ?: return emptyList())

    /**
     * A ratchet tree blob (`features/ratchet-tree-reference.md`, "Upload"): tried at
     * [preferredServers] (the group's default blob endpoints) in order, then at the account's own
     * servers, until two hold it. Its authorization is signed by [authKey], the blob's own key used for
     * nothing else and never the account's, so the host cannot tell who invited whom; the caller keeps it
     * to upload the blob again and to delete it after its 30 days.
     */
    override suspend fun upload(
        blob: ByteArray,
        preferredServers: List<String>,
        authKey: ByteArray,
    ): List<String> {
        val targets = (preferredServers + servers()).map { it.trimEnd('/') }.distinct()
        if (targets.isEmpty()) return emptyList()
        val hash = sha256(blob).toHexKey()
        val auth = BlossomAuth.createUploadAuth(hash, blob.size.toLong(), "Uploading $hash", keySigner(authKey))
        val held = mutableListOf<String>()
        for (server in targets) {
            if (held.size >= TREE_SERVERS) break
            uploadTo(server, blob, hash, auth)?.let { held += it }
        }
        return held
    }

    override suspend fun reupload(
        serverRoot: String,
        blob: ByteArray,
        authKey: ByteArray,
    ): Boolean {
        val hash = sha256(blob).toHexKey()
        val auth = BlossomAuth.createUploadAuth(hash, blob.size.toLong(), "Uploading $hash", keySigner(authKey))
        return uploadTo(serverRoot.trimEnd('/'), blob, hash, auth) != null
    }

    override suspend fun delete(
        serverRoot: String,
        blobSha256: String,
        authKey: ByteArray,
    ): Boolean =
        try {
            val server = serverRoot.trimEnd('/')
            val auth = BlossomAuth.createDeleteAuth(blobSha256, "Deleting $blobSha256", keySigner(authKey), listOf(server))
            BlossomClient(clientFor(server)).delete(blobSha256, server, auth, "")
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "could not delete a Marmot blob from $serverRoot", e)
            false
        }

    override suspend fun holds(
        serverRoot: String,
        blobSha256: String,
    ): Boolean? =
        try {
            val url = serverRoot.trimEnd('/') + "/" + blobSha256
            val request =
                Request
                    .Builder()
                    .url(url)
                    .head()
                    .build()
            withContext(Dispatchers.IO) {
                clientFor(url).newCall(request).execute().use { response ->
                    when {
                        response.isSuccessful -> true
                        response.code == 404 -> false
                        else -> null
                    }
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "could not check a Marmot blob at $serverRoot", e)
            null
        }

    private fun keySigner(authKey: ByteArray) = NostrSignerInternal(KeyPair(privKey = authKey))

    private suspend fun uploadTo(
        server: String,
        bytes: ByteArray,
        hash: String,
        auth: String,
    ): String? =
        try {
            val result = withContext(Dispatchers.IO) { BlossomClient(clientFor(server)).upload(bytes = bytes, contentType = OPAQUE, serverBaseUrl = server, authHeader = auth) }
            server.takeIf { result.url != null && (result.sha256 == null || result.sha256.equals(hash, ignoreCase = true)) }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "could not upload a Marmot blob to $server", e)
            null
        }

    /**
     * The blob at [url], at most [maxBytes] of it. Cancellable to the socket: cancelling the caller
     * cancels the HTTP call, whether it is still connecting or already reading the body.
     */
    override suspend fun fetch(
        url: String,
        maxBytes: Long,
    ): ByteArray? =
        try {
            val request =
                Request
                    .Builder()
                    .url(url)
                    .get()
                    .build()
            clientFor(url).newCall(request).readCapped(maxBytes)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "could not fetch a Marmot blob from $url", e)
            null
        }

    /**
     * Runs the call on OkHttp's dispatcher and reads its body there, at most [maxBytes]; null for an
     * unsuccessful answer or a longer body. A cancelled coroutine cancels the call, which also ends
     * a read in progress.
     */
    private suspend fun Call.readCapped(maxBytes: Long): ByteArray? =
        suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { cancel() }
            enqueue(
                object : Callback {
                    override fun onFailure(
                        call: Call,
                        e: IOException,
                    ) {
                        if (continuation.isActive) continuation.resumeWithException(e)
                    }

                    override fun onResponse(
                        call: Call,
                        response: Response,
                    ) {
                        val bytes =
                            try {
                                response.use { readCapped(it, maxBytes) }
                            } catch (e: IOException) {
                                if (continuation.isActive) continuation.resumeWithException(e)
                                return
                            }
                        if (continuation.isActive) continuation.resume(bytes)
                    }
                },
            )
        }

    private fun readCapped(
        response: Response,
        maxBytes: Long,
    ): ByteArray? {
        if (!response.isSuccessful) return null
        val body = response.body
        if (body.contentLength() > maxBytes) return null
        // Capped while reading: a server that streams forever does not fill the heap.
        val source = body.source()
        if (source.request(maxBytes + 1)) return null
        return source.buffer.readByteArray()
    }

    companion object {
        private const val TAG = "BlossomHistoryBlobs"
        private const val OPAQUE = "application/octet-stream"

        /** A history delivery names one to four servers. */
        const val MAX_SERVERS = 4

        /** A ratchet tree blob is stored at one or two endpoints. */
        const val TREE_SERVERS = 2
    }
}
