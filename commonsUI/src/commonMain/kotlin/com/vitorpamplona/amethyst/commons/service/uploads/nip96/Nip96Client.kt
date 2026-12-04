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
package com.vitorpamplona.amethyst.commons.service.uploads.nip96

import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.failed_to_delete_with_message
import com.vitorpamplona.amethyst.commons.resources.failed_to_upload_to_server_with_message
import com.vitorpamplona.amethyst.commons.service.HttpStatusMessages
import com.vitorpamplona.amethyst.commons.service.uploads.AVIF_EXTENSION
import com.vitorpamplona.amethyst.commons.service.uploads.AVIF_MIME
import com.vitorpamplona.amethyst.commons.service.uploads.MediaUploadResult
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.nip01Core.core.JsonMapper
import com.vitorpamplona.quartz.nip01Core.kotlinSerialization.stringOrNull
import com.vitorpamplona.quartz.nip36SensitiveContent.ContentWarningTag
import com.vitorpamplona.quartz.nip94FileMetadata.tags.DimensionTag
import com.vitorpamplona.quartz.nip96FileStorage.actions.DeleteResult
import com.vitorpamplona.quartz.nip96FileStorage.actions.PartialEvent
import com.vitorpamplona.quartz.nip96FileStorage.actions.UploadResult
import com.vitorpamplona.quartz.nip96FileStorage.info.ServerInfo
import com.vitorpamplona.quartz.nip96FileStorage.info.ServerInfoParser
import com.vitorpamplona.quartz.nip98HttpAuth.HTTPAuthorizationEvent
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** A response from a NIP-96 server: its status and body. */
class Nip96HttpResponse(
    val status: Int,
    val body: String,
) {
    val isSuccessful get() = status in 200..299
}

/**
 * The HTTP a [Nip96Client] needs, over the platform's client: OkHttp on Android and the desktop,
 * Ktor on iOS. [Body] is how the platform hands over the file (a stream it can reopen on a retry,
 * or bytes). Each call picks its client by URL, so a Tor-routed server goes through Tor.
 */
interface Nip96HttpTransport<Body> {
    suspend fun get(
        url: String,
        accept: String? = null,
    ): Nip96HttpResponse

    /**
     * A `multipart/form-data` POST of [fields] and then the file as the `file` part, named
     * [fileName], typed [contentType] and [length] bytes long. [onUploadProgress] follows the bytes
     * sent, where the platform reports them.
     */
    suspend fun postMultipart(
        url: String,
        authorization: String?,
        fields: List<Pair<String, String>>,
        fileName: String,
        contentType: String?,
        length: Long,
        body: Body,
        onUploadProgress: ((bytesWritten: Long, totalBytes: Long) -> Unit)?,
    ): Nip96HttpResponse

    suspend fun delete(
        url: String,
        authorization: String?,
    ): Nip96HttpResponse
}

/**
 * NIP-96 HTTP file storage, the same on every platform: the server's `nip96.json`, a multipart
 * upload (waiting on the server's processing URL when it has one) and delete. Failures throw with
 * a message the user can read, naming the server.
 */
