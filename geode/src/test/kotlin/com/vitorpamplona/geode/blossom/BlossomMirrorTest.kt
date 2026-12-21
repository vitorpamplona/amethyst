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

import com.vitorpamplona.geode.KtorRelay
import com.vitorpamplona.geode.RelayEngine
import com.vitorpamplona.geode.server.PublicOnlyDns
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import com.vitorpamplona.quartz.nipB7Blossom.BlossomAuthorizationEvent
import com.vitorpamplona.quartz.nipB7Blossom.server.BlossomAuthVerifier
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BlossomMirrorTest {
    private val owner = NostrSignerInternal(KeyPair())
    private val dirs = List(2) { Files.createTempDirectory("blossom-mirror").toFile() }
    private val http = OkHttpClient()

    private fun serve(
        index: Int,
        fetcher: BlobFetcher,
    ): Pair<KtorRelay, String> {
        val port = ServerSocket(0).use { it.localPort }
        val base = "http://127.0.0.1:$port"
        val engine = RelayEngine("ws://127.0.0.1:$port/".normalizeRelayUrl(), EventStore(null))
        val blossom = BlossomServer(FileBlobStore(dirs[index]), OwnerBlossomPolicy(owner.pubKey), { base }, BlossomAuthVerifier("127.0.0.1"), fetcher)
        return KtorRelay(engine, host = "127.0.0.1", port = port, extensions = listOf(blossom)).start() to base
    }

    // The second server may fetch from loopback, where the first one runs.
    private val source = serve(0, BlobFetcher())
    private val target = serve(1, BlobFetcher(allowPrivate = true))

    @AfterTest
    fun tearDown() {
        source.first.stop()
        target.first.stop()
        dirs.forEach { it.deleteRecursively() }
    }

    @Test
    fun mirrorsFromAnotherServerBothWays() =
        runBlocking {
            val bytes = ByteArray(50_000) { (it % 7).toByte() }
            val hash = MessageDigest.getInstance("SHA-256").digest(bytes).toHexKey()
            val auth = BlossomAuthorizationEvent.createUploadAuth(hash, bytes.size.toLong(), "upload", owner).toAuthorizationHeader()
            http
                .newCall(
                    Request
                        .Builder()
                        .url("${source.second}/$hash")
                        .put(bytes.toRequestBody("video/mp4".toMediaType()))
                        .header("Authorization", auth)
                        .build(),
                ).execute()
                .use { assertEquals(201, it.code) }

            // BUD-13: POST /<sha256> with one source per line.
            val lines = "\n${source.second}/$hash.mp4\n".toRequestBody("text/plain".toMediaType())
            http
                .newCall(
                    Request
                        .Builder()
                        .url("${target.second}/$hash")
                        .post(lines)
                        .header("Authorization", auth)
                        .build(),
                ).execute()
                .use { response ->
                    assertEquals(201, response.code)
                    assertTrue(response.body.string().contains("\"type\":\"video/mp4\""))
                }
            http.newCall(Request.Builder().url("${target.second}/$hash").build()).execute().use { assertContentEquals(bytes, it.body.bytes()) }

            // BUD-04: PUT /mirror, already here.
            val json = "{\"url\":\"${source.second}/$hash\"}".toRequestBody("application/json".toMediaType())
            http
                .newCall(
                    Request
                        .Builder()
                        .url("${target.second}/mirror")
                        .put(json)
                        .header("Authorization", auth)
                        .build(),
                ).execute()
                .use { assertEquals(200, it.code) }

            // A source with other bytes is refused and nothing is stored.
            val other = "d".repeat(64)
            val otherAuth = BlossomAuthorizationEvent.createUploadAuth(other, 1, "upload", owner).toAuthorizationHeader()
            val wrong = "${source.second}/$hash".toRequestBody("text/plain".toMediaType())
            http
                .newCall(
                    Request
                        .Builder()
                        .url("${target.second}/$other")
                        .post(wrong)
                        .header("Authorization", otherAuth)
                        .build(),
                ).execute()
                .use { assertEquals(409, it.code) }
        }

    @Test
    fun onlyPublicAddressesAreFetched() {
        for (address in listOf("127.0.0.1", "10.1.2.3", "172.16.0.1", "192.168.1.1", "169.254.169.254", "100.64.0.1", "0.0.0.0", "::1", "fd00::1", "fe80::1", "::ffff:127.0.0.1")) {
            assertFalse(PublicOnlyDns.isPublic(InetAddress.getByName(address)), address)
        }
        for (address in listOf("1.1.1.1", "8.8.8.8", "2606:4700:4700::1111")) {
            assertTrue(PublicOnlyDns.isPublic(InetAddress.getByName(address)), address)
        }
    }
}
