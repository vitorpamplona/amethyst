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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.agents.HostTool
import com.vitorpamplona.agents.HostToolResult
import com.vitorpamplona.agents.HostToolServer
import com.vitorpamplona.agents.ImageInput
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.service.http.IRoleBasedHttpClientBuilder
import com.vitorpamplona.amethyst.commons.service.upload.BlossomBlobClient
import com.vitorpamplona.amethyst.commons.viewmodels.BaseAccountViewModel
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKeyAsHexOrNull
import com.vitorpamplona.quartz.nipB7Blossom.BlossomAuthorizationEvent
import com.vitorpamplona.quartz.nipB7Blossom.BlossomUploadResult
import com.vitorpamplona.quartz.utils.Hex
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.coroutines.executeAsync
import java.io.File
import kotlin.io.encoding.Base64

/**
 * Blossom media servers at two levels, for the assistant.
 *
 * High level, the BUD calls the app's own media screens make, on each server's own HTTP client
 * (Tor, pooling): [LIST] a user's blobs (BUD-02), [CHECK] which servers hold a blob (BUD-01
 * HEAD), [DOWNLOAD] one and check its hash, [UPLOAD] a file or text as is (BUD-02, no
 * re-encoding), [MIRROR] one between servers (BUD-04) and [DELETE] it (BUD-02).
 *
 * Low level, raw HTTP to any media server: [GET] (or HEAD) any path, and [HTTP] with any method,
 * headers and body. Either can carry a kind 24242 authorization signed with the user's key.
 *
 * Reading runs without asking; uploading, deleting and raw writes ask every time; mirroring a
 * blob that is already public asks once.
 */
