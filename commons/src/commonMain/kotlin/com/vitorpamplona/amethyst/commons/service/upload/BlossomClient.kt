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

import com.vitorpamplona.amethyst.commons.service.http.HttpBody
import com.vitorpamplona.amethyst.commons.service.http.HttpPort
import com.vitorpamplona.amethyst.commons.service.http.HttpRequest
import com.vitorpamplona.amethyst.commons.service.http.HttpResponse
import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import com.vitorpamplona.crypto.digest.DigestInstance
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.JsonMapper
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nipB7Blossom.BlossomPaymentProof
import com.vitorpamplona.quartz.nipB7Blossom.BlossomPaymentRequired
import com.vitorpamplona.quartz.nipB7Blossom.BlossomServerUrl
import com.vitorpamplona.quartz.nipB7Blossom.BlossomUploadResult
import com.vitorpamplona.quartz.utils.Log
import kotlinx.serialization.Serializable
import okio.Path
import kotlin.coroutines.cancellation.CancellationException

/** Result of a BUD-06 `HEAD /upload` or `HEAD /media` preflight. */
data class BlossomPreflightResult(
    val accepted: Boolean,
    val status: Int,
    val reason: String? = null,
)

/** The hash and size of what a URL serves, read as it streamed. */
class ServedBlob(
    val sha256: HexKey,
    val size: Long,
    val contentType: String?,
)

/** What a `HEAD` on a blob URL said. */
sealed interface ServedHead {
    /** It is served; [size] is its length when the server named it unencoded. */
    class Served(
        val size: Long?,
        val contentType: String?,
    ) : ServedHead

    /** The server has no `HEAD` (405, 501): only a download can tell. */
    data object HeadNotSupported : ServedHead

    /** Not served (yet): any other status. */
    data object Missing : ServedHead
}

/**
 * The one Blossom HTTP client of every front end, on the platform's [HttpPort]: OkHttp on Android,
 * desktop and amy, Ktor on iOS. Owns no global state: the port picks the client per URL, so the
 * app's Tor routing and the CLI's AMY_LOCAL_ONLY guard apply. On the JVM, `BlossomClient(OkHttpClient)`
 * builds one over a single client, and the `upload(file, …)` extensions stream a file.
 *
 * Covers BUD-01 (download), BUD-02 (upload/list/delete), BUD-04 (mirror), BUD-05 (media), BUD-06
 * (preflight), BUD-07 (402), and BUD-09 (report). Every optional endpoint degrades gracefully so
 * callers can fan out across servers of varying capability.
 */
