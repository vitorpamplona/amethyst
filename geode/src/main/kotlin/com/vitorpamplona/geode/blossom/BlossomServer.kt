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
package com.vitorpamplona.geode.blossom

import com.vitorpamplona.geode.server.RelayHttpExtension
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nipB7Blossom.BlossomUri
import com.vitorpamplona.quartz.nipB7Blossom.server.BlossomAuthVerifier
import com.vitorpamplona.quartz.utils.TimeUtils
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.header
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondOutputStream
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.head
import io.ktor.server.routing.options
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.utils.io.jvm.javaio.toInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.InputStream

/** Who may do what on a [BlossomServer]. Reads are public; every write needs a signed token. */
interface BlossomPolicy {
    fun mayUpload(pubkey: HexKey): Boolean

    fun mayList(
        requester: HexKey?,
        target: HexKey,
    ): Boolean
}

/**
 * One person's server: only [owner] uploads and mirrors, and lists their files with any key they
 * granted reads ([mayRead]: another server copying this one); anyone fetches.
 */
class OwnerBlossomPolicy(
    private val owner: HexKey,
    private val mayRead: (HexKey) -> Boolean = { false },
) : BlossomPolicy {
    override fun mayUpload(pubkey: HexKey) = pubkey == owner

    override fun mayList(
        requester: HexKey?,
        target: HexKey,
    ) = target == owner && requester != null && (requester == owner || mayRead(requester))
}

/**
 * A Blossom server at the domain root, as BUD-01 asks: `GET`/`HEAD /<sha256>[.ext]` with single
 * byte ranges, `PUT /<sha256>` (BUD-13) and the older `PUT /upload` (BUD-02), `HEAD /upload`
 * (BUD-06), `POST /<sha256>` (BUD-13) and the older `PUT /mirror` (BUD-04), `DELETE /<sha256>` and
 * `GET /list/<pubkey>` (BUD-12). Auth is BUD-11's, checked by [BlossomAuthVerifier]; [policy]
 * decides who may write. No size or rate limits: uploads stream to [store] and never sit in memory.
 *
 * [publicBase] is the `https://host` blob URLs are built on (the relay's own URL, behind TLS).
 */
