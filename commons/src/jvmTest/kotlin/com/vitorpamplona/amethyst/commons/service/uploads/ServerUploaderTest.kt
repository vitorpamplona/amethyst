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
import com.vitorpamplona.amethyst.commons.notices.UploadNotice
import com.vitorpamplona.amethyst.commons.service.http.HttpBody
import com.vitorpamplona.amethyst.commons.service.http.HttpPort
import com.vitorpamplona.amethyst.commons.service.http.HttpRequest
import com.vitorpamplona.amethyst.commons.service.http.HttpResponse
import com.vitorpamplona.amethyst.commons.service.http.HttpResponseBody
import com.vitorpamplona.amethyst.commons.service.upload.BlossomClient
import com.vitorpamplona.amethyst.commons.service.upload.blossom.BlossomUploadMirror
import com.vitorpamplona.crypto.SymmetricCipher
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip94FileMetadata.tags.DimensionTag
import com.vitorpamplona.quartz.nip98HttpAuth.HTTPAuthorizationEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import okio.buffer
import okio.use
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The shared upload orchestration against fake Blossom and NIP-96 servers behind a fake
 * [HttpPort]: what Android, iOS, desktop and amy now all run.
 */
class ServerUploaderTest {
    private val signer = NostrSignerInternal(KeyPair())
    private val bytes = "a picture, as far as this test cares".encodeToByteArray()
    private val hash = sha256(bytes).toHexKey()
    private val localDim = DimensionTag(40, 30)

    private fun blob() = UploadBlob.of(bytes, "image/png", PreviewHashes(dim = localDim), "pic.png")

    private val a = ServerName("A", "https://a.example")
    private val b = ServerName("B", "https://b.example")
    private val c = ServerName("C", "https://c.example")

    /** One fake Blossom server: what it does with an upload, and what it serves. */
    private class Host(
        var onUpload: (Req) -> Resp? = { null },
        var head: Boolean = true,
        /** Reads need a login. */
        var private: Boolean = false,
    ) {
        val blobs = mutableMapOf<String, ByteArray>()
    }

    class Req(
        val method: String,
        val url: String,
        val headers: List<Pair<String, String>>,
        val body: ByteArray?,
    ) {
        val path get() = url.substringAfter("://").substringAfter('/', "").let { "/$it" }
        val host get() = url.substringAfter("://").substringBefore('/')

        fun header(name: String) = headers.firstOrNull { it.first.equals(name, ignoreCase = true) }?.second
    }

    class Resp(
        val status: Int,
        val headers: Map<String, String> = emptyMap(),
        val body: ByteArray = ByteArray(0),
    )

