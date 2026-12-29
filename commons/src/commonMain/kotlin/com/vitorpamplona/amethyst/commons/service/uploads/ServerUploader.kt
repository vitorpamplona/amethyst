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
package com.vitorpamplona.amethyst.commons.service.uploads

import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerName
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerType
import com.vitorpamplona.amethyst.commons.model.mediaServers.blossomUploadOrder
import com.vitorpamplona.amethyst.commons.notices.UploadNotice
import com.vitorpamplona.amethyst.commons.service.http.HttpBody
import com.vitorpamplona.amethyst.commons.service.http.Nip98Auth
import com.vitorpamplona.amethyst.commons.service.upload.BlossomAuth
import com.vitorpamplona.amethyst.commons.service.upload.BlossomClient
import com.vitorpamplona.amethyst.commons.service.upload.BlossomIdenticalMediaException
import com.vitorpamplona.amethyst.commons.service.upload.BlossomPaymentException
import com.vitorpamplona.amethyst.commons.service.upload.FileHeader
import com.vitorpamplona.amethyst.commons.service.upload.ServedBlob
import com.vitorpamplona.amethyst.commons.service.upload.ServedHead
import com.vitorpamplona.amethyst.commons.service.upload.blossom.BlossomUploadMirror
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.buzz.media.BuzzMediaSanitizer
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nipB7Blossom.BlossomAuthorizationEvent
import com.vitorpamplona.quartz.nipB7Blossom.BlossomServerUrl
import com.vitorpamplona.quartz.nipB7Blossom.BlossomUploadResult
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okio.buffer
import okio.use
import kotlin.coroutines.cancellation.CancellationException

/**
 * The one upload orchestration of Android, iOS, desktop and amy: it takes a file the platform
 * already compressed, stripped and (for a DM) encrypted ([UploadBlob]) to the chosen server and
 * reports into [UploadOrchestrator]. Platforms keep only their codecs and file I/O.
 *
 * - **Blossom**: BUD-02 `PUT /upload` (BUD-05 `PUT /media` when the user asked servers to optimize,
 *   never for an encrypted blob or a forced signer), naming the hash up front (`X-SHA-256`). When
 *   the chosen server refuses, the rest of the picker's servers are tried in order
 *   ([blossomUploadOrder]) with the same blob and the same signed token; a signer that refused or
 *   is read-only stops there. A server that already holds the blob counts as taking it
 *   ([BlossomClient.uploadOrHeld]); one that names a perceptually identical copy
 *   ([BlossomIdenticalMediaException]) is linked to that copy once it hashes to its name and has
 *   this picture's dimensions.
 * - **Served check**: a server that stored exactly the bytes sent is asked with a `HEAD` (its size
 *   must match); otherwise, or without `HEAD`, what it serves is downloaded, hashed and must match
 *   its descriptor. A changed picture (`/media`) is described again from what is served. A server
 *   that wants a login to read (401, 403) fails this check, since nobody else could load the file,
 *   unless the caller takes private reads ([onPrivateRead]).
 * - **Mirror** (BUD-04): when the user asked for it, the account's other servers pull the blob
 *   after the upload is done, on [UploadAccount.mirrorScope], so it never delays or fails the post.
 * - **Buzz workspace**: no fallback, no mirror, no `/media`; the blob is cleaned of the metadata
 *   the workspace refuses, and the token names the workspace and expires within a minute.
 * - **NIP-96**: through [nip96], one server, the served file hashed for the `imeta`; with
 *   [verifyNip96Served] off (HLS, whose renditions can run to hundreds of MB) the server's
 *   descriptor is taken as it is, as the HLS publisher always did.
 *
 * [blossomFor] gives the client for a server, so a fallback keeps its own route (Tor or not).
 * [describeImage] reads a served picture with the platform's decoders. [failureText] words a
 * failure for the user (commonsUI's `uploadFailureText`, in their language).
 *
 * Two options are off for the apps, which post the link they get, and on for amy, whose user asked for
 * that server: [onPrivateRead] takes a server whose reads need a login, and is told the status its
 * anonymous read got; [contentDigest] also names the hash as `Content-Digest` ([BlossomClient.upload]).
 */
