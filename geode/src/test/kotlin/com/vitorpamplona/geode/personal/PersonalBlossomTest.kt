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
package com.vitorpamplona.geode.personal

import com.vitorpamplona.geode.KtorRelay
import com.vitorpamplona.geode.config.StaticConfig
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip77Negentropy.NegentropySettings
import com.vitorpamplona.quartz.nipB7Blossom.BlossomAuthorizationEvent
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.net.ServerSocket
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The personal server's Blossom files over real HTTP: the owner writes, anyone reads. */
class PersonalBlossomTest {
    private val owner = NostrSignerInternal(KeyPair())
    private val stranger = NostrSignerInternal(KeyPair())
    private val dir = Files.createTempDirectory("personal-blossom").toFile()
    private val port = ServerSocket(0).use { it.localPort }
    private val base = "http://127.0.0.1:$port"
    private val config = StaticConfig(personal = StaticConfig.PersonalSection(owner = owner.pubKey, data_dir = dir.path))
    private val personal =
        PersonalServer(config, "ws://127.0.0.1:$port/".normalizeRelayUrl(), verify = true, parallelVerify = false, fullTextSearch = false, Nip11RelayInformation(), NegentropySettings.Default)
    private val server = KtorRelay(personal.inbox, host = "127.0.0.1", port = port, mounts = personal.mounts, extensions = personal.extensions).start()
    private val http = OkHttpClient()

    private val bytes = ByteArray(200_000) { (it * 31 % 251).toByte() }
    private val hash = MessageDigest.getInstance("SHA-256").digest(bytes).toHexKey()

    @AfterTest
    fun tearDown() {
        server.stop()
        personal.close()
        dir.deleteRecursively()
    }

    private fun call(request: Request.Builder): Response = http.newCall(request.build()).execute()

    private suspend fun uploadAuth(
        signer: NostrSignerInternal,
        blob: String = hash,
    ) = BlossomAuthorizationEvent.createUploadAuth(blob, bytes.size.toLong(), "upload", signer, listOf(base)).toAuthorizationHeader()

    private fun put(
        path: String,
        auth: String?,
        body: ByteArray = bytes,
    ) = call(
        Request
            .Builder()
            .url("$base$path")
            .put(body.toRequestBody("image/png".toMediaType()))
            .apply { auth?.let { header("Authorization", it) } },
    )

    @Test
    fun ownerUploadsAndAnyoneDownloads() =
        runBlocking {
            put("/$hash", uploadAuth(owner)).use { response ->
                assertEquals(201, response.code)
                val json = response.body.string()
                assertTrue(json.contains("\"url\":\"$base/$hash.png\""), json)
                assertTrue(json.contains("\"size\":${bytes.size}"), json)
            }
            // Again: already here.
            put("/$hash", uploadAuth(owner)).use { assertEquals(200, it.code) }

            call(Request.Builder().url("$base/$hash.png")).use { response ->
                assertEquals(200, response.code)
                assertEquals("*", response.header("Access-Control-Allow-Origin"))
                assertEquals("image/png", response.header("Content-Type"))
                assertContentEquals(bytes, response.body.bytes())
            }
            call(Request.Builder().url("$base/$hash").header("Range", "bytes=10-19")).use { response ->
                assertEquals(206, response.code)
                assertEquals("bytes 10-19/${bytes.size}", response.header("Content-Range"))
                assertContentEquals(bytes.copyOfRange(10, 20), response.body.bytes())
            }
            call(Request.Builder().url("$base/$hash").head()).use { response ->
                assertEquals(200, response.code)
                assertEquals(bytes.size.toString(), response.header("Content-Length"))
            }
            call(Request.Builder().url("$base/$hash").header("Range", "bytes=${bytes.size}-")).use { assertEquals(416, it.code) }
        }

    @Test
    fun onlyTheOwnerWritesListsAndDeletes() =
        runBlocking {
            put("/$hash", null).use { assertEquals(401, it.code) }
            put("/$hash", uploadAuth(stranger)).use {
                assertEquals(403, it.code)
                assertTrue(it.header("X-Reason")!!.isNotBlank())
            }
            // The token names another blob.
            put("/$hash", uploadAuth(owner, "b".repeat(64))).use { assertEquals(401, it.code) }
            // The body is another blob than the path says: nothing is stored.
            put("/$hash", uploadAuth(owner), byteArrayOf(1, 2, 3)).use { assertEquals(409, it.code) }
            call(Request.Builder().url("$base/$hash")).use { assertEquals(404, it.code) }

            // Legacy PUT /upload: hashed on arrival, the token must name what arrived.
            put("/upload", uploadAuth(owner, "c".repeat(64))).use { assertEquals(401, it.code) }
            call(Request.Builder().url("$base/$hash")).use { assertEquals(404, it.code) }
            put("/upload", uploadAuth(owner)).use { assertEquals(201, it.code) }

            val listAuth = BlossomAuthorizationEvent.createListAuth(owner, "list", listOf(base)).toAuthorizationHeader()
            call(Request.Builder().url("$base/list/${owner.pubKey}").header("Authorization", listAuth)).use { response ->
                assertEquals(200, response.code)
                assertTrue(response.body.string().contains(hash))
            }
            val strangerList = BlossomAuthorizationEvent.createListAuth(stranger, "list").toAuthorizationHeader()
            call(Request.Builder().url("$base/list/${owner.pubKey}").header("Authorization", strangerList)).use { assertEquals(403, it.code) }

            val strangerDelete = BlossomAuthorizationEvent.createDeleteAuth(hash, "delete", stranger).toAuthorizationHeader()
            call(
                Request
                    .Builder()
                    .url("$base/$hash")
                    .delete()
                    .header("Authorization", strangerDelete),
            ).use { assertEquals(404, it.code) }
            val delete = BlossomAuthorizationEvent.createDeleteAuth(hash, "delete", owner).toAuthorizationHeader()
            call(
                Request
                    .Builder()
                    .url("$base/$hash")
                    .delete()
                    .header("Authorization", delete),
            ).use { assertEquals(204, it.code) }
            call(Request.Builder().url("$base/$hash")).use { assertEquals(404, it.code) }
        }

    @Test
    fun preflightsAnswerEveryPath() {
        for (path in listOf("/$hash", "/upload", "/list/${owner.pubKey}")) {
            call(Request.Builder().url("$base$path").method("OPTIONS", null)).use { response ->
                assertEquals(204, response.code, path)
                assertEquals("*", response.header("Access-Control-Allow-Origin"), path)
                assertTrue(response.header("Access-Control-Allow-Headers")!!.contains("Authorization"), path)
                assertEquals(response.header("Allow"), response.header("Access-Control-Allow-Methods"), path)
            }
        }
    }

    @Test
    fun mirrorRefusesPrivateAddresses() =
        runBlocking {
            // The server itself is on loopback: a mirror request must not be able to reach it.
            val body = "{\"url\":\"$base/$hash\"}".toRequestBody("application/json".toMediaType())
            call(
                Request
                    .Builder()
                    .url("$base/mirror")
                    .put(body)
                    .header("Authorization", uploadAuth(owner)),
            ).use { assertEquals(502, it.code) }
        }
}