    private inner class FakeServers : HttpPort {
        val hosts = mutableMapOf<String, Host>()
        val requests = mutableListOf<Req>()

        fun host(server: ServerName) = hosts.getOrPut(server.baseUrl.substringAfter("://")) { Host() }

        override suspend fun <T> execute(
            request: HttpRequest,
            read: suspend (HttpResponse) -> T,
        ): T {
            val body = request.body?.let { it.openCounting().buffer().use { source -> source.readByteArray() } }
            val req = Req(request.method, request.url, request.headers, body)
            requests += req
            val resp = answer(req)
            return read(
                HttpResponse(
                    resp.status,
                    { name ->
                        resp.headers.entries
                            .firstOrNull { it.key.equals(name, ignoreCase = true) }
                            ?.value
                    },
                    object : HttpResponseBody {
                        override suspend fun bytes() = resp.body

                        override suspend fun readChunks(onChunk: (buffer: ByteArray, count: Int) -> Unit): Long {
                            if (resp.body.isNotEmpty()) onChunk(resp.body, resp.body.size)
                            return resp.body.size.toLong()
                        }
                    },
                ),
            )
        }

        private fun answer(req: Req): Resp {
            val host = hosts.getOrPut(req.host) { Host() }
            val base = "https://${req.host}"
            return when {
                req.method == "PUT" && (req.path == "/upload" || req.path == "/media") -> {
                    host.onUpload(req) ?: run {
                        val sent = req.body!!
                        val stored = if (req.path == "/media") sent + "optimized".encodeToByteArray() else sent
                        val storedHash = sha256(stored).toHexKey()
                        host.blobs[storedHash] = stored
                        Resp(200, body = descriptor(base, storedHash, stored.size, req.header("Content-Type")))
                    }
                }

                req.method == "PUT" && req.path == "/mirror" -> {
                    val source = Regex("\"url\":\"([^\"]+)\"").find(req.body!!.decodeToString())!!.groupValues[1]
                    val from = hosts[source.substringAfter("://").substringBefore('/')]!!
                    val blobHash = source.substringAfterLast('/').substringBefore('.')
                    host.blobs[blobHash] = from.blobs[blobHash]!!
                    Resp(200, body = descriptor(base, blobHash, host.blobs[blobHash]!!.size, null))
                }

                host.private && req.method in setOf("GET", "HEAD") && req.header("Authorization") == null -> {
                    Resp(401)
                }

                req.method == "HEAD" -> {
                    val stored = host.blobs[req.path.removePrefix("/").substringBefore('.')]
                    when {
                        !host.head -> Resp(405)
                        stored == null -> Resp(404)
                        else -> Resp(200, mapOf("Content-Length" to stored.size.toString()))
                    }
                }

                req.method == "GET" -> {
                    host.blobs[req.path.removePrefix("/").substringBefore('.')]?.let { Resp(200, mapOf("Content-Type" to "image/png"), it) } ?: Resp(404)
                }

                else -> {
                    Resp(400)
                }
            }
        }

        private fun descriptor(
            base: String,
            blobHash: String,
            size: Int,
            type: String?,
        ) = """{"url":"$base/$blobHash","sha256":"$blobHash","size":$size${type?.let { ",\"type\":\"$it\"" } ?: ""}}""".encodeToByteArray()
    }

    private class Account(
        override val signer: NostrSigner,
        override val offeredServers: List<ServerName> = emptyList(),
        override val mirrorServers: List<String> = emptyList(),
        override val optimizeMedia: Boolean = false,
        override val mirrorUploads: Boolean = false,
        override val mirrorScope: CoroutineScope? = null,
    ) : UploadAccount

    private fun uploader(
        servers: FakeServers,
        nip96: Nip96Port? = null,
        describe: (ByteArray) -> PreviewHashes? = { null },
        verifyNip96Served: Boolean = true,
        onPrivateRead: ((Int) -> Unit)? = null,
    ) = ServerUploader(
        blossomFor = { BlossomClient(servers) },
        nip96 = nip96,
        describeImage = { served, _ -> describe(served) },
        servedAttempts = 2,
        servedRetryMs = 0,
        verifyNip96Served = verifyNip96Served,
        contentDigest = onPrivateRead != null,
        onPrivateRead = onPrivateRead,
    )

    /** A NIP-96 server that took the upload and answers with [result]. */
    private fun nip96Answering(result: MediaUploadResult) =
        object : Nip96Port {
            override suspend fun upload(
                blob: UploadBlob,
                alt: String?,
                sensitiveContent: String?,
                serverBaseUrl: String,
                httpAuth: suspend (url: String, method: String, body: ByteArray?) -> HTTPAuthorizationEvent?,
                onUploadProgress: (bytesWritten: Long, totalBytes: Long) -> Unit,
                onProcessing: (percentage: Float) -> Unit,
            ) = result
        }

    private fun UploadingState.UploadingFinalState.server(): UploadOrchestrator.OrchestratorResult.ServerResult {
        assertIs<UploadingState.Finished>(this, "expected a finished upload, got ${(this as? UploadingState.Error)?.let { "${it.error} ${it.params.toList()}" }}")
        return result as UploadOrchestrator.OrchestratorResult.ServerResult
    }

