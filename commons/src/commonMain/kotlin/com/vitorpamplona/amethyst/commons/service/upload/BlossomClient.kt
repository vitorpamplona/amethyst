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
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.JsonMapper
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nipB7Blossom.BlossomPaymentProof
import com.vitorpamplona.quartz.nipB7Blossom.BlossomPaymentRequired
import com.vitorpamplona.quartz.nipB7Blossom.BlossomServerUrl
import com.vitorpamplona.quartz.nipB7Blossom.BlossomUploadResult
import com.vitorpamplona.quartz.utils.Log
import kotlinx.serialization.Serializable
import okio.IOException
import okio.Path
import okio.buffer
import okio.use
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

/** What a Blossom server answered: its [status], and why it refused when it said so. */
open class BlossomAnswer(
    val status: Int,
    /** The `X-Reason` header, or a short text body of a refusal. */
    val reason: String? = null,
) {
    val isSuccessful get() = status in 200..299

    /** 401 or 403: a signed request may be let through. */
    val isAuthRefusal get() = status == 401 || status == 403
}

/** The answer to a download: [blob] is what was read, or null when the server refused. */
class BlossomDownload(
    status: Int,
    reason: String?,
    val blob: ServedBlob?,
) : BlossomAnswer(status, reason)

/** A download whose bytes are not the ones asked for. Nothing was kept. */
class BlossomHashMismatchException(
    val url: String,
    val expected: HexKey,
    val actual: HexKey,
) : RuntimeException("$url returned content that hashes to $actual, not $expected")

/** A download that went past [maxBytes]. Nothing was kept. */
class BlossomTooLargeException(
    val url: String,
    val maxBytes: Long,
) : RuntimeException("$url has more than the $maxBytes bytes allowed")

/** The bytes came, but could not be written to [directory]: a full disk, a missing permission. No server is to blame. */
class BlossomSaveException(
    val directory: Path,
    cause: IOException,
) : IOException("could not write to $directory: ${cause.message}", cause)

/** What a `HEAD` on a blob URL said. */
sealed interface ServedHead {
    /** It is served; [size] is its length when the server named it unencoded. */
    class Served(
        val size: Long?,
        val contentType: String?,
    ) : ServedHead

    /** The server has no `HEAD` (405, 501): only a download can tell. */
    data object HeadNotSupported : ServedHead