class BlossomToolServer(
    private val accountOf: () -> Account,
    private val httpClients: () -> IRoleBasedHttpClientBuilder,
    private val blossomClient: (server: String) -> BlossomBlobClient,
) : HostToolServer,
    ApprovalCards {
    /** On the screen's account and its HTTP clients (Tor, proxies). */
    constructor(
        accountViewModel: BaseAccountViewModel,
        blossomClient: (server: String) -> BlossomBlobClient,
    ) : this({ accountViewModel.account }, { accountViewModel.httpClientBuilder }, blossomClient)

    override val name = NAME
    override val tools = TOOLS

    private val account get() = accountOf()

    override fun alwaysAsks(tool: String): Boolean = tool in ALWAYS_ASK

    override suspend fun call(
        tool: String,
        arguments: JsonObject,
    ): HostToolResult {
        if (tool in SIGNS && !account.isWriteable()) return readOnlyRefusal("Nothing was changed.")
        return try {
            when (tool) {
                LIST -> list(arguments)
                CHECK -> check(arguments)
                DOWNLOAD -> download(arguments)
                UPLOAD -> upload(arguments)
                MIRROR -> mirror(arguments)
                DELETE -> delete(arguments)
                GET -> raw(arguments, readOnly = true)
                HTTP -> raw(arguments, readOnly = false)
                else -> HostToolResult("No tool named $tool", isError = true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "$tool failed", e)
            HostToolResult("$tool failed: ${e.message ?: e::class.simpleName}", isError = true)
        }
    }

    // ---- high level ----

    private suspend fun list(arguments: JsonObject): HostToolResult {
        val servers = serversOf(arguments).let { if (it is Parsed.Problem) return HostToolResult(it.text, isError = true) else (it as Parsed.Ok).value }
        val pubkey =
            arguments
                .string("pubkey")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { decodePublicKeyAsHexOrNull(it) ?: return HostToolResult("$it isn't a public key.", isError = true) }
                ?: account.signer.pubKey
        val mine = pubkey == account.signer.pubKey
        // Some servers only list the owner's blobs to the owner. One token for every server: a
        // remote signer (NIP-46, NIP-55) would otherwise prompt once per server.
        val auth = if (mine && account.isWriteable()) account.createBlossomListAuth("List blobs", servers).toAuthorizationHeader() else null
        val listed =
            coroutineScope {
                servers
                    .map { server -> async { server to runCatchingUnlessCancelled { blossomClient(server).list(server, pubkey, auth) } } }
                    .awaitAll()
            }
        val byHash = LinkedHashMap<HexKey, Pair<BlossomUploadResult, MutableList<String>>>()
        listed.forEach { (server, result) ->
            result.getOrNull()?.forEach { blob ->
                val hash = blob.sha256 ?: return@forEach
                byHash.getOrPut(hash) { blob to mutableListOf() }.second.add(server)
            }
        }
        val text = StringBuilder("Blobs of ${if (mine) "the user" else pubkey}: ${plural(byHash.size, "blob")} on ${plural(servers.size, "server")}.\n")
        listed.forEach { (server, result) ->
            text.append("- $server: ")
            text.append(result.fold({ "${it.size} listed" }, { "couldn't list (${it.message ?: it::class.simpleName}); the server may not support /list" }))
            text.append('\n')
        }
        val rows =
            byHash.values
                .sortedByDescending { it.first.uploaded ?: 0 }
                .map { (blob, on) ->
                    "${blob.sha256} · ${sizeOf(blob.size)} · ${blob.type ?: "unknown type"}" +
                        (blob.uploaded?.let { " · uploaded ${agoOf(it)}" } ?: "") + " · on ${on.size}/${servers.size}" +
                        (blob.url?.let { " · $it" } ?: "")
                }
        RelayToolServer.appendWithinBudget(text, rows, "blobs")
        return HostToolResult(text.toString())
    }

    private suspend fun check(arguments: JsonObject): HostToolResult {
        val hash = hashOf(arguments.string("hash")) ?: return HostToolResult("Give `hash`: the blob's sha256 (64 hex characters) or a link that ends in it.", isError = true)
        val servers = serversOf(arguments).let { if (it is Parsed.Problem) return HostToolResult(it.text, isError = true) else (it as Parsed.Ok).value }
        val results =
            coroutineScope {
                servers.map { server -> async { server to runCatchingUnlessCancelled { blossomClient(server).has(hash, server) } } }.awaitAll()
            }
        val text = StringBuilder("Blob $hash:\n")
        results.forEach { (server, has) ->
            text.append("- $server: ").append(has.fold({ if (it) "has it" else "doesn't have it" }, { "couldn't tell (${it.message ?: it::class.simpleName})" })).append('\n')
        }
        return HostToolResult(text.toString())
    }

    private suspend fun download(arguments: JsonObject): HostToolResult {
        val url =
            arguments.string("url")?.trim()?.takeIf { it.isNotEmpty() }
                ?: run {
                    val hash = hashOf(arguments.string("hash")) ?: return HostToolResult("Give `url`, or `hash` to find it on the user's servers.", isError = true)
                    val servers = serversOf(arguments).let { if (it is Parsed.Problem) return HostToolResult(it.text, isError = true) else (it as Parsed.Ok).value }
                    val holder = firstHolding(hash, servers) ?: return HostToolResult("None of ${servers.joinToString()} has $hash.", isError = true)
                    holder.trimEnd('/') + "/" + hash
                }
        if (!url.startsWith("https://") && !url.startsWith("http://")) return HostToolResult("$url isn't an http(s) link.", isError = true)
        val response = execute(httpClients().okHttpClientForImage(url), Request.Builder().url(url).build(), MAX_DOWNLOAD_BYTES)
        val expected = hashOf(url) ?: hashOf(arguments.string("hash"))
        val actual = response.body?.let { Hex.encode(sha256(it)) }
        val text = StringBuilder("GET $url → ${response.code}\n")
        text.append("Type: ${response.contentType ?: "not given"} · Size: ${response.body?.let { sizeOf(it.size.toLong()) } ?: "nothing"}")
        if (response.truncated) text.append(" (stopped at ${sizeOf(MAX_DOWNLOAD_BYTES.toLong())})")
        text.append('\n')
        if (actual != null && !response.truncated) {
            text.append("sha256: $actual")
            if (expected != null) text.append(if (expected == actual) " (matches the link)" else " (DOESN'T match $expected: the server sent something else)")
            text.append('\n')
        }
        val body = response.body ?: return HostToolResult(text.toString(), isError = response.code !in 200..299)
        val images = mutableListOf<ImageInput>()
        when {
            isText(response.contentType) || looksLikeText(body) -> {
                text.append("Content:\n").append(clip(body.decodeToString(), MAX_TEXT_CHARS))
            }

            response.contentType?.substringBefore(';')?.trim() in IMAGE_TYPES && body.size <= ImageInput.MAX_BYTES && !response.truncated -> {
                images.add(ImageInput(url.substringAfterLast('/').ifBlank { "blob" }, response.contentType!!.substringBefore(';').trim(), Base64.encode(body)))
            }

            else -> {
                text.append("(binary: not shown)")
            }
        }
        return HostToolResult(text.toString(), isError = response.code !in 200..299, images = images)
    }

    private suspend fun upload(arguments: JsonObject): HostToolResult {
        val blob =
            when (val parsed = blobOf(arguments)) {
                is Parsed.Problem -> return HostToolResult(parsed.text, isError = true)
                is Parsed.Ok -> parsed.value ?: return HostToolResult("Give `path` or `text`.", isError = true)
            }
        val servers = serversOf(arguments).let { if (it is Parsed.Problem) return HostToolResult(it.text, isError = true) else (it as Parsed.Ok).value }
        val hash = Hex.encode(sha256(blob.bytes))
        val auth = account.createBlossomUploadAuth(hash, blob.bytes.size.toLong(), "Upload ${blob.name}", servers).toAuthorizationHeader()
        val results =
            coroutineScope {
                servers.map { server -> async { server to runCatchingUnlessCancelled { blossomClient(server).upload(blob.bytes, blob.contentType, server, auth) } } }.awaitAll()
            }
        val text = StringBuilder("Uploaded ${blob.name} (${sizeOf(blob.bytes.size.toLong())}, ${blob.contentType}), sha256 $hash:\n")
        results.forEach { (server, result) ->
            text.append("- $server: ")
            text.append(
                result.fold(
                    { if (it.sha256 != null && it.sha256 != hash) "stored as ${it.sha256} (the server changed it) at ${it.url}" else "stored at ${it.url ?: "$server/$hash"}" },
                    { "failed (${it.message ?: it::class.simpleName})" },
                ),
            )
            text.append('\n')
        }
        return HostToolResult(text.toString(), isError = results.none { it.second.isSuccess })
    }

    private suspend fun mirror(arguments: JsonObject): HostToolResult {
        val hash = hashOf(arguments.string("hash")) ?: hashOf(arguments.string("source_url")) ?: return HostToolResult("Give `hash` (or a `source_url` that ends in it).", isError = true)
        val targets = serversOf(arguments).let { if (it is Parsed.Problem) return HostToolResult(it.text, isError = true) else (it as Parsed.Ok).value }
        val source =
            arguments.string("source_url")?.trim()?.takeIf { it.isNotEmpty() }
                ?: firstHolding(hash, account.blossomServers.flow.value)?.let { it.trimEnd('/') + "/" + hash }
                ?: return HostToolResult("None of the user's servers has $hash: give `source_url`, a link where it can be downloaded.", isError = true)
        val contentType = arguments.string("content_type") ?: DEFAULT_TYPE
        val auth = account.createBlossomUploadAuth(hash, arguments.long("size") ?: 0L, "Mirror $hash", targets).toAuthorizationHeader()
        val results =
            coroutineScope {
                targets.map { server -> async { server to runCatchingUnlessCancelled { blossomClient(server).mirrorOrUpload(source, hash, contentType, server, auth) } } }.awaitAll()
            }
        val text = StringBuilder("Mirrored $hash from $source:\n")
        results.forEach { (server, result) -> text.append("- $server: ").append(result.fold({ "stored at ${it.url ?: "$server/$hash"}" }, { "failed (${it.message ?: it::class.simpleName})" })).append('\n') }
        return HostToolResult(text.toString(), isError = results.none { it.second.isSuccess })
    }

    private suspend fun delete(arguments: JsonObject): HostToolResult {
        val hash = hashOf(arguments.string("hash")) ?: return HostToolResult("Give `hash`: the blob's sha256.", isError = true)
        val servers = serversOf(arguments).let { if (it is Parsed.Problem) return HostToolResult(it.text, isError = true) else (it as Parsed.Ok).value }
        val auth = account.createBlossomDeleteAuth(hash, "Delete blob", servers).toAuthorizationHeader()
        val results =
            coroutineScope {
                servers.map { server -> async { server to runCatchingUnlessCancelled { blossomClient(server).delete(hash, server, auth) } } }.awaitAll()
            }
        val text = StringBuilder("Deleting $hash:\n")
        results.forEach { (server, result) -> text.append("- $server: ").append(result.fold({ if (it) "deleted" else "refused (it may not hold it, or not for this user)" }, { "failed (${it.message ?: it::class.simpleName})" })).append('\n') }
        return HostToolResult(text.toString(), isError = results.none { it.second.getOrNull() == true })
    }

    // ---- low level ----

    private suspend fun raw(
        arguments: JsonObject,
        readOnly: Boolean,
    ): HostToolResult {
        val url = arguments.string("url")?.trim()?.takeIf { it.startsWith("https://") || it.startsWith("http://") } ?: return HostToolResult("Give `url`: the full http(s) address.", isError = true)
        val method = (arguments.string("method") ?: "GET").trim().uppercase()
        if (readOnly && method !in READ_METHODS) return HostToolResult("$GET only sends GET or HEAD; use $HTTP for $method.", isError = true)
        if (method !in METHODS) return HostToolResult("Method must be one of ${METHODS.joinToString()}.", isError = true)

        val builder = Request.Builder().url(url)
        (arguments["headers"] as? JsonObject)?.forEach { (name, value) ->
            val v = (value as? JsonPrimitive)?.content ?: return@forEach
            if (name.equals("Authorization", ignoreCase = true)) return HostToolResult("Set the authorization with `auth`, which signs it with the user's key.", isError = true)
            builder.header(name, v)
        }

        val body =
            if (method in BODY_METHODS) {
                when (val blob = blobOf(arguments, required = false)) {
                    is Parsed.Problem -> return HostToolResult(blob.text, isError = true)
                    is Parsed.Ok -> blob.value
                }
            } else {
                null
            }

        val auth = (arguments["auth"] as? JsonObject)
        if (auth != null) {
            val verb = auth.string("verb")?.trim()?.lowercase() ?: return HostToolResult("`auth` needs a `verb`: get, list, upload, delete or media.", isError = true)
            if (readOnly && verb !in READ_VERBS) return HostToolResult("$GET only signs get or list authorizations; use $HTTP for $verb.", isError = true)
            val hash = hashOf(auth.string("hash")) ?: body?.bytes?.let { Hex.encode(sha256(it)) }?.takeIf { verb in HASHED_VERBS }
            val size =
                auth.long("size") ?: body
                    ?.bytes
                    ?.size
                    ?.toLong()
                    ?.takeIf { verb in HASHED_VERBS }
            val expiresIn = auth.longIn("expiration_seconds", DEFAULT_AUTH_SECONDS, 10L..MAX_AUTH_SECONDS)
            val template =
                BlossomAuthorizationEvent.build(
                    verb = verb,
                    alt = auth.string("alt") ?: "$method $url",
                    hash = hash,
                    size = size,
                    servers = listOf(url),
                    expiration = TimeUtils.now() + expiresIn,
                )
            val signed = account.signer.sign(template)
            builder.header("Authorization", signed.toAuthorizationHeader())
        }

        val requestBody = body?.let { it.bytes.toRequestBody(it.contentType.toMediaTypeOrNull()) } ?: if (method in BODY_METHODS) ByteArray(0).toRequestBody(null) else null
        builder.method(method, requestBody)
        val client = if (readOnly) httpClients().okHttpClientForImage(url) else httpClients().okHttpClientForUploads(url)
        val response = execute(client, builder.build(), MAX_RAW_BYTES)
        val text = StringBuilder("$method $url → ${response.code} ${response.message}\n")
        response.headers.forEach { (name, value) -> text.append("$name: $value\n") }
        val bytes = response.body
        if (bytes != null && bytes.isNotEmpty()) {
            text.append('\n')
            if (isText(response.contentType) || looksLikeText(bytes)) {
                text.append(textOf(bytes))
            } else {
                text.append("(${sizeOf(bytes.size.toLong())} of binary${if (response.truncated) ", cut" else ""}; sha256 ${Hex.encode(sha256(bytes))})")
            }
        }
        return HostToolResult(text.toString(), isError = response.code >= 400)
    }

    // ---- helpers ----

    private class Fetched(
        val code: Int,
        val message: String,
        val contentType: String?,
        val headers: List<Pair<String, String>>,
        val body: ByteArray?,
        val truncated: Boolean,
    )

    private suspend fun execute(
        client: OkHttpClient,
        request: Request,
        maxBytes: Int,
    ): Fetched =
        // executeAsync cancels the call, body read included, when the tool call is stopped.
        client.newCall(request).executeAsync().use { response ->
            withContext(Dispatchers.IO) {
                val source = response.body.source()
                source.request(maxBytes.toLong() + 1)
                val available = source.buffer.size
                val body = if (request.method == "HEAD") null else source.readByteArray(minOf(available, maxBytes.toLong()))
                Fetched(
                    code = response.code,
                    message = response.message,
                    contentType = response.header("Content-Type"),
                    headers = response.headers.map { it.first to it.second },
                    body = body,
                    truncated = available > maxBytes,
                )
            }
        }

    /** The first of [servers] that holds [hash], asking them all at once; null when none does. */
    private suspend fun firstHolding(
        hash: HexKey,
        servers: List<String>,
    ): String? =
        coroutineScope {
            servers
                .map { server -> async { server.takeIf { runCatchingUnlessCancelled { blossomClient(server).has(hash, server) }.getOrNull() == true } } }
                .awaitAll()
                .firstOrNull { it != null }
        }

    private class Blob(
        val name: String,
        val bytes: ByteArray,
        val contentType: String,
    )

    /** The bytes to send: the file at `path`, or `text`; null (when not [required]) for neither. */
    private fun blobOf(
        arguments: JsonObject,
        required: Boolean = true,
    ): Parsed<Blob?> {
        val path = arguments.string("path")?.trim()?.takeIf { it.isNotEmpty() }
        val text = arguments.string("text") ?: arguments.string("body")
        val given = arguments.string("content_type")?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            path != null -> {
                val file = File(path)
                if (!file.isFile) return Parsed.Problem("There is no file at $path.")
                if (file.length() > MAX_UPLOAD_BYTES) return Parsed.Problem("$path is ${sizeOf(file.length())}; at most ${sizeOf(MAX_UPLOAD_BYTES.toLong())} here. The app's upload screen takes larger files.")
                Parsed.Ok(Blob(file.name, file.readBytes(), given ?: typeOfName(file.name)))
            }

            text != null -> {
                Parsed.Ok(Blob("text", text.encodeToByteArray(), given ?: "text/plain; charset=utf-8"))
            }

            required -> {
                Parsed.Problem("Give `path` (a file on this device) or `text` (the content itself).")
            }

            else -> {
                Parsed.Ok(null)
            }
        }
    }

    /** The servers in `servers`, else the user's own Blossom list. */
    private fun serversOf(arguments: JsonObject): Parsed<List<String>> {
        val given =
            when (val value = jsonValueOf(arguments["servers"]) ?: arguments["servers"]) {
                null -> null
                is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.takeIf { s -> s.isNotEmpty() } }
                is JsonPrimitive -> listOf(value.content.trim())
                else -> return Parsed.Problem("Give `servers` as an array of https:// addresses.")
            }
        val servers = (given?.takeIf { it.isNotEmpty() } ?: account.blossomServers.flow.value).map { it.trimEnd('/') }.distinct()
        if (servers.isEmpty()) return Parsed.Problem("The user has no Blossom servers set: give `servers`, or set them with set_media_servers.")
        servers.firstOrNull { !it.startsWith("https://") && !it.startsWith("http://") }?.let { return Parsed.Problem("$it isn't an http(s) address.") }
        if (servers.size > MAX_SERVERS) return Parsed.Problem("At most $MAX_SERVERS servers per call.")
        return Parsed.Ok(servers)
    }

    // ---- approval cards ----

    override fun card(
        tool: String,
        arguments: JsonObject,
    ): ApprovalCard? {
        val servers = (serversOf(arguments) as? Parsed.Ok)?.value?.let(::itemsOf)
        return when (tool) {
            UPLOAD -> {
                val name = arguments.string("path")?.let { File(it).name } ?: arguments.string("text")?.let { snippetOf(it) }
                val bytes =
                    arguments.string("path")?.let { File(it).takeIf { f -> f.isFile }?.length() } ?: arguments
                        .string("text")
                        ?.encodeToByteArray()
                        ?.size
                        ?.toLong()
                if (servers == null || name == null) {
                    null
                } else if (bytes != null) {
                    cardOf(counted(CardCountKey.UPLOAD_SIZED, (bytes + 1023) / 1024, verbatim(name), servers))
                } else {
                    cardOf(phrase(CardKey.UPLOAD, verbatim(name), servers))
                }
            }

            DELETE -> {
                val hash = hashOf(arguments.string("hash")) ?: return null
                servers?.let { cardOf(phrase(CardKey.BLOSSOM_DELETE, verbatim(hash), it)) }
            }

            MIRROR -> {
                val hash = hashOf(arguments.string("hash")) ?: hashOf(arguments.string("source_url")) ?: return null
                servers?.let { cardOf(phrase(CardKey.BLOSSOM_MIRROR, verbatim(hash), it)) }
            }

            HTTP -> {
                val url = arguments.string("url") ?: return null
                val method = (arguments.string("method") ?: "GET").uppercase()
                val verb = (arguments["auth"] as? JsonObject)?.string("verb")
                cardOf(
                    phrase(CardKey.BLOSSOM_REQUEST, verbatim(method), verbatim(url)),
                    verb?.let { phrase(CardKey.BLOSSOM_REQUEST_SIGNED, verbatim(it)) },
                    (arguments.string("text") ?: arguments.string("body"))?.let { phrase(CardKey.EVENT_CONTENT, quoted(snippetOf(it))) },
                    arguments.string("path")?.let { phrase(CardKey.EVENT_CONTENT, verbatim(it)) },
                )
            }

            else -> {
                null
            }
        }
    }

    companion object {
        const val NAME = "amethyst-blossom"
        const val LIST = "blossom_list"
        const val CHECK = "blossom_check"
        const val DOWNLOAD = "blossom_download"
        const val UPLOAD = "blossom_upload"
        const val MIRROR = "blossom_mirror"
        const val DELETE = "blossom_delete"
        const val GET = "blossom_get"
        const val HTTP = "blossom_http"

        private const val TAG = "BlossomToolServer"

        /** Publishing a file, removing one, or any raw write signed as the user. */
        val ALWAYS_ASK = setOf(UPLOAD, DELETE, HTTP)

        /** The calls that sign with the user's key (a list or get token is signed only for the user's own reads). */
        private val SIGNS = ALWAYS_ASK + MIRROR

        val READ_ONLY_TOOLS = listOf(LIST, CHECK, DOWNLOAD, GET)

        private val READ_METHODS = setOf("GET", "HEAD")
        private val METHODS = setOf("GET", "HEAD", "PUT", "POST", "DELETE", "PATCH", "OPTIONS")
        private val BODY_METHODS = setOf("PUT", "POST", "PATCH")
        private val READ_VERBS = setOf("get", "list")
        private val HASHED_VERBS = setOf("upload", "media", "delete", "get")
        private val IMAGE_TYPES = setOf("image/png", "image/jpeg", "image/gif", "image/webp")
        private val TEXT_TYPES = setOf("application/json", "application/xml", "application/javascript", "application/x-ndjson", "image/svg+xml")

        private const val DEFAULT_TYPE = "application/octet-stream"
        private const val MAX_SERVERS = 20
        private const val MAX_DOWNLOAD_BYTES = 20 * 1024 * 1024
        private const val MAX_RAW_BYTES = 2 * 1024 * 1024
        private const val MAX_UPLOAD_BYTES = 100 * 1024 * 1024
        private const val MAX_TEXT_CHARS = 30_000
        private const val DEFAULT_AUTH_SECONDS = 300L
        private const val MAX_AUTH_SECONDS = 86_400L

        private val HASH = Regex("([0-9a-fA-F]{64})")

        /** A sha256 given as itself or as the last one in a link (`https://server/<sha256>.png`). */
        internal fun hashOf(text: String?): HexKey? =
            text
                ?.trim()
                ?.let { HASH.findAll(it).lastOrNull()?.value }
                ?.lowercase()

        internal fun sizeOf(bytes: Long?): String =
            when {
                bytes == null -> "unknown size"
                bytes < 1024 -> "$bytes B"
                bytes < 1024 * 1024 -> "${bytes / 1024} KB"
                else -> "${"%.1f".format(bytes / (1024.0 * 1024.0))} MB"
            }

        /** The start of [bytes] as text, decoding only what is shown: a 20 MB log isn't decoded whole. */
        private fun textOf(bytes: ByteArray): String {
            // UTF-8 takes at most 4 bytes a character.
            val head = if (bytes.size > MAX_TEXT_CHARS * 4) bytes.copyOf(MAX_TEXT_CHARS * 4) else bytes
            val text = clip(head.decodeToString(), MAX_TEXT_CHARS)
            return if (head.size < bytes.size) "$text\n(cut: ${sizeOf(bytes.size.toLong())} in all)" else text
        }

        private fun isText(contentType: String?): Boolean {
            val type = contentType?.substringBefore(';')?.trim()?.lowercase() ?: return false
            return type.startsWith("text/") || type in TEXT_TYPES || type.endsWith("+json")
        }

        /** Whether [bytes] read as UTF-8 text with no control characters but whitespace. */
        private fun looksLikeText(bytes: ByteArray): Boolean {
            val sample = bytes.copyOf(minOf(bytes.size, 4096))
            if (sample.isEmpty()) return false
            val decoded = sample.decodeToString()
            return '�' !in decoded.dropLast(4) && decoded.none { it.code < 32 && it !in "\n\r\t" }
        }

        private fun typeOfName(name: String): String =
            when (name.substringAfterLast('.', "").lowercase()) {
                "png" -> "image/png"
                "jpg", "jpeg" -> "image/jpeg"
                "gif" -> "image/gif"
                "webp" -> "image/webp"
                "svg" -> "image/svg+xml"
                "mp4" -> "video/mp4"
                "webm" -> "video/webm"
                "mp3" -> "audio/mpeg"
                "ogg" -> "audio/ogg"
                "pdf" -> "application/pdf"
                "json" -> "application/json"
                "txt", "md" -> "text/plain; charset=utf-8"
                "html", "htm" -> "text/html; charset=utf-8"
                else -> DEFAULT_TYPE
            }

        private inline fun <T> runCatchingUnlessCancelled(block: () -> T): Result<T> =
            try {
                Result.success(block())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }

        private const val SERVERS_SCHEMA = """"servers":{"type":"array","items":{"type":"string"},"description":"Blossom server addresses (https://...); the user's own list when left out"}"""
        private const val HASH_SCHEMA = """"hash":{"type":"string","description":"The blob's sha256 (64 hex), or a link ending in it"}"""
        private const val BODY_SCHEMA =
            """"path":{"type":"string","description":"A file on this device to send"},"text":{"type":"string","description":"Or the content itself, as text"},"content_type":{"type":"string","description":"Its MIME type (guessed from the file name when left out)"}"""

        private fun schema(json: String) = Json.parseToJsonElement(json).jsonObject

        val TOOLS =
            listOf(
                HostTool(
                    LIST,
                    "Lists the blobs a user has on Blossom media servers (BUD-02 /list): hash, size, type, upload time, link, and on how many of the " +
                        "servers each one is. The user's own blobs on their own servers when left out.",
                    schema("""{"type":"object","properties":{$SERVERS_SCHEMA,"pubkey":{"type":"string","description":"Whose blobs (npub or hex); the user's when left out"}}}"""),
                ),
                HostTool(
                    CHECK,
                    "Asks Blossom servers whether they hold a blob (BUD-01 HEAD), each on its own.",
                    schema("""{"type":"object","properties":{$HASH_SCHEMA,$SERVERS_SCHEMA},"required":["hash"]}"""),
                ),
                HostTool(
                    DOWNLOAD,
                    "Downloads a blob by link (or by hash, from whichever of the servers holds it), checks its sha256 against the link, and shows it: " +
                        "text as text, an image as a picture you can see, anything else as its size and type. Up to 20 MB.",
                    schema("""{"type":"object","properties":{"url":{"type":"string"},$HASH_SCHEMA,$SERVERS_SCHEMA}}"""),
                ),
                HostTool(
                    UPLOAD,
                    "Uploads a file from this device, or text, to Blossom servers exactly as it is (BUD-02, no re-encoding), signed with the user's " +
                        "key, and returns each server's link. To all of the user's servers when `servers` is left out. Anyone with a link can see it. " +
                        "The user approves each one. For a picture in a post, upload_file compresses it the way the app does.",
                    schema("""{"type":"object","properties":{$BODY_SCHEMA,$SERVERS_SCHEMA}}"""),
                ),
                HostTool(
                    MIRROR,
                    "Copies a blob to Blossom servers (BUD-04 /mirror, or download and upload where a server lacks it), from `source_url` or else " +
                        "from whichever of the user's servers holds it. To all of the user's servers when `servers` is left out.",
                    schema("""{"type":"object","properties":{$HASH_SCHEMA,"source_url":{"type":"string"},"content_type":{"type":"string"},"size":{"type":"integer"},$SERVERS_SCHEMA}}"""),
                ),
                HostTool(
                    DELETE,
                    "Deletes one of the user's blobs from Blossom servers (BUD-02), signed with the user's key. From all of the user's servers when " +
                        "`servers` is left out. Notes that link to it stop showing it. The user approves each one.",
                    schema("""{"type":"object","properties":{$HASH_SCHEMA,$SERVERS_SCHEMA},"required":["hash"]}"""),
                ),
                HostTool(
                    GET,
                    "Raw GET or HEAD to any media server address, returning status, headers and body (text, or the size and hash of binary). " +
                        "`auth` adds a kind 24242 authorization signed with the user's key, for verb get or list. For probing servers and " +
                        "endpoints the other tools don't cover.",
                    schema(
                        """{"type":"object","properties":{"url":{"type":"string"},"method":{"type":"string","enum":["GET","HEAD"]},"headers":{"type":"object","additionalProperties":{"type":"string"}},"auth":{"type":"object","properties":{"verb":{"type":"string","enum":["get","list"]},"hash":{"type":"string"},"expiration_seconds":{"type":"integer"}}}},"required":["url"]}""",
                    ),
                ),
                HostTool(
                    HTTP,
                    "Raw HTTP request with any method to a media server (PUT /upload, PUT /mirror, PUT /media, PUT /report, DELETE /<sha256>, " +
                        "HEAD /upload preflight...), with headers and a body from `path` or `text`. `auth` adds a kind 24242 authorization signed " +
                        "with the user's key: give its verb, and its hash and size unless they are the body's. The user approves each one.",
                    schema(
                        """{"type":"object","properties":{"url":{"type":"string"},"method":{"type":"string"},"headers":{"type":"object","additionalProperties":{"type":"string"}},$BODY_SCHEMA,"auth":{"type":"object","properties":{"verb":{"type":"string","description":"upload, media, delete, get or list"},"hash":{"type":"string"},"size":{"type":"integer"},"expiration_seconds":{"type":"integer","description":"Default 300"},"alt":{"type":"string"}},"required":["verb"]}},"required":["url","method"]}""",
                    ),
                ),
            )

        val SPEC =
            AssistantToolSpec(
                name = NAME,
                tools = TOOLS,
                readOnly = READ_ONLY_TOOLS,
                alwaysAsk = ALWAYS_ASK,
                brief =
                    "You can work with Blossom media servers directly (amethyst-blossom): list, check, download, upload, mirror and delete blobs " +
                        "on the user's servers or any others, and for anything else send raw HTTP (blossom_get, blossom_http) with an " +
                        "authorization signed by the user.",
            )
    }
}