    private fun authEvent(header: String?): Event = Event.fromJson(Base64.decode(header!!.removePrefix("Nostr ")).decodeToString())

    @Test
    fun anExactUploadIsConfirmedWithAHead() =
        runTest {
            val servers = FakeServers()
            val progress = UploadOrchestrator()
            val result = uploader(servers).upload(progress, blob(), a, Account(signer, listOf(a, b))).server()

            assertEquals("https://a.example/$hash", result.url)
            assertEquals(hash, result.fileHeader.hash)
            assertEquals(bytes.size, result.fileHeader.size)
            assertEquals(40, result.fileHeader.dim?.width)
            assertEquals(listOf("PUT /upload", "HEAD /$hash"), servers.requests.map { "${it.method} ${it.path}" })
            // The hash goes up front, for servers that bind the body to the token before reading it.
            assertEquals(hash, servers.requests.first().header("X-SHA-256"))
            assertIs<UploadingState.Finished>(progress.progressState.value)
            assertTrue(result.notices.isEmpty())
        }

    @Test
    fun aRefusalFallsBackToTheNextServerWithTheSameToken() =
        runTest {
            val servers = FakeServers()
            servers.host(a).onUpload = { Resp(415, mapOf("X-Reason" to "no PNGs here")) }
            val result = uploader(servers).upload(UploadOrchestrator(), blob(), a, Account(signer, listOf(a, b, c))).server()

            assertEquals("https://b.example/$hash", result.url)
            val notice = assertIs<UploadNotice.UploadedToAnotherServer>(result.notices.single())
            assertEquals("a.example", notice.chosenServer)
            assertEquals("b.example", notice.usedServer)
            assertTrue(notice.reason!!.contains("no PNGs here"), notice.reason)
            val puts = servers.requests.filter { it.method == "PUT" }
            assertEquals(2, puts.size)
            // Signed once: both servers got the same token.
            assertEquals(puts[0].header("Authorization"), puts[1].header("Authorization"))
            assertNull(servers.requests.firstOrNull { it.host == "c.example" })
        }

    @Test
    fun whenEveryServerFailsTheChosenServersErrorIsShown() =
        runTest {
            val servers = FakeServers()
            servers.host(a).onUpload = { Resp(500, mapOf("X-Reason" to "a is down")) }
            servers.host(b).onUpload = { Resp(500, mapOf("X-Reason" to "b is down")) }
            val progress = UploadOrchestrator()
            val state = uploader(servers).upload(progress, blob(), a, Account(signer, listOf(a, b)))

            val error = assertIs<UploadingState.Error>(state)
            assertEquals(UploadError.FAILED_TO_UPLOAD_MEDIA, error.error)
            assertTrue(error.params.single().contains("a is down"), error.params.single())
            assertIs<UploadingState.Error>(progress.progressState.value)
        }

    @Test
    fun aReadOnlySignerStopsTheFallback() =
        runTest {
            val servers = FakeServers()
            val readOnly = NostrSignerInternal(KeyPair(pubKey = signer.keyPair.pubKey))
            val state = uploader(servers).upload(UploadOrchestrator(), blob(), a, Account(readOnly, listOf(a, b)))

            assertEquals(UploadError.LOGIN_WITH_PRIVATE_KEY, assertIs<UploadingState.Error>(state).error)
            assertTrue(servers.requests.isEmpty(), "no server is asked without a token")
        }

    @Test
    fun aRefusedUploadOfABlobTheServerHoldsIsStored() =
        runTest {
            val servers = FakeServers()
            servers.host(a).blobs[hash] = bytes
            servers.host(a).onUpload = { Resp(409, mapOf("X-Reason" to "Blob already exists.")) }
            val result = uploader(servers).upload(UploadOrchestrator(), blob(), a, Account(signer, listOf(a, b))).server()

            assertEquals("https://a.example/$hash", result.url)
            assertTrue(result.notices.isEmpty())
        }