class ServerUploader(
    private val blossomFor: (serverBaseUrl: String) -> BlossomClient,
    private val nip96: Nip96Port? = null,
    private val describeImage: suspend (bytes: ByteArray, mimeType: String?) -> PreviewHashes? = { _, _ -> null },
    private val failureText: suspend (Exception) -> String = ::defaultFailureText,
    private val servedAttempts: Int = 15,
    private val servedRetryMs: Long = 1000,
    private val verifyNip96Served: Boolean = true,
    private val contentDigest: Boolean = false,
    private val onPrivateRead: ((status: Int) -> Unit)? = null,
) {
    /**
     * Sends [blob] to [server] for [account] and returns how it ended, also shown in [progress].
     * [forcedSigner] signs instead of the account's (a NIP-46 draft): it takes the plain `/upload`
     * and no mirror. [onMirror] hears the mirror's outcome when it runs inline (amy).
     */
    suspend fun upload(
        progress: UploadOrchestrator,
        blob: UploadBlob,
        server: ServerName,
        account: UploadAccount,
        alt: String? = null,
        contentWarningReason: String? = null,
        forcedSigner: NostrSigner? = null,
        onMirror: (List<BlossomUploadMirror.MirrorOutcome>) -> Unit = {},
    ): UploadingState.UploadingFinalState {
        val job = Job(progress, account, alt, forcedSigner, onMirror)
        val state =
            when (server.type) {
                ServerType.NIP96 -> job.nip96(blob, server.baseUrl, contentWarningReason)

                // Private to the workspace: never retried on, or mirrored to, a public server.
                ServerType.BuzzWorkspace -> job.blossom(sanitizeForBuzzWorkspace(blob), server.baseUrl, SharedToken(), buzzWorkspace = true)

                ServerType.Blossom -> job.withFallback(server) { baseUrl, shared -> job.blossom(blob, baseUrl, shared, buzzWorkspace = false) }
            }
        progress.updateState(if (state is UploadingState.Finished) 1.0 else 0.0, state)
        return state
    }

    /**
     * What every server tried for one blob shares: the upload token, signed at most once. A signer
     * that returned nothing is asked again on the next server; a signer failure is kept, and stops
     * the fallback instead of prompting again per server.
     */
    private class SharedToken {
        private var outcome: Result<String>? = null

        var signerFailed = false
            private set

        suspend fun get(sign: suspend () -> BlossomAuthorizationEvent): String {
            outcome?.let { return it.getOrThrow() }
            return try {
                sign().toAuthorizationHeader().also { outcome = Result.success(it) }
            } catch (e: SignerExceptions) {
                signerFailed = true
                outcome = Result.failure(e)
                throw e
            }
        }
    }

    private inner class Job(
        val progress: UploadOrchestrator,
        val account: UploadAccount,
        val alt: String?,
        val forcedSigner: NostrSigner?,
        val onMirror: (List<BlossomUploadMirror.MirrorOutcome>) -> Unit,
    ) {
        val signer: NostrSigner get() = forcedSigner ?: account.signer

        /**
         * Tries [selected], then the rest of the servers the picker offered, until one stores the
         * blob. Attempts don't publish their errors; when every server fails, the error shown is the
         * selected server's, the one the user chose and will recognize.
         */
        suspend fun withFallback(
            selected: ServerName,
            attempt: suspend (serverBaseUrl: String, shared: SharedToken) -> UploadingState.UploadingFinalState,
        ): UploadingState.UploadingFinalState {
            val shared = SharedToken()
            var firstError: UploadingState.Error? = null
            for (server in blossomUploadOrder(selected, account.offeredServers)) {
                when (val result = attempt(server.baseUrl, shared)) {
                    is UploadingState.Finished -> {
                        val refused = firstError ?: return result
                        val accepted = result.result as? UploadOrchestrator.OrchestratorResult.ServerResult ?: return result
                        // Not the server the user picked: say where it went, and why.
                        val notice =
                            UploadNotice.UploadedToAnotherServer(
                                chosenServer = BlossomServerUrl.domain(selected.baseUrl),
                                usedServer = BlossomServerUrl.domain(server.baseUrl),
                                reason = refused.params.firstOrNull(),
                            )
                        return UploadingState.Finished(accepted.withNotice(notice))
                    }

                    is UploadingState.Error -> {
                        if (firstError == null) firstError = result
                        if (shared.signerFailed) return result
                        Log.w(TAG) { "Upload to ${server.baseUrl} failed (${result.params.firstOrNull()}), trying the next server" }
                    }
                }
            }
            return firstError ?: UploadingState.Error(UploadError.FAILED_TO_UPLOAD_MEDIA, arrayOf(selected.baseUrl))
        }

        suspend fun blossom(
            blob: UploadBlob,
            serverBaseUrl: String,
            shared: SharedToken,
            buzzWorkspace: Boolean,
        ): UploadingState.UploadingFinalState {
            progress.updateState(UPLOAD_START, UploadingState.Uploading)
            // BUD-05 only for the account's own plain uploads to a public server: a re-encode would
            // ruin a ciphertext, a forced signer (a NIP-46 draft) keeps the bit-exact /upload, and a
            // workspace checks the imeta `x` against the blob it stored.
            val useMedia = !buzzWorkspace && forcedSigner == null && !blob.encrypted && account.optimizeMedia
            return try {
                val authAlt = "Uploading " + (alt?.ifBlank { null } ?: blob.fileName ?: blob.hash)
                val token =
                    shared.get {
                        when {
                            // Buzz's strict mode demands exactly one `server` tag naming the workspace
                            // and a token that expires within 60s of signing.
                            buzzWorkspace -> {
                                val now = TimeUtils.now()
                                BlossomAuthorizationEvent.createUploadAuth(blob.hash, blob.size, authAlt, signer, listOf(serverBaseUrl), now, now + BUZZ_UPLOAD_TOKEN_SECS)
                            }

                            // Upload tokens are not server-scoped: some servers reject an upload whose
                            // auth carries a `server` tag, and one token serves every fallback.
                            useMedia -> {
                                BlossomAuthorizationEvent.createMediaAuth(blob.hash, blob.size, authAlt, signer)
                            }

                            else -> {
                                BlossomAuthorizationEvent.createUploadAuth(blob.hash, blob.size, authAlt, signer)
                            }
                        }
                    }
                val client = blossomFor(serverBaseUrl)
                val body = blob.body.withProgress(progress.uploadProgress(UPLOAD_START, SENT))
                var identical: BlossomIdenticalMediaException? = null
                val descriptor =
                    if (useMedia) {
                        client.media(body, serverBaseUrl, token)
                    } else {
                        try {
                            client.uploadOrHeld(blob.hash, blob.size, blob.contentType, serverBaseUrl) {
                                client.upload(body, serverBaseUrl, token, sha256 = blob.hash, contentDigest = contentDigest)
                            }
                        } catch (e: BlossomIdenticalMediaException) {
                            // nostr.download keeps one copy of a picture: it refuses this file because it
                            // holds one it finds identical, and names it. Link to that copy rather than
                            // move to a server the user did not pick, once it checks out.
                            if (buzzWorkspace) throw e
                            identical = e
                            BlossomClient.heldDescriptor(e.existingHash, blob.size, blob.contentType, serverBaseUrl, BlossomClient.extensionFor(blob.contentType))
                        }
                    }

                val url = descriptor.url?.ifBlank { null } ?: return UploadingState.Error(UploadError.SERVER_DID_NOT_PROVIDE_URL, emptyArray())
                val copy = identical
                val result =
                    when {
                        // The workspace already bound the stored blob to our X-SHA-256 and the token's
                        // `x`, and its reads need a signed GET: take its descriptor.
                        buzzWorkspace -> trustWorkspace(blob, descriptor, url)

                        copy != null -> verifyIdenticalCopy(client, blob, copy, url)

                        else -> verifyServed(client, blob, descriptor, url, useMedia)
                    }

                if (result is UploadingState.Finished && !buzzWorkspace && forcedSigner == null && account.mirrorUploads) {
                    val header = (result.result as UploadOrchestrator.OrchestratorResult.ServerResult).fileHeader
                    mirror(url, header.hash, header.size.toLong(), blob.contentType, serverBaseUrl)
                }
                result
            } catch (_: SignerExceptions.ReadOnlyException) {
                UploadingState.Error(UploadError.LOGIN_WITH_PRIVATE_KEY, emptyArray())
            } catch (e: BlossomPaymentException) {
                // BUD-07: the server wants payment before it will store the blob.
                UploadingState.Error(UploadError.BLOSSOM_PAYMENT_REQUIRED, arrayOf(e.payment.reason ?: serverBaseUrl))
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Upload to $serverBaseUrl failed", e)
                UploadingState.Error(UploadError.FAILED_TO_UPLOAD_MEDIA, arrayOf(failureText(e)))
            }
        }

        /**
         * Confirms the server serves the upload and builds its header from what it serves. When the
         * server stored exactly the bytes sent (an `/upload` whose descriptor names the hash sent), a
         * `HEAD` is enough: downloading the file back would double what the upload costs. Otherwise,
         * or when the server has no `HEAD`, the file is downloaded, hashed, and must hash to what its
         * descriptor names.
         */
        private suspend fun verifyServed(
            client: BlossomClient,
            blob: UploadBlob,
            descriptor: BlossomUploadResult,
            url: String,
            useMedia: Boolean,
        ): UploadingState.UploadingFinalState {
            progress.updateState(READ_BACK, UploadingState.Downloading)
            val type = descriptor.type ?: blob.contentType
            if (!useMedia && descriptor.sha256.equals(blob.hash, ignoreCase = true)) {
                when (val head = retry { client.head(url).takeIf(::settlesTheCheck) }) {
                    null -> {
                        return UploadingState.Error(UploadError.COULD_NOT_DOWNLOAD_FROM_SERVER, emptyArray())
                    }

                    is ServedHead.NeedsAuth -> {
                        // The server named the hash of the bytes sent, and only keeps strangers from reading them.
                        onPrivateRead?.invoke(head.status)
                        return finished(header(type, blob.hash, blob.size, blob.local), url, descriptor, blob)
                    }

                    is ServedHead.Served -> {
                        if (head.size != null && head.size != blob.size) {
                            Log.w(TAG) { "$url serves ${head.size} bytes, not the uploaded ${blob.size}" }
                            return UploadingState.Error(UploadError.SERVER_RETURNED_DIFFERENT_FILE, arrayOf(BlossomServerUrl.domain(url)))
                        }
                        return finished(header(type ?: head.contentType, blob.hash, blob.size, blob.local), url, descriptor, blob)
                    }

                    else -> {}
                }
            }

            // A blob the server may have changed: only its owner can read back what a private server keeps.
            if (useMedia && onPrivateRead != null) {
                val head = retry { client.head(url).takeIf(::settlesTheCheck) } ?: return UploadingState.Error(UploadError.COULD_NOT_DOWNLOAD_FROM_SERVER, emptyArray())
                if (head is ServedHead.NeedsAuth) return verifyPrivately(client, blob, descriptor, url, type, head.status)
            }

            // A changed picture is described from the bytes it serves: one GET for the hash and the
            // preview both. Anything else streams through the hash, so a long video is never held.
            val describe = !blob.encrypted && type?.startsWith("image") == true
            var servedBytes: ByteArray? = null
            val served =
                if (describe) {
                    retry { client.download(url) }?.let { bytes ->
                        servedBytes = bytes
                        ServedBlob(sha256(bytes).toHexKey(), bytes.size.toLong(), type)
                    }
                } else {
                    retry { client.hashServed(url) }
                } ?: return UploadingState.Error(UploadError.COULD_NOT_DOWNLOAD_FROM_SERVER, emptyArray())
            progress.updateState(HASHING, UploadingState.Hashing)
            val expected = descriptor.sha256
            if (expected != null && !served.sha256.equals(expected, ignoreCase = true)) {
                Log.w(TAG) { "$url serves ${served.sha256}, not the uploaded $expected" }
                return UploadingState.Error(UploadError.SERVER_RETURNED_DIFFERENT_FILE, arrayOf(BlossomServerUrl.domain(url)))
            }
            val servedType = type ?: served.contentType
            // An optimized picture may have another size or format: describe what is served.
            val described =
                if (!served.sha256.equals(blob.hash, ignoreCase = true) && !blob.encrypted && servedType?.startsWith("image") == true) {
                    describeServed(client, url, servedType, servedBytes)
                } else {
                    null
                }
            return finished(header(servedType, served.sha256, served.size, described ?: blob.local), url, descriptor, blob)
        }

        private fun settlesTheCheck(head: ServedHead) = head != ServedHead.Missing && (head !is ServedHead.NeedsAuth || onPrivateRead != null)

        /** [verifyServed] with a `t=get` token for that one blob on that one host. */
        private suspend fun verifyPrivately(
            client: BlossomClient,
            blob: UploadBlob,
            descriptor: BlossomUploadResult,
            url: String,
            type: String?,
            status: Int,
        ): UploadingState.UploadingFinalState {
            val stored = descriptor.sha256?.lowercase() ?: return UploadingState.Error(UploadError.COULD_NOT_DOWNLOAD_FROM_SERVER, emptyArray())
            val token = BlossomAuth.createGetAuth(stored, "Reading back $stored", signer, listOf(url))
            val served = client.stream(url, token).blob ?: return UploadingState.Error(UploadError.COULD_NOT_DOWNLOAD_FROM_SERVER, emptyArray())
            if (served.sha256 != stored) return UploadingState.Error(UploadError.SERVER_RETURNED_DIFFERENT_FILE, arrayOf(BlossomServerUrl.domain(url)))
            onPrivateRead?.invoke(status)
            return finished(header(type ?: served.contentType, served.sha256, served.size, blob.local), url, descriptor, blob)
        }

        /**
         * The copy a server holds instead of this picture, when it hashes to the name the server gave
         * it and has this picture's dimensions: the server's word is all that makes it this picture,
         * and one of another size is not.
         */
        private suspend fun verifyIdenticalCopy(
            client: BlossomClient,
            blob: UploadBlob,
            refusal: BlossomIdenticalMediaException,
            url: String,
        ): UploadingState.UploadingFinalState {
            progress.updateState(READ_BACK, UploadingState.Downloading)
            val bytes = retry { client.download(url) } ?: return UploadingState.Error(UploadError.COULD_NOT_DOWNLOAD_FROM_SERVER, emptyArray())
            progress.updateState(HASHING, UploadingState.Hashing)
            val hash = sha256(bytes).toHexKey()
            if (!hash.equals(refusal.existingHash, ignoreCase = true)) {
                Log.w(TAG) { "${refusal.server} serves other bytes than its identical copy ${refusal.existingHash}" }
                return UploadingState.Error(UploadError.SERVER_RETURNED_DIFFERENT_FILE, arrayOf(BlossomServerUrl.domain(url)))
            }
            val copy = describeImage(bytes, blob.contentType)
            val copyDim = copy?.dim
            val localDim = blob.local?.dim
            if (copyDim != null && localDim != null && (copyDim.width != localDim.width || copyDim.height != localDim.height)) {
                Log.w(TAG) { "${refusal.server}'s identical copy is ${copyDim.width}x${copyDim.height}, not ${localDim.width}x${localDim.height}" }
                return UploadingState.Error(UploadError.FAILED_TO_UPLOAD_MEDIA, arrayOf(refusal.message ?: refusal.server))
            }
            Log.d(TAG) { "${refusal.server} refused the upload as identical to ${refusal.existingHash}; using that copy" }
            val descriptor = BlossomUploadResult(url = url, sha256 = hash, size = bytes.size.toLong(), type = blob.contentType)
            return finished(header(blob.contentType, hash, bytes.size.toLong(), copy ?: blob.local), url, descriptor, blob)
        }

        private fun trustWorkspace(
            blob: UploadBlob,
            descriptor: BlossomUploadResult,
            url: String,
        ): UploadingState.UploadingFinalState {
            val hash = descriptor.sha256?.ifBlank { null } ?: return UploadingState.Error(UploadError.SERVER_DID_NOT_PROVIDE_URL, emptyArray())
            return finished(header(descriptor.type ?: blob.contentType, hash, descriptor.size ?: blob.size, blob.local), url, descriptor, blob)
        }

        /** NIP-96: one server, which may re-encode the file, so what it serves is hashed for the `imeta`. */
        suspend fun nip96(
            blob: UploadBlob,
            serverBaseUrl: String,
            contentWarningReason: String?,
        ): UploadingState.UploadingFinalState {
            val port = nip96 ?: return UploadingState.Error(UploadError.FAILED_TO_UPLOAD_MEDIA, arrayOf("NIP-96 servers are not supported here: $serverBaseUrl"))
            progress.updateState(UPLOAD_START, UploadingState.Uploading)
            return try {
                val result =
                    port.upload(
                        blob = blob,
                        alt = alt,
                        sensitiveContent = contentWarningReason,
                        serverBaseUrl = serverBaseUrl,
                        httpAuth = Nip98Auth.signerOf(signer),
                        onUploadProgress = progress.uploadProgress(UPLOAD_START, NIP96_SENT),
                        onProcessing = { percent -> progress.updateState(NIP96_SENT + (READ_BACK - NIP96_SENT) * percent, UploadingState.ServerProcessing) },
                    )
                val url = result.url?.ifBlank { null } ?: return UploadingState.Error(UploadError.SERVER_DID_NOT_PROVIDE_URL, emptyArray())
                val served =
                    if (verifyNip96Served) {
                        progress.updateState(READ_BACK, UploadingState.Downloading)
                        val read = retry { blossomFor(url).hashServed(url) } ?: return UploadingState.Error(UploadError.COULD_NOT_DOWNLOAD_FROM_SERVER, emptyArray())
                        progress.updateState(HASHING, UploadingState.Hashing)
                        read
                    } else {
                        // The server's word: its `x`, else what was sent.
                        ServedBlob(result.sha256?.ifBlank { null } ?: blob.hash, result.size ?: blob.size, result.type)
                    }
                val local = blob.local
                val header =
                    FileHeader(
                        mimeType = result.type ?: blob.contentType ?: served.contentType,
                        hash = served.sha256,
                        size = served.size.toInt(),
                        dim = result.dimension ?: local?.dim,
                        blurHash = result.blurHash ?: local?.blurhash,
                        thumbHash = result.thumbHash ?: local?.thumbhash,
                    )
                UploadingState.Finished(UploadOrchestrator.OrchestratorResult.ServerResult(header, url, result.magnet, result.sha256, blob.plainMimeType, blob.plainHash))
            } catch (_: SignerExceptions.ReadOnlyException) {
                UploadingState.Error(UploadError.LOGIN_WITH_PRIVATE_KEY, emptyArray())
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "NIP-96 upload to $serverBaseUrl failed", e)
                UploadingState.Error(UploadError.FAILED_TO_UPLOAD_MEDIA, arrayOf(failureText(e)))
            }
        }

        /** BUD-04: the account's other Blossom servers pull the blob [primary] took. */
        private suspend fun mirror(
            url: String,
            hash: String,
            size: Long,
            contentType: String?,
            primary: String,
        ) {
            val targets = BlossomUploadMirror.targets(primary, account.mirrorServers)
            if (targets.isEmpty()) return
            val mirrorSigner = signer
            val run: suspend () -> Unit = {
                try {
                    onMirror(BlossomUploadMirror.mirror(url, hash, size, contentType, targets, mirrorSigner, blossomFor))
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w(TAG, "Background mirror failed", e)
                }
            }
            val scope = account.mirrorScope
            if (scope != null) scope.launch { run() } else run()
        }

        private suspend fun describeServed(
            client: BlossomClient,
            url: String,
            mimeType: String,
            alreadyRead: ByteArray?,
        ): PreviewHashes? =
            try {
                (alreadyRead ?: client.download(url))?.let { describeImage(it, mimeType) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Could not read the picture $url serves", e)
                null
            }

        private fun finished(
            header: FileHeader,
            url: String,
            descriptor: BlossomUploadResult,
            blob: UploadBlob,
        ) = UploadingState.Finished(
            UploadOrchestrator.OrchestratorResult.ServerResult(
                fileHeader = header,
                url = url,
                magnet = descriptor.magnet,
                uploadedHash = descriptor.sha256 ?: header.hash,
                mimeTypeBeforeEncryption = blob.plainMimeType,
                hashBeforeEncryption = blob.plainHash,
            ),
        )
    }

    private fun header(
        mimeType: String?,
        hash: String,
        size: Long,
        meta: PreviewHashes?,
    ) = FileHeader(mimeType, hash, size.toInt(), meta?.dim, meta?.blurhash, meta?.thumbhash)

    /** [op] again, a second apart, until it answers: a server may not serve a file the moment it took it. */
    private suspend fun <T : Any> retry(op: suspend () -> T?): T? {
        repeat(servedAttempts) { attempt ->
            val result =
                try {
                    op()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    null
                }
            if (result != null) return result
            if (attempt < servedAttempts - 1) delay(servedRetryMs)
        }
        return null
    }

    /**
     * A copy of [blob] without the metadata a Buzz workspace refuses (HTTP 422: EXIF/XMP/ICC
     * segments, PNG text chunks, trailing bytes), or [blob] when there is nothing to remove or the
     * format isn't one [BuzzMediaSanitizer] rewrites.
     */
    private fun sanitizeForBuzzWorkspace(blob: UploadBlob): UploadBlob {
        if (blob.encrypted || !BuzzMediaSanitizer.handles(blob.contentType)) return blob
        val original =
            blob.body
                .open()
                .buffer()
                .use { it.readByteArray() }
        val clean = BuzzMediaSanitizer.sanitize(original, blob.contentType)
        if (clean.contentEquals(original)) return blob
        return UploadBlob(HttpBody.of(clean, blob.contentType), sha256(clean).toHexKey(), blob.fileName, blob.local)
    }

    companion object {
        private const val TAG = "ServerUploader"

        private const val BUZZ_UPLOAD_TOKEN_SECS = 55L

        // The bar: compressing up to 0.2, the bytes sent to 0.6 (NIP-96: 0.4, then processing),
        // then reading back and hashing what the server serves.
        private const val UPLOAD_START = 0.2
        private const val SENT = 0.6
        private const val NIP96_SENT = 0.4
        private const val READ_BACK = 0.6
        private const val HASHING = 0.8

        fun defaultFailureText(e: Exception): String = e.message?.ifBlank { null } ?: e::class.simpleName.orEmpty()
    }
}