    /** The server wants a signed read, or refuses this one: 401 or 403. */
    class NeedsAuth(
        val status: Int,
    ) : ServedHead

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
     * hash, as zsp sends it): cdn.zapstore.dev refuses an upload without one. That is not the RFC 9530
     * form, so a server that answers it with a 400 is sent the blob once more without it.
     */
    open suspend fun upload(
        body: HttpBody,
        serverBaseUrl: String,
        authHeader: String?,
        sha256: HexKey? = null,
        contentDigest: Boolean = false,
    ): BlossomUploadResult {
        val headers = if (sha256 != null) listOf(BlossomServerUrl.X_SHA_256_HEADER to sha256) else emptyList()
        val endpoint = BlossomServerUrl.upload(serverBaseUrl)
        if (!contentDigest || sha256 == null) return putBlob(endpoint, body, serverBaseUrl, authHeader, headers)
        return try {
            putBlob(endpoint, body, serverBaseUrl, authHeader, headers + (CONTENT_DIGEST_HEADER to sha256))
        } catch (e: BlossomRequestException) {
            if (e.status != 400) throw e
            Log.d(TAG) { "$serverBaseUrl answered 400 to an upload with Content-Digest: ${e.reason}" }
            putBlob(endpoint, body, serverBaseUrl, authHeader, headers)
        }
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
    ): BlossomUploadResult = BlossomMirrorSource(sourceUrl, expectedHash).use { mirrorOrUpload(it, contentType, serverBaseUrl, authHeader, paymentProof) }

    /** The same for one of several servers: those without `/mirror` share the one download of [source]. */
    override suspend fun mirrorOrUpload(
        source: BlossomMirrorSource,
        contentType: String,
        serverBaseUrl: String,
        authHeader: String?,
        paymentProof: BlossomPaymentProof?,
    ): BlossomUploadResult =
        try {
            mirror(source.url, serverBaseUrl, authHeader, paymentProof)
        } catch (e: BlossomMirrorUnsupportedException) {
            Log.d(TAG) { "${e.message}: sending it the bytes" }
            val file = source.file(this)
            val length = platformFileSystem.metadata(file).size ?: 0L
            upload(HttpBody(contentType, length) { platformFileSystem.source(file) }, serverBaseUrl, authHeader, sha256 = source.hash)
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
            if (!response.isSuccessful) throw BlossomRequestException(serverBaseUrl, response.status, response.header(BlossomServerUrl.REASON_HEADER))
            JsonMapper.fromJson<List<BlossomUploadResult>>(response.text().ifBlank { "[]" })
        }

    /** BUD-02 delete: `DELETE /<sha256>[.ext]` with a `t=delete` token. Returns true on 2xx. */
    override suspend fun delete(
        hash: HexKey,
        serverBaseUrl: String,
        authHeader: String?,
        extension: String,
    ): Boolean = deleteAnswer(hash, serverBaseUrl, authHeader, extension).isSuccessful

    /** [delete] with what the server said. */
    open suspend fun deleteAnswer(
        hash: HexKey,
        serverBaseUrl: String,
        authHeader: String?,
        extension: String = "",
    ): BlossomAnswer = http.execute(HttpRequest.delete(BlossomServerUrl.blob(serverBaseUrl, hash, extension), auth(authHeader))) { answerOf(it) }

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
            val answer = probe(hash, serverBaseUrl)
            when {
                answer.isSuccessful -> BlobPresence.HELD
                answer.status == 404 || answer.status == 410 -> BlobPresence.MISSING
                else -> BlobPresence.UNKNOWN
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "HEAD $hash on $serverBaseUrl failed", e)
            BlobPresence.UNREACHABLE
        }

    /** [has] with what the server said; a server that can't be reached throws. [authHeader] is a `t=get` token. */
    open suspend fun probe(
        hash: HexKey,
        serverBaseUrl: String,
        authHeader: String? = null,
    ): BlossomAnswer = http.execute(HttpRequest.head(BlossomServerUrl.blob(serverBaseUrl, hash), auth(authHeader))) { answerOf(it) }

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
    ): Boolean = reportAnswer(serverBaseUrl, reportEventJson).isSuccessful

    /** [report] with what the server said. */
    open suspend fun reportAnswer(
        serverBaseUrl: String,
        reportEventJson: String,
    ): BlossomAnswer = http.execute(HttpRequest.put(BlossomServerUrl.report(serverBaseUrl), HttpBody.json(reportEventJson))) { answerOf(it) }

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
            stream(url).blob
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Hashing what $url serves failed", e)
            null
        }

    /**
     * Reads what [url] serves, hashed as it streams and handed to [onChunk] piece by piece, so a blob of
     * any size is never held in memory. A refusal is an answer without a [BlossomDownload.blob]; a
     * transport failure throws. [authHeader] is a `t=get` token: it goes to [url]'s own host only, a
     * redirect to another one is followed without it.
     */
    open suspend fun stream(
        url: String,
        authHeader: String? = null,
        onChunk: (buffer: ByteArray, count: Int) -> Unit = { _, _ -> },
    ): BlossomDownload =
        http.execute(HttpRequest.get(url, auth(authHeader))) { response ->
            if (!response.isSuccessful) {
                val refusal = answerOf(response)
                return@execute BlossomDownload(refusal.status, refusal.reason, null)
            }
            val digest = DigestInstance("SHA-256")
            val size =
                response.readChunks { buffer, count ->
                    digest.update(if (count == buffer.size) buffer else buffer.copyOf(count))
                    onChunk(buffer, count)
                }
            BlossomDownload(response.status, null, ServedBlob(digest.digest().toHexKey(), size, response.header(CONTENT_TYPE)))
        }

    /**
     * [stream] into a file of [directory] that [nameOf] names once the blob is known. The bytes go to a
     * temporary file beside it, renamed at the end: a transfer cut short, or one that does not hash to
     * [expectedHash] ([BlossomHashMismatchException]) or is over [maxBytes] ([BlossomTooLargeException]),
     * leaves whatever was there untouched. A file that can't be written is a [BlossomSaveException].
     */
    suspend fun downloadInto(
        url: String,
        directory: Path,
        authHeader: String? = null,
        expectedHash: HexKey? = null,
        maxBytes: Long = Long.MAX_VALUE,
        nameOf: (ServedBlob) -> String,
    ): BlossomDownload {
        val part = directory / ".blossom-${RandomInstance.randomChars(12)}.part"
        PartialFiles.shared.track(part)
        try {
            val answer =
                savingTo(directory) { platformFileSystem.sink(part, mustCreate = true).buffer() }.use { sink ->
                    var received = 0L
                    stream(url, authHeader) { buffer, count ->
                        received += count
                        if (received > maxBytes) throw BlossomTooLargeException(url, maxBytes)
                        val _ = savingTo(directory) { sink.write(buffer, 0, count) }
                    }.also { savingTo(directory) { sink.flush() } }
                }
            val blob = answer.blob ?: return answer
            if (expectedHash != null && !blob.sha256.equals(expectedHash, ignoreCase = true)) throw BlossomHashMismatchException(url, expectedHash, blob.sha256)
            savingTo(directory) { platformFileSystem.atomicMove(part, directory / nameOf(blob)) }
            return answer
        } finally {
            platformFileSystem.delete(part, mustExist = false)
            PartialFiles.shared.forget(part)
        }
    }

    private inline fun <T> savingTo(
        directory: Path,
        write: () -> T,
    ): T =
        try {
            write()
        } catch (e: IOException) {
            throw BlossomSaveException(directory, e)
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

                response.status == 401 || response.status == 403 -> {
                    ServedHead.NeedsAuth(response.status)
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

    /** [response] as an answer: a refusal is explained by `X-Reason`, or by its body when that is a line of text. */
    private suspend fun answerOf(response: HttpResponse): BlossomAnswer {
        if (response.isSuccessful) return BlossomAnswer(response.status)
        val reason = response.header(BlossomServerUrl.REASON_HEADER)?.ifBlank { null } ?: reasonInBody(response)
        return BlossomAnswer(response.status, reason)
    }

    private suspend fun reasonInBody(response: HttpResponse): String? {
        val length = response.header(CONTENT_LENGTH)?.toLongOrNull() ?: return null
        if (length !in 1..MAX_REASON_BYTES || response.header(CONTENT_TYPE)?.contains("html", ignoreCase = true) == true) return null
        return try {
            response.text().trim().ifEmpty { null }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The answer to a HEAD names the length of a body it does not carry.
            Log.d(TAG) { "No reason in the body of a ${response.status}: ${e.message}" }
            null
        }
    }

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

        private const val MAX_REASON_BYTES = 500L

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