    @Test
    fun aServerServingOtherBytesFails() =
        runTest {
            val servers = FakeServers()
            val host = servers.host(a)
            host.head = false
            // It says it stored our hash, then serves something else under it.
            host.onUpload = {
                host.blobs[hash] = "something else".encodeToByteArray()
                Resp(200, body = """{"url":"https://a.example/$hash","sha256":"$hash","size":${bytes.size}}""".encodeToByteArray())
            }
            val state = uploader(servers).upload(UploadOrchestrator(), blob(), a, Account(signer))

            val error = assertIs<UploadingState.Error>(state)
            assertEquals(UploadError.SERVER_RETURNED_DIFFERENT_FILE, error.error)
            assertEquals("a.example", error.params.single())
        }

    @Test
    fun aServerWhoseHeadNamesAnotherSizeFails() =
        runTest {
            val servers = FakeServers()
            val host = servers.host(a)
            host.onUpload = {
                host.blobs[hash] = bytes + bytes
                Resp(200, body = """{"url":"https://a.example/$hash","sha256":"$hash"}""".encodeToByteArray())
            }
            val state = uploader(servers).upload(UploadOrchestrator(), blob(), a, Account(signer))
            assertEquals(UploadError.SERVER_RETURNED_DIFFERENT_FILE, assertIs<UploadingState.Error>(state).error)
        }

    @Test
    fun anIdenticalCopyOfTheSameSizeIsLinked() =
        runTest {
            val servers = FakeServers()
            val copy = "the server's own copy of this picture".encodeToByteArray()
            val copyHash = sha256(copy).toHexKey()
            servers.host(a).blobs[copyHash] = copy
            servers.host(a).onUpload = { Resp(409, mapOf("X-Identical-Media" to copyHash)) }
            val result = uploader(servers, describe = { PreviewHashes(dim = DimensionTag(40, 30)) }).upload(UploadOrchestrator(), blob(), a, Account(signer, listOf(a, b))).server()

            assertEquals("https://a.example/$copyHash.png", result.url)
            assertEquals(copyHash, result.fileHeader.hash)
            assertEquals(copy.size, result.fileHeader.size)
            assertNull(servers.requests.firstOrNull { it.host == "b.example" }, "the chosen server's copy is used, no fallback")
        }

    @Test
    fun anIdenticalCopyOfAnotherSizeIsNotThisPicture() =
        runTest {
            val servers = FakeServers()
            val copy = "a picture the server thinks is the same".encodeToByteArray()
            val copyHash = sha256(copy).toHexKey()
            servers.host(a).blobs[copyHash] = copy
            servers.host(a).onUpload = { Resp(409, mapOf("X-Identical-Media" to copyHash)) }
            // Only one server: the error is the copy's.
            val state = uploader(servers, describe = { PreviewHashes(dim = DimensionTag(400, 300)) }).upload(UploadOrchestrator(), blob(), a, Account(signer))
            assertEquals(UploadError.FAILED_TO_UPLOAD_MEDIA, assertIs<UploadingState.Error>(state).error)
        }

    @Test
    fun anOptimizedUploadIsDescribedFromWhatIsServed() =
        runTest {
            val servers = FakeServers()
            val optimizedDim = DimensionTag(20, 15)
            val result = uploader(servers, describe = { PreviewHashes(dim = optimizedDim) }).upload(UploadOrchestrator(), blob(), a, Account(signer, optimizeMedia = true)).server()

            val optimized = bytes + "optimized".encodeToByteArray()
            assertEquals(sha256(optimized).toHexKey(), result.fileHeader.hash)
            assertEquals(optimized.size, result.fileHeader.size)
            assertEquals(20, result.fileHeader.dim?.width)
            assertEquals("PUT /media", servers.requests.first().let { "${it.method} ${it.path}" })
            // One GET both hashes and describes the served picture.
            assertEquals(1, servers.requests.count { it.method == "GET" }, servers.requests.map { "${it.method} ${it.path}" }.toString())
            assertEquals("media", authEvent(servers.requests.first().header("Authorization")).tags.first { it[0] == "t" }[1])
        }