open class BlossomClient(
    val http: HttpPort,
) : BlossomBlobClient {
    /**
     * BUD-02 `PUT /upload` of [body], stored as sent. [sha256], when known, goes up front as
     * `X-SHA-256` (BUD-06): servers that bind the body to the token's `x` before reading it (Buzz
     * answers 401 without it) need it. [contentDigest] also sends it as `Content-Digest` (the hex
     * hash, as zsp sends it): cdn.zapstore.dev refuses an upload without one.
     */
    open suspend fun upload(
        body: HttpBody,
        serverBaseUrl: String,
        authHeader: String?,
        sha256: HexKey? = null,
        contentDigest: Boolean = false,
    ): BlossomUploadResult {
        val headers =
            buildList {
                if (sha256 != null) {
                    add(BlossomServerUrl.X_SHA_256_HEADER to sha256)
                    if (contentDigest) add(CONTENT_DIGEST_HEADER to sha256)
                }
            }
        return putBlob(BlossomServerUrl.upload(serverBaseUrl), body, serverBaseUrl, authHeader, headers)
    }

    /** BUD-02 `PUT /upload` of the file at [path], streamed; [onProgress] follows the bytes sent, restarting on a retry. */
    open suspend fun upload(
        path: Path,
        contentType: String,
        serverBaseUrl: String,
        authHeader: String?,
        onProgress: ((bytesWritten: Long, totalBytes: Long) -> Unit)? = null,
    ): BlossomUploadResult {
        val length = platformFileSystem.metadata(path).size ?: 0L
        return upload(HttpBody(contentType, length, onProgress) { platformFileSystem.source(path) }, serverBaseUrl, authHeader)
    }

    /** Upload raw bytes (e.g. encrypted blobs). [onProgress] follows the bytes sent. */
    override suspend fun upload(
        bytes: ByteArray,
        contentType: String,
        serverBaseUrl: String,
        authHeader: String?,
        onProgress: ((bytesWritten: Long, totalBytes: Long) -> Unit)?,
    ): BlossomUploadResult = upload(HttpBody.of(bytes, contentType, onProgress), serverBaseUrl, authHeader)

    /**
     * BUD-05 media-optimization upload: `PUT /media`. The server MAY transform the blob, so the
     * returned descriptor's `sha256` is the *optimized* hash and `ox` the original. Requires a
     * `t=media` auth token.
     */
    open suspend fun media(
        body: HttpBody,
        serverBaseUrl: String,
        authHeader: String?,
    ): BlossomUploadResult = putBlob(BlossomServerUrl.media(serverBaseUrl), body, serverBaseUrl, authHeader)

    suspend fun media(
        bytes: ByteArray,
        contentType: String,
        serverBaseUrl: String,
        authHeader: String?,
        onProgress: ((bytesWritten: Long, totalBytes: Long) -> Unit)? = null,
    ): BlossomUploadResult = media(HttpBody.of(bytes, contentType, onProgress), serverBaseUrl, authHeader)

    /**
     * BUD-04 mirror: ask [serverBaseUrl] to fetch and store the blob already at [sourceUrl]. The
     * server verifies the downloaded bytes hash to the `x` tag in the (upload) auth token.
     *
     * Throws [BlossomMirrorUnsupportedException] when the server has no `/mirror` endpoint (HTTP
     * 404/405/501) so the caller can tell "can't mirror here" apart from "mirror failed"; see
     * [mirrorOrUpload] for the download-and-upload fallback.
     */
    open suspend fun mirror(
        sourceUrl: String,
        serverBaseUrl: String,
        authHeader: String?,
        paymentProof: BlossomPaymentProof? = null,
    ): BlossomUploadResult {
        val headers =
            buildList {
                authHeader?.let { add(AUTHORIZATION to it) }
                paymentProof?.headers()?.forEach { (name, value) -> add(name to value) }
            }
        val request = HttpRequest.put(BlossomServerUrl.mirror(serverBaseUrl), HttpBody.json(JsonMapper.toJson(MirrorRequest(sourceUrl))), headers)
        return http.execute(request) { response ->
            if (response.status in MIRROR_UNSUPPORTED_CODES) throw BlossomMirrorUnsupportedException(serverBaseUrl, response.status)
            descriptorOf(response, serverBaseUrl)
        }
    }

    /**
     * Mirror [sourceUrl] to [serverBaseUrl], falling back to a direct upload when the server doesn't
     * implement BUD-04 `/mirror`: the blob is downloaded here, verified against [expectedHash], then
     * re-uploaded with `PUT /upload`, so a file still lands on servers of every capability. Payment
     * (`402`) and every other failure propagate unchanged from [mirror].
     */
    override suspend fun mirrorOrUpload(
        sourceUrl: String,
        expectedHash: HexKey,
        contentType: String,
        serverBaseUrl: String,
        authHeader: String?,
        paymentProof: BlossomPaymentProof?,
    ): BlossomUploadResult =
        try {
            mirror(sourceUrl, serverBaseUrl, authHeader, paymentProof)
        } catch (e: BlossomMirrorUnsupportedException) {
            val bytes =
                download(sourceUrl)
                    ?: throw RuntimeException("Could not download $sourceUrl to upload to $serverBaseUrl")
            val actualHash = sha256(bytes).toHexKey()
            if (actualHash != expectedHash) {
                throw RuntimeException("$sourceUrl returned content ($actualHash) that does not match the expected $expectedHash")
            }
            upload(HttpBody.of(bytes, contentType), serverBaseUrl, authHeader, sha256 = expectedHash)
        }

    /**
     * BUD-02 list: `GET /list/<pubkey>`. Returns the pubkey's blob descriptors on this server (may be
     * empty; servers MAY not implement it). [authHeader] is a `t=list` token.
     */
    override suspend fun list(
        serverBaseUrl: String,
        pubkey: HexKey,
        authHeader: String?,
    ): List<BlossomUploadResult> =
        http.execute(HttpRequest.get(BlossomServerUrl.list(serverBaseUrl, pubkey), auth(authHeader))) { response ->
            if (response.status == 402) throw BlossomPaymentException(serverBaseUrl, BlossomPaymentRequired.fromHeaders(response::header))
            if (!response.isSuccessful) {
                val reason = response.header(BlossomServerUrl.REASON_HEADER) ?: response.status.toString()
                throw RuntimeException("List failed ($serverBaseUrl): $reason")
            }
            JsonMapper.fromJson<List<BlossomUploadResult>>(response.text().ifBlank { "[]" })
        }

    /** BUD-02 delete: `DELETE /<sha256>[.ext]` with a `t=delete` token. Returns true on 2xx. */
    override suspend fun delete(
        hash: HexKey,
        serverBaseUrl: String,
        authHeader: String?,
        extension: String,
    ): Boolean = http.execute(HttpRequest.delete(BlossomServerUrl.blob(serverBaseUrl, hash, extension), auth(authHeader))) { it.isSuccessful }

    /**
     * The blob [put] stores on [serverBaseUrl], or, when the server refuses the upload, the blob it
     * already holds under [hash]: a server may answer an upload of a blob it has with an error (a
     * 409) instead of its descriptor, as BUD-02 asks. A blob under that exact hash is these bytes, so
     * the upload is done; anything else fails as it was.
     *
     * A refusal that names some other blob is not that: nostr.download refuses an image it finds
     * perceptually identical to one it holds (409 with `X-Identical-Media` naming that blob), which
     * is different bytes under a different hash. That fails as a [BlossomIdenticalMediaException].
     *
     * Only for an upload stored as sent (BUD-02 `/upload`): a BUD-05 `/media` upload may be
     * transformed, so the original hash says nothing about what the server would have kept.
     */
    suspend fun uploadOrHeld(
        hash: HexKey,
        size: Long,
        contentType: String?,
        serverBaseUrl: String,
        put: suspend () -> BlossomUploadResult,
    ): BlossomUploadResult =
        try {
            put()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!has(hash, serverBaseUrl)) throw e
            Log.d(TAG) { "$serverBaseUrl refused $hash, which it already holds: ${e.message}" }
            heldDescriptor(hash, size, contentType, serverBaseUrl)
        }

    /** BUD-01 HEAD probe: does [serverBaseUrl] hold [hash]? False on any failure. */
    override suspend fun has(
        hash: HexKey,
        serverBaseUrl: String,
    ): Boolean = presence(hash, serverBaseUrl) == BlobPresence.HELD

    override suspend fun presence(
        hash: HexKey,
        serverBaseUrl: String,
    ): BlobPresence =
        try {
            http.execute(HttpRequest.head(BlossomServerUrl.blob(serverBaseUrl, hash))) { response ->
                when {
                    response.isSuccessful -> BlobPresence.HELD
                    response.status == 404 || response.status == 410 -> BlobPresence.MISSING
                    else -> BlobPresence.UNKNOWN
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "HEAD $hash on $serverBaseUrl failed", e)
            BlobPresence.UNREACHABLE
        }

    /**
     * BUD-06 preflight: `HEAD /upload` (or `/media` when [media] is true). A 200 means the server
     * would accept the blob; any other status carries an optional `X-Reason`. Only a hint.
     */
    open suspend fun preflight(
        hash: HexKey,
        size: Long,
        contentType: String,
        serverBaseUrl: String,
        authHeader: String?,
        media: Boolean = false,
    ): BlossomPreflightResult {
        val endpoint = if (media) BlossomServerUrl.media(serverBaseUrl) else BlossomServerUrl.upload(serverBaseUrl)
        val headers =
            listOf(
                BlossomServerUrl.X_SHA_256_HEADER to hash,
                BlossomServerUrl.X_CONTENT_LENGTH_HEADER to size.toString(),
                BlossomServerUrl.X_CONTENT_TYPE_HEADER to contentType,
            ) + auth(authHeader)
        return http.execute(HttpRequest.head(endpoint, headers)) { response ->
            BlossomPreflightResult(response.isSuccessful, response.status, response.header(BlossomServerUrl.REASON_HEADER))
        }
    }

    /** BUD-09 report: `PUT /report` with a signed NIP-56 (kind 1984) report event. True on 2xx. */
    override suspend fun report(
        serverBaseUrl: String,
        reportEventJson: String,
    ): Boolean = http.execute(HttpRequest.put(BlossomServerUrl.report(serverBaseUrl), HttpBody.json(reportEventJson))) { it.isSuccessful }

    /**
     * Download a blob from an absolute URL, typically `<server>/<sha256>`. Null on a non-2xx status;
     * connection failures (DNS, refused, timeout) throw so the caller can try the next server.
     *
     * This does NOT verify the blob's hash: a Blossom server is untrusted, so content-addressed
     * verification is the caller's (see [hashServed], quartz `StaticSiteResolver.verify`).
     */
    open suspend fun download(url: String): ByteArray? = download(url, null)

    /** [download] with a BUD-01 `t=get` token, for a server that asks who reads. */
    suspend fun download(
        url: String,
        authHeader: String?,
    ): ByteArray? = http.execute(HttpRequest.get(url, auth(authHeader))) { if (it.isSuccessful) it.bytes() else null }

    /**
     * The hash and size of what [url] serves, hashed as it streams so a long video is never held
     * in memory. Null on a non-2xx status or a transport failure.
     */
    open suspend fun hashServed(url: String): ServedBlob? =
        try {
            http.execute(HttpRequest.get(url)) { response ->
                if (!response.isSuccessful) return@execute null
                val digest = DigestInstance("SHA-256")
                val size = response.readChunks { buffer, count -> digest.update(if (count == buffer.size) buffer else buffer.copyOf(count)) }
                ServedBlob(digest.digest().toHexKey(), size, response.header(CONTENT_TYPE))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Hashing what $url serves failed", e)
            null
        }

    /** A `HEAD` on [url]: served (and its unencoded length), no `HEAD` here, or not served. */
    open suspend fun head(url: String): ServedHead =
        http.execute(HttpRequest.head(url)) { response ->
            when {
                response.isSuccessful -> {
                    val size = response.header(CONTENT_LENGTH)?.toLongOrNull()?.takeIf { response.header(CONTENT_ENCODING) == null }
                    ServedHead.Served(size, response.header(CONTENT_TYPE))
                }

                response.status == 405 || response.status == 501 -> {
                    ServedHead.HeadNotSupported
                }

                else -> {
                    ServedHead.Missing
                }
            }
        }

    private suspend fun putBlob(
        endpoint: String,
        body: HttpBody,
        serverBaseUrl: String,
        authHeader: String?,
        headers: List<Pair<String, String>> = emptyList(),
    ): BlossomUploadResult = http.execute(HttpRequest.put(endpoint, body, auth(authHeader) + headers)) { descriptorOf(it, serverBaseUrl) }

    private suspend fun descriptorOf(
        response: HttpResponse,
        serverBaseUrl: String,
    ): BlossomUploadResult {
        val text = response.text()
        return blossomDescriptorOf(response.status, response::header, { text }, serverBaseUrl)
    }

    private fun auth(authHeader: String?): List<Pair<String, String>> = if (authHeader == null) emptyList() else listOf(AUTHORIZATION to authHeader)

    @Serializable
    private data class MirrorRequest(
        val url: String,
    )

    companion object {
        /**
         * `PUT /mirror` statuses that mean the endpoint isn't implemented (so the caller should fall
         * back to a direct upload) rather than a mirror the server rejected.
         */
        private val MIRROR_UNSUPPORTED_CODES = setOf(404, 405, 501)

        private const val AUTHORIZATION = "Authorization"
        private const val CONTENT_DIGEST_HEADER = "Content-Digest"
        private const val CONTENT_TYPE = "Content-Type"
        private const val CONTENT_LENGTH = "Content-Length"
        private const val CONTENT_ENCODING = "Content-Encoding"

        private const val TAG = "BlossomClient"

        /** What [uploadOrHeld] reports for a blob [serverBaseUrl] already holds under [hash]. */
        fun heldDescriptor(
            hash: HexKey,
            size: Long,
            contentType: String?,
            serverBaseUrl: String,
            extension: String = "",
        ) = BlossomUploadResult(url = BlossomServerUrl.blob(serverBaseUrl, hash, extension), sha256 = hash, size = size, type = contentType)

        /**
         * The file extension a blob URL carries for [contentType] (`image/jpeg` -> `jpg`), or "" for
         * other types. Clients that tell images from links by the URL's ending need one.
         */
        fun extensionFor(contentType: String?): String =
            when (contentType?.substringBefore(';')?.trim()?.lowercase()) {
                "image/jpeg", "image/jpg" -> "jpg"
                "image/png" -> "png"
                "image/gif" -> "gif"
                "image/webp" -> "webp"
                "image/avif" -> "avif"
                else -> ""
            }
    }
}