class BlossomServer(
    private val store: BlobStore,
    private val policy: BlossomPolicy,
    private val publicBase: () -> String,
    private val verifier: BlossomAuthVerifier,
    private val fetcher: BlobFetcher = BlobFetcher(),
) : RelayHttpExtension {
    override fun install(route: Route) {
        route.options("/upload") { preflight(call, "HEAD, PUT, OPTIONS") }
        route.options("/mirror") { preflight(call, "PUT, OPTIONS") }
        route.options("/list/{pubkey}") { preflight(call, "GET, OPTIONS") }
        route.options("/{blob}") { preflight(call, "GET, HEAD, PUT, POST, DELETE, OPTIONS") }

        route.get("/list/{pubkey}") { list(call) }
        route.head("/upload") { uploadPreflight(call) }
        route.put("/upload") { upload(call, pathHash = null) }
        route.put("/mirror") { mirrorJson(call) }

        route.get("/{blob}") { serve(call, body = true) }
        route.head("/{blob}") { serve(call, body = false) }
        route.put("/{blob}") { hashFromPath(call)?.let { upload(call, it) } }
        route.post("/{blob}") { hashFromPath(call)?.let { mirrorLines(call, it) } }
        route.delete("/{blob}") { delete(call) }
    }

    private fun cors(call: ApplicationCall) {
        call.response.header(HttpHeaders.AccessControlAllowOrigin, "*")
    }

    private suspend fun preflight(
        call: ApplicationCall,
        methods: String,
    ) {
        cors(call)
        call.response.header(HttpHeaders.Allow, methods)
        call.response.header(HttpHeaders.AccessControlAllowMethods, methods)
        call.response.header(HttpHeaders.AccessControlAllowHeaders, "Authorization, *")
        call.response.header(HttpHeaders.AccessControlExposeHeaders, "Allow")
        call.response.header(HttpHeaders.AccessControlMaxAge, "86400")
        call.respond(HttpStatusCode.NoContent)
    }

    private suspend fun fail(
        call: ApplicationCall,
        status: HttpStatusCode,
        reason: String,
    ) {
        cors(call)
        call.response.header("X-Reason", reason)
        call.respondText(reason, status = status)
    }

    /** `<sha256>` or `<sha256>.<ext>` from the path, lowercase; null when it isn't one. */
    private fun blobParam(call: ApplicationCall): HexKey? {
        val raw = call.parameters["blob"] ?: return null
        val hash = raw.substringBefore('.')
        return hash.takeIf { FileBlobStore.isHash(it) }
    }

    /** BUD-13's write paths take the bare hash only. */
    private suspend fun hashFromPath(call: ApplicationCall): HexKey? {
        val raw = call.parameters["blob"].orEmpty()
        if (!FileBlobStore.isHash(raw)) {
            fail(call, HttpStatusCode.BadRequest, "the path must be a lowercase sha256")
            return null
        }
        return raw
    }

    /** The verified signer, or null after answering 401/403 itself. */
    private suspend fun authorize(
        call: ApplicationCall,
        verb: String,
        hash: HexKey?,
        allowed: (HexKey) -> Boolean,
    ): HexKey? =
        when (val result = verifier.verify(call.request.header(HttpHeaders.Authorization), verb, hash)) {
            is BlossomAuthVerifier.Result.Missing -> {
                fail(call, HttpStatusCode.Unauthorized, "authorization required")
                null
            }

            is BlossomAuthVerifier.Result.Malformed -> {
                fail(call, HttpStatusCode.Unauthorized, result.reason)
                null
            }

            is BlossomAuthVerifier.Result.Verified -> {
                if (allowed(result.pubkey)) {
                    result.pubkey
                } else {
                    fail(call, HttpStatusCode.Forbidden, "this key may not $verb here")
                    null
                }
            }
        }

    private suspend fun serve(
        call: ApplicationCall,
        body: Boolean,
    ) {
        val hash = blobParam(call) ?: return fail(call, HttpStatusCode.NotFound, "not a blob")
        val meta = store.meta(hash) ?: return fail(call, HttpStatusCode.NotFound, "blob not found")
        cors(call)
        call.response.header(HttpHeaders.AcceptRanges, "bytes")
        val type = contentType(meta.type)

        val range = call.request.header(HttpHeaders.Range)?.let { parseRange(it, meta.size) }
        if (range == Range.Unsatisfiable) {
            call.response.header(HttpHeaders.ContentRange, "bytes */${meta.size}")
            return fail(call, HttpStatusCode.RequestedRangeNotSatisfiable, "range outside the blob")
        }
        val slice = range as? Range.Slice
        val status = if (slice != null) HttpStatusCode.PartialContent else HttpStatusCode.OK
        val offset = slice?.first ?: 0L
        val length = slice?.let { it.last - it.first + 1 } ?: meta.size
        if (slice != null) call.response.header(HttpHeaders.ContentRange, "bytes ${slice.first}-${slice.last}/${meta.size}")

        if (!body) {
            return call.respond(
                object : OutgoingContent.NoContent() {
                    override val status = status
                    override val contentType = type
                    override val contentLength = length
                },
            )
        }
        val stream = store.open(hash, offset, length) ?: return fail(call, HttpStatusCode.NotFound, "blob not found")
        call.respondOutputStream(type, status, length) {
            stream.use { it.copyTo(this) }
        }
    }

    /** BUD-06: would `PUT /upload` with these headers be accepted? */
    private suspend fun uploadPreflight(call: ApplicationCall) {
        val hash = call.request.header("X-SHA-256")?.lowercase()
        if (hash != null && !FileBlobStore.isHash(hash)) return fail(call, HttpStatusCode.BadRequest, "X-SHA-256 is not a sha256")
        if (call.request.header("X-Content-Length")?.toLongOrNull() == null) {
            return fail(call, HttpStatusCode.LengthRequired, "X-Content-Length is required")
        }
        authorize(call, BlossomAuthVerifier.VERB_UPLOAD, hash, policy::mayUpload) ?: return
        cors(call)
        call.respond(HttpStatusCode.OK)
    }

    /** `PUT /<sha256>` when [pathHash] is set, else the legacy `PUT /upload`. */
    private suspend fun upload(
        call: ApplicationCall,
        pathHash: HexKey?,
    ) {
        if (call.request.queryParameters.contains("url")) return fail(call, HttpStatusCode.BadRequest, "use POST to mirror")
        val claimed = pathHash ?: call.request.header("X-SHA-256")?.lowercase()
        if (claimed != null && !FileBlobStore.isHash(claimed)) return fail(call, HttpStatusCode.BadRequest, "X-SHA-256 is not a sha256")
        // The token must name the blob. A legacy upload without X-SHA-256 is checked once hashed.
        val signer = authorize(call, BlossomAuthVerifier.VERB_UPLOAD, claimed, policy::mayUpload) ?: return
        val type = call.request.header(HttpHeaders.ContentType)?.takeUnless { it.isBlank() } ?: FileBlobStore.DEFAULT_TYPE
        val stream = call.receiveChannel().toInputStream()
        store(call, stream, claimed, type, signer, verifyNamed = claimed == null)
    }

    private suspend fun store(
        call: ApplicationCall,
        stream: InputStream,
        expected: HexKey?,
        type: String,
        signer: HexKey,
        verifyNamed: Boolean,
    ) {
        val header = call.request.header(HttpHeaders.Authorization)
        // A legacy upload without X-SHA-256 is authorized once hashed: the token must name what arrived.
        val accept: (HexKey) -> Boolean =
            if (verifyNamed) {
                { verifier.verify(header, BlossomAuthVerifier.VERB_UPLOAD, it) is BlossomAuthVerifier.Result.Verified }
            } else {
                { true }
            }
        val result = withContext(Dispatchers.IO) { stream.use { store.write(it, expected, type, signer, TimeUtils.now(), accept) } }
        when (result) {
            is BlobStore.WriteResult.HashMismatch -> {
                fail(call, HttpStatusCode.Conflict, "body hashes to ${result.actual}")
            }

            is BlobStore.WriteResult.Refused -> {
                fail(call, HttpStatusCode.Unauthorized, "authorization does not name ${result.actual}")
            }

            is BlobStore.WriteResult.Stored -> {
                cors(call)
                call.respondText(descriptor(result.meta), ContentType.Application.Json, if (result.created) HttpStatusCode.Created else HttpStatusCode.OK)
            }
        }
    }

    /** BUD-04: `{"url": "..."}`. The hash comes from the token's `x` tag. */
    private suspend fun mirrorJson(call: ApplicationCall) {
        val text = call.receiveChannel().toInputStream().use { withContext(Dispatchers.IO) { it.readNBytes(MAX_MIRROR_BODY).decodeToString() } }
        val url =
            runCatching {
                Json
                    .parseToJsonElement(text)
                    .jsonObject["url"]
                    ?.jsonPrimitive
                    ?.content
            }.getOrNull()
                ?: return fail(call, HttpStatusCode.BadRequest, "body must be {\"url\": ...}")
        val verified = verifier.verify(call.request.header(HttpHeaders.Authorization), BlossomAuthVerifier.VERB_UPLOAD, null)
        val named =
            (verified as? BlossomAuthVerifier.Result.Verified)
                ?.event
                ?.hashes()
                ?.firstOrNull()
                ?.lowercase()
        val hash =
            named ?: url
                .substringAfterLast('/')
                .substringBefore('.')
                .lowercase()
                .takeIf { FileBlobStore.isHash(it) }
        val signer = authorize(call, BlossomAuthVerifier.VERB_UPLOAD, hash, policy::mayUpload) ?: return
        mirror(call, listOf(url), hash, signer)
    }

    /** BUD-13: one source per line, http(s) or `blossom:`. */
    private suspend fun mirrorLines(
        call: ApplicationCall,
        hash: HexKey,
    ) {
        val signer = authorize(call, BlossomAuthVerifier.VERB_UPLOAD, hash, policy::mayUpload) ?: return
        val text = call.receiveChannel().toInputStream().use { withContext(Dispatchers.IO) { it.readNBytes(MAX_MIRROR_BODY).decodeToString() } }
        val sources = mutableListOf<String>()
        for (line in text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }) {
            if (line.startsWith("blossom:")) {
                val uri = BlossomUri.parse(line) ?: continue
                if (!uri.sha256.equals(hash, ignoreCase = true)) return fail(call, HttpStatusCode.Conflict, "$line is another blob")
                uri.servers.forEach { sources += "${it.trimEnd('/')}/${uri.sha256}" }
            } else if (line.startsWith("https://") || line.startsWith("http://")) {
                sources += line
            }
        }
        if (sources.isEmpty()) return fail(call, HttpStatusCode.BadRequest, "no source to mirror from")
        mirror(call, sources, hash, signer)
    }

    private suspend fun mirror(
        call: ApplicationCall,
        sources: List<String>,
        hash: HexKey?,
        signer: HexKey,
    ) {
        if (hash == null) return fail(call, HttpStatusCode.BadRequest, "the token's x tag must name the blob")
        // Already here: record the new uploader without fetching.
        store.addOwner(hash, signer)?.let { existing ->
            cors(call)
            return call.respondText(descriptor(existing), ContentType.Application.Json, HttpStatusCode.OK)
        }
        var lastError = "no source answered"
        for (source in sources) {
            val fetched = withContext(Dispatchers.IO) { fetcher.fetch(source) }
            when (fetched) {
                is BlobFetcher.Result.Failed -> {
                    lastError = fetched.reason
                }

                is BlobFetcher.Result.Body -> {
                    return fetched.use { store(call, it.stream, hash, it.type ?: FileBlobStore.DEFAULT_TYPE, signer, verifyNamed = false) }
                }
            }
        }
        fail(call, HttpStatusCode.BadGateway, lastError)
    }

    private suspend fun delete(call: ApplicationCall) {
        val hash = blobParam(call) ?: return fail(call, HttpStatusCode.NotFound, "not a blob")
        val signer = authorize(call, BlossomAuthVerifier.VERB_DELETE, hash) { true } ?: return
        if (!store.remove(hash, signer)) return fail(call, HttpStatusCode.NotFound, "you have no such blob")
        cors(call)
        call.respond(HttpStatusCode.NoContent)
    }

    private suspend fun list(call: ApplicationCall) {
        val target = call.parameters["pubkey"].orEmpty().lowercase()
        if (!FileBlobStore.isHash(target)) return fail(call, HttpStatusCode.BadRequest, "not a hex pubkey")
        val header = call.request.header(HttpHeaders.Authorization)
        val requester = (verifier.verify(header, BlossomAuthVerifier.VERB_LIST, null) as? BlossomAuthVerifier.Result.Verified)?.pubkey
        if (!policy.mayList(requester, target)) {
            return fail(call, if (requester == null) HttpStatusCode.Unauthorized else HttpStatusCode.Forbidden, "listing is the owner's")
        }
        val params = call.request.queryParameters
        val since = params["since"]?.toLongOrNull()
        val until = params["until"]?.toLongOrNull()
        val limit = params["limit"]?.toIntOrNull()?.coerceAtLeast(1)
        var blobs = store.list(target).filter { (since == null || it.uploaded >= since) && (until == null || it.uploaded <= until) }
        params["cursor"]?.let { cursor ->
            val at = blobs.indexOfFirst { it.sha256 == cursor }
            if (at >= 0) blobs = blobs.drop(at + 1)
        }
        if (limit != null) blobs = blobs.take(limit)
        cors(call)
        call.respondText(JsonArray(blobs.map { Json.parseToJsonElement(descriptor(it)) }).toString(), ContentType.Application.Json)
    }

    private fun descriptor(meta: BlobMeta): String =
        buildJsonObject {
            put("url", "${publicBase().trimEnd('/')}/${meta.sha256}${extensionFor(meta.type)}")
            put("sha256", meta.sha256)
            put("size", meta.size)
            put("type", meta.type)
            put("uploaded", meta.uploaded)
        }.toString()

    private sealed interface Range {
        data object Unsatisfiable : Range

        data class Slice(
            val first: Long,
            val last: Long,
        ) : Range
    }

    /** One `bytes=a-b`, `a-` or `-n` range; null (send it all) for anything else, as RFC 9110 allows. */
    private fun parseRange(
        header: String,
        size: Long,
    ): Range? {
        if (!header.startsWith("bytes=") || header.contains(',')) return null
        val spec = header.removePrefix("bytes=").trim()
        val start = spec.substringBefore('-').trim()
        val end = spec.substringAfter('-', "").trim()
        if (start.isEmpty()) {
            val suffix = end.toLongOrNull() ?: return null
            if (suffix <= 0) return Range.Unsatisfiable
            return Range.Slice(maxOf(0, size - suffix), size - 1)
        }
        val first = start.toLongOrNull() ?: return null
        val last = if (end.isEmpty()) size - 1 else (end.toLongOrNull() ?: return null).coerceAtMost(size - 1)
        if (first >= size || last < first) return Range.Unsatisfiable
        return Range.Slice(first, last)
    }

    private fun contentType(type: String) =
        try {
            ContentType.parse(type)
        } catch (_: Exception) {
            ContentType.Application.OctetStream
        }

    companion object {
        /** A mirror request's body is a URL or a few lines of them. */
        private const val MAX_MIRROR_BODY = 64 * 1024

        private val EXTENSIONS =
            mapOf(
                "image/jpeg" to "jpg",
                "image/png" to "png",
                "image/gif" to "gif",
                "image/webp" to "webp",
                "image/avif" to "avif",
                "image/heic" to "heic",
                "image/svg+xml" to "svg",
                "video/mp4" to "mp4",
                "video/webm" to "webm",
                "video/quicktime" to "mov",
                "audio/mpeg" to "mp3",
                "audio/mp4" to "m4a",
                "audio/ogg" to "ogg",
                "audio/wav" to "wav",
                "audio/webm" to "weba",
                "application/pdf" to "pdf",
                "application/json" to "json",
                "text/plain" to "txt",
            )

        /** BUD-02: a descriptor's url carries an extension. */
        fun extensionFor(type: String): String {
            val bare = type.substringBefore(';').trim().lowercase()
            return "." + (EXTENSIONS[bare] ?: bare.substringAfter('/', "").takeIf { it.matches(Regex("[a-z0-9]{1,8}")) } ?: "bin")
        }
    }
}