    @Test
    fun anEncryptedBlobNeverGoesToMediaAndCarriesThePlaintextsHash() =
        runTest {
            val servers = FakeServers()
            val cipher =
                object : SymmetricCipher {
                    override fun name() = "reverse"

                    override fun encrypt(bytesToEncrypt: ByteArray) = bytesToEncrypt.reversedArray()

                    override fun decrypt(bytesToDecrypt: ByteArray) = bytesToDecrypt.reversedArray()

                    override fun decryptOrNull(bytesToDecrypt: ByteArray) = decrypt(bytesToDecrypt)
                }
            val encrypted = UploadBlob.encrypted(bytes, "image/png", cipher, PreviewHashes(dim = localDim))
            val result = uploader(servers).upload(UploadOrchestrator(), encrypted, a, Account(signer, optimizeMedia = true)).server()

            assertEquals("PUT /upload", servers.requests.first().let { "${it.method} ${it.path}" })
            assertEquals(UploadBlob.OCTET_STREAM, servers.requests.first().header("Content-Type") ?: UploadBlob.OCTET_STREAM)
            assertEquals(sha256(bytes.reversedArray()).toHexKey(), result.fileHeader.hash)
            assertEquals(hash, result.hashBeforeEncryption)
            assertEquals("image/png", result.mimeTypeBeforeEncryption)
            assertEquals(40, result.fileHeader.dim?.width)
        }

    @Test
    fun aMirrorAsksTheOtherServersToPullTheBlob() =
        runTest {
            val servers = FakeServers()
            var outcomes: List<BlossomUploadMirror.MirrorOutcome> = emptyList()
            val account = Account(signer, listOf(a, b, c), mirrorServers = listOf(a.baseUrl, b.baseUrl, c.baseUrl), mirrorUploads = true)
            uploader(servers).upload(UploadOrchestrator(), blob(), a, account, onMirror = { outcomes = it }).server()

            assertEquals(listOf("https://b.example", "https://c.example"), outcomes.map { it.server }.sorted())
            assertTrue(outcomes.all { it.error == null })
            assertEquals(bytes.toList(), servers.host(b).blobs[hash]?.toList())
            assertEquals(bytes.toList(), servers.host(c).blobs[hash]?.toList())
        }

    @Test
    fun aForcedSignerNeverMirrors() =
        runTest {
            val servers = FakeServers()
            val account = Account(signer, listOf(a, b), mirrorServers = listOf(a.baseUrl, b.baseUrl), mirrorUploads = true, optimizeMedia = true)
            uploader(servers).upload(UploadOrchestrator(), blob(), a, account, forcedSigner = NostrSignerInternal(KeyPair())).server()

            assertTrue(servers.requests.none { it.path == "/mirror" })
            assertTrue(servers.requests.none { it.path == "/media" }, "a forced signer takes the bit-exact /upload")
        }

    @Test
    fun aPaidServerAsksForPayment() =
        runTest {
            val servers = FakeServers()
            servers.host(a).onUpload = { Resp(402, mapOf("X-Reason" to "pay up")) }
            val state = uploader(servers).upload(UploadOrchestrator(), blob(), a, Account(signer))

            val error = assertIs<UploadingState.Error>(state)
            assertEquals(UploadError.BLOSSOM_PAYMENT_REQUIRED, error.error)
            assertEquals("pay up", error.params.single())
        }