class Nip96Client<Body>(
    private val transport: Nip96HttpTransport<Body>,
    /** How often [waitProcessing] asks the server how far along it is. */
    private val pollIntervalMs: Long = 500,
) {
    private val parser = ServerInfoParser()

    /** The server's `/.well-known/nostr/nip96.json`, where its API lives. */
    suspend fun loadServerInfo(baseUrl: String): ServerInfo {
        val response =
            try {
                transport.get(parser.assembleUrl(baseUrl), accept = "application/nostr+json")
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e("RelayInfoFail", "Resulting Message from $baseUrl", e)
                throw e
            }
        if (!response.isSuccessful) throw Exception("Resulting Message from $baseUrl is an error: ${response.status}")
        return parser.parse(baseUrl, response.body)
    }

    /**
     * Uploads [body], [length] bytes of [contentType], to [server]. [onUploadProgress] follows the
     * bytes sent; [onProgress] follows the server's processing of the file afterwards, when it
     * reports any. [extensionFor] lets a platform name the file's extension before the built-in table.
     */
    suspend fun upload(
        body: Body,
        length: Long,
        contentType: String?,
        alt: String?,
        sensitiveContent: String?,
        server: ServerInfo,
        onProgress: (percentage: Float) -> Unit,
        httpAuth: suspend (String, String, ByteArray?) -> HTTPAuthorizationEvent?,
        extensionFor: (mimeType: String) -> String? = { null },
        onUploadProgress: ((bytesWritten: Long, totalBytes: Long) -> Unit)? = null,
    ): MediaUploadResult {
        val fileName = RandomInstance.randomChars(16)
        val extension = contentType?.let { extensionFor(it) ?: fallbackExtensionForMimeType(it) } ?: ""

        val fields =
            buildList {
                add("expiration" to "")
                add("size" to length.toString())
                alt?.ifBlank { null }?.let { add("alt" to it) }
                sensitiveContent?.let { add(ContentWarningTag.TAG_NAME to it) }
                contentType?.let { add("content_type" to it) }
            }

        val authorization = httpAuth(server.apiUrl, "POST", null)?.toAuthToken()
        val response = transport.postMultipart(server.apiUrl, authorization, fields, withExtension(fileName, extension), contentType, length, body, onUploadProgress)

        if (!response.isSuccessful) throw uploadFailure(server, response)

        val result = JsonMapper.fromJson<UploadResult>(response.body)
        return if (!result.processingUrl.isNullOrBlank()) {
            waitProcessing(result, onProgress)
        } else if (result.status == "success") {
            val event = result.nip94Event ?: throw RuntimeException(loadStringRes(Res.string.failed_to_upload_to_server_with_message, server.apiUrl.displayUrl(), result.message.orEmpty()))
            convertToMediaResult(event)
        } else {
            throw RuntimeException(loadStringRes(Res.string.failed_to_upload_to_server_with_message, server.apiUrl.displayUrl(), result.message.orEmpty()))
        }
    }

    private suspend fun uploadFailure(
        server: ServerInfo,
        response: Nip96HttpResponse,
    ): RuntimeException {
        val errorMessage =
            try {
                val tree = Json.parseToJsonElement(response.body) as? JsonObject
                val status = tree?.stringOrNull("status")
                val message = tree?.stringOrNull("message")
                if (status == "error" && message != null) message else null
            } catch (e: Exception) {
                null
            }
        val explanation = HttpStatusMessages.resourceIdFor(response.status)
        val reason =
            when {
                errorMessage != null -> errorMessage
                explanation != null -> loadStringRes(explanation)
                else -> response.status.toString()
            }
        return RuntimeException(loadStringRes(Res.string.failed_to_upload_to_server_with_message, server.apiUrl.displayUrl(), reason))
    }

    /** Deletes the file [hash] (of [contentType]) from [server]; true when the server says it is gone. */
    suspend fun delete(
        hash: String,
        contentType: String?,
        server: ServerInfo,
        httpAuth: suspend (String, String, ByteArray?) -> HTTPAuthorizationEvent?,
        extensionFor: (mimeType: String) -> String? = { null },
    ): Boolean {
        val extension = contentType?.let { extensionFor(it) ?: fallbackExtensionForMimeType(it) } ?: ""
        val authorization = httpAuth(server.apiUrl, "DELETE", null)?.toAuthToken()
        val response = transport.delete(server.apiUrl.removeSuffix("/") + "/" + withExtension(hash, extension), authorization)
        if (response.isSuccessful) return JsonMapper.fromJson<DeleteResult>(response.body).status == "success"

        val explanation = HttpStatusMessages.resourceIdFor(response.status)
        throw if (explanation != null) {
            RuntimeException(loadStringRes(Res.string.failed_to_delete_with_message, loadStringRes(explanation)))
        } else {
            RuntimeException(loadStringRes(Res.string.failed_to_delete_with_message, response.status))
        }
    }

    /**
     * Polls the server's processing URL until it reports 100%. Gives up after
     * [MAX_FAILED_POLLS] polls in a row that fail or [MAX_PROCESSING_POLLS] in all, so a server
     * that errors or stalls forever ends the upload instead of holding it open.
     */
    private suspend fun waitProcessing(
        result: UploadResult,
        onProgress: (percentage: Float) -> Unit,
    ): MediaUploadResult {
        var currentResult = result
        val procUrl = result.processingUrl

        var polls = 0
        var failedPolls = 0
        while (!procUrl.isNullOrBlank() && (currentResult.percentage ?: 100) < 100) {
            if (polls >= MAX_PROCESSING_POLLS || failedPolls >= MAX_FAILED_POLLS) {
                throw RuntimeException("The server did not finish processing the file")
            }
            polls++

            onProgress((currentResult.percentage ?: 100) / 100f)

            val polled =
                try {
                    transport.get(procUrl).takeIf { it.isSuccessful }?.let { JsonMapper.fromJson<UploadResult>(it.body) }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    null
                }

            if (polled != null) {
                currentResult = polled
                failedPolls = 0
            } else {
                failedPolls++
            }

            delay(pollIntervalMs)
        }
        onProgress((currentResult.percentage ?: 100) / 100f)

        val nip94 = currentResult.nip94Event ?: throw RuntimeException("Error waiting for processing. Final result is unavailable")
        return convertToMediaResult(nip94)
    }

    companion object {
        /** Polls in a row that may fail before the upload is given up. */
        const val MAX_FAILED_POLLS = 20

        /** Polls in all: 10 minutes at the default interval, for a long video the server transcodes. */
        const val MAX_PROCESSING_POLLS = 1200

        fun String.displayUrl() = this.removeSuffix("/").removePrefix("https://")

        /** [name] with its [extension], or [name] alone when there is none: never a trailing dot. */
        fun withExtension(
            name: String,
            extension: String,
        ) = if (extension.isEmpty()) name else "$name.$extension"

        /**
         * The extension for [mimeType] when the platform has none. Without one the server gets
         * "name." and echoes it back, which breaks HLS URL rewriting (and some NIP-96 servers reject
         * extension-less uploads).
         */
        fun fallbackExtensionForMimeType(mimeType: String): String? =
            when (mimeType.lowercase()) {
                "application/vnd.apple.mpegurl", "application/x-mpegurl", "audio/x-mpegurl", "audio/mpegurl" -> "m3u8"
                "video/mp2t" -> "ts"
                "video/iso.segment", "video/mp4" -> "mp4"
                "video/webm" -> "webm"
                "video/quicktime" -> "mov"
                "image/jpeg" -> "jpg"
                "image/png" -> "png"
                "image/gif" -> "gif"
                "image/webp" -> "webp"
                "audio/mpeg" -> "mp3"
                "audio/mp4", "audio/aac" -> "m4a"
                "audio/ogg" -> "ogg"
                "audio/wav", "audio/x-wav" -> "wav"
                AVIF_MIME -> AVIF_EXTENSION
                else -> null
            }

        /** What the server's NIP-94 event says about the stored file. */
        fun convertToMediaResult(nip96: PartialEvent): MediaUploadResult {
            fun tag(name: String) =
                nip96.tags
                    ?.firstOrNull { it.size > 1 && it[0] == name }
                    ?.get(1)
                    ?.ifBlank { null }

            return MediaUploadResult(
                // Images don't seem to be ready immediately after upload
                url = nip96.tags?.firstOrNull { it.size > 1 && it[0] == "url" }?.get(1),
                type = tag("m"),
                sha256 = tag("x"),
                dimension = tag("dim")?.let { DimensionTag.parse(it) },
                magnet = tag("magnet"),
            )
        }
    }
}