    @Test
    fun aBuzzWorkspaceGetsAScopedShortTokenAndNoFallback() =
        runTest {
            val servers = FakeServers()
            val workspace = ServerName("W", "https://w.example", ServerType.BuzzWorkspace)
            servers.host(workspace).onUpload = { Resp(500) }
            val state = uploader(servers).upload(UploadOrchestrator(), blob(), workspace, Account(signer, listOf(a, b), mirrorUploads = true, mirrorServers = listOf(a.baseUrl)))

            assertIs<UploadingState.Error>(state)
            assertTrue(servers.requests.all { it.host == "w.example" }, "a workspace's blob never goes to a public server")
            val token = authEvent(servers.requests.first().header("Authorization"))
            assertEquals(listOf("w.example"), token.tags.filter { it[0] == "server" }.map { it[1] })
            val expiration = token.tags.first { it[0] == "expiration" }[1].toLong()
            assertTrue(expiration - token.createdAt <= 60)
        }

    @Test
    fun aNip96UploadIsHashedFromWhatIsServed() =
        runTest {
            val servers = FakeServers()
            val served = bytes + "re-encoded".encodeToByteArray()
            val servedHash = sha256(served).toHexKey()
            servers.host(c).blobs[servedHash] = served
            var authorized: HTTPAuthorizationEvent? = null
            val nip96 =
                object : Nip96Port {
                    override suspend fun upload(
                        blob: UploadBlob,
                        alt: String?,
                        sensitiveContent: String?,
                        serverBaseUrl: String,
                        httpAuth: suspend (url: String, method: String, body: ByteArray?) -> HTTPAuthorizationEvent?,
                        onUploadProgress: (bytesWritten: Long, totalBytes: Long) -> Unit,
                        onProcessing: (percentage: Float) -> Unit,
                    ): MediaUploadResult {
                        authorized = httpAuth("$serverBaseUrl/api", "POST", null)
                        return MediaUploadResult(url = "https://c.example/$servedHash", sha256 = servedHash, dimension = DimensionTag(80, 60))
                    }
                }
            val nip96Server = ServerName("N", "https://n.example", ServerType.NIP96)
            val result = uploader(servers, nip96 = nip96).upload(UploadOrchestrator(), blob(), nip96Server, Account(signer, listOf(a, b))).server()

            assertEquals(servedHash, result.fileHeader.hash)
            assertEquals(served.size, result.fileHeader.size)
            assertEquals(80, result.fileHeader.dim?.width)
            assertNotNull(authorized)
            assertEquals(signer.pubKey, authorized!!.pubKey)
            assertTrue(servers.requests.none { it.method == "PUT" }, "a NIP-96 upload never falls back to Blossom")
        }

    @Test
    fun anOptimizedNonImageIsStreamedNotDescribed() =
        runTest {
            val servers = FakeServers()
            var described = 0
            val video = UploadBlob.of(bytes, "video/mp4", PreviewHashes(dim = localDim), "clip.mp4")
            val result =
                uploader(servers, describe = {
                    described++
                    null
                }).upload(UploadOrchestrator(), video, a, Account(signer, optimizeMedia = true)).server()

            assertEquals(sha256(bytes + "optimized".encodeToByteArray()).toHexKey(), result.fileHeader.hash)
            assertEquals(1, servers.requests.count { it.method == "GET" })
            assertEquals(0, described)
        }

    @Test
    fun aNip96UploadCanTrustTheServersDescriptor() =
        runTest {
            val servers = FakeServers()
            val servedHash = "e".repeat(64)
            val nip96 = nip96Answering(MediaUploadResult(url = "https://c.example/$servedHash.mp4", sha256 = servedHash, size = 1234, type = "video/mp4"))
            val nip96Server = ServerName("N", "https://n.example", ServerType.NIP96)
            val result = uploader(servers, nip96 = nip96, verifyNip96Served = false).upload(UploadOrchestrator(), blob(), nip96Server, Account(signer)).server()

            assertTrue(servers.requests.isEmpty(), "nothing is read back: ${servers.requests.map { "${it.method} ${it.url}" }}")
            assertEquals(servedHash, result.fileHeader.hash)
            assertEquals(1234, result.fileHeader.size)
            assertEquals("video/mp4", result.fileHeader.mimeType)
            assertEquals("https://c.example/$servedHash.mp4", result.url)
        }

    @Test
    fun aTrustedNip96DescriptorWithoutAHashFallsBackToWhatWasSent() =
        runTest {
            val servers = FakeServers()
            val nip96 = nip96Answering(MediaUploadResult(url = "https://c.example/file.png"))
            val nip96Server = ServerName("N", "https://n.example", ServerType.NIP96)
            val result = uploader(servers, nip96 = nip96, verifyNip96Served = false).upload(UploadOrchestrator(), blob(), nip96Server, Account(signer)).server()

            assertTrue(servers.requests.isEmpty())
            assertEquals(hash, result.fileHeader.hash)
            assertEquals(bytes.size, result.fileHeader.size)
        }

    @Test
    fun aLazyBlobIsNotHashedForNip96() =
        runTest {
            val servers = FakeServers()
            val served = bytes + "re-encoded".encodeToByteArray()
            val servedHash = sha256(served).toHexKey()
            servers.host(c).blobs[servedHash] = served
            var hashed = 0
            val lazyBlob =
                UploadBlob(HttpBody.of(bytes, "image/png"), {
                    hashed++
                    hash
                }, "pic.png")
            val nip96 = nip96Answering(MediaUploadResult(url = "https://c.example/$servedHash", sha256 = servedHash))
            val nip96Server = ServerName("N", "https://n.example", ServerType.NIP96)
            val result = uploader(servers, nip96 = nip96).upload(UploadOrchestrator(), lazyBlob, nip96Server, Account(signer)).server()

            assertEquals(servedHash, result.fileHeader.hash)
            assertEquals(0, hashed, "NIP-96 hashes what is served, never the local file")
        }

    @Test
    fun theAppsKeepRefusingAServerNobodyElseCanReadFrom() =
        runTest {
            val servers = FakeServers()
            servers.host(a).private = true
            val state = uploader(servers).upload(UploadOrchestrator(), blob(), a, Account(signer, listOf(a)))
            // As before the option existed: the check fails, and no hash header the apps never sent goes out.
            assertIs<UploadingState.Error>(state)
            assertTrue(servers.requests.none { it.header("Content-Digest") != null })
        }

    @Test
    fun aCallerThatTakesPrivateReadsIsToldAndDoesNotFail() =
        runTest {
            val servers = FakeServers()
            servers.host(a).private = true
            var status: Int? = null
            val result = uploader(servers, onPrivateRead = { status = it }).upload(UploadOrchestrator(), blob(), a, Account(signer, listOf(a, b))).server()
            assertEquals(hash, result.fileHeader.hash)
            assertEquals(401, status)
            assertEquals(listOf("PUT /upload", "HEAD /$hash"), servers.requests.map { "${it.method} ${it.path}" })
        }

    @Test
    fun aPrivateOptimizedUploadIsReadBackSigned() =
        runTest {
            val servers = FakeServers()
            servers.host(a).private = true
            var status: Int? = null
            val result = uploader(servers, onPrivateRead = { status = it }).upload(UploadOrchestrator(), blob(), a, Account(signer, listOf(a), optimizeMedia = true)).server()
            val stored = sha256(bytes + "optimized".encodeToByteArray()).toHexKey()
            assertEquals(stored, result.fileHeader.hash)
            assertEquals(401, status)
            val token = authEvent(servers.requests.last { it.method == "GET" }.header("Authorization"))
            assertEquals(listOf("get"), token.tags.filter { it[0] == "t" }.map { it[1] })
            assertEquals(listOf(stored), token.tags.filter { it[0] == "x" }.map { it[1] })
            assertEquals(listOf("a.example"), token.tags.filter { it[0] == "server" }.map { it[1] })
        }
}
