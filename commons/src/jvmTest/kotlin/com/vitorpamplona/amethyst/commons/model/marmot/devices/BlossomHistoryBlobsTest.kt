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

import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.RefusingSigner
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class BlossomHistoryBlobsTest {
    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private val accepted = ArrayList<Socket>()
    private val client = OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS).build()
    private val account = NostrSignerInternal(KeyPair())
    private val blobs = BlossomHistoryBlobs({ emptyList() }, account) { client }
    private val url = "http://127.0.0.1:${server.localPort}/" + "ab".repeat(32)

    @After
    fun close() {
        accepted.forEach { it.close() }
        server.close()
    }

    /** A server that takes the request, sends [head] and [body] (or nothing), and holds the line. */
    private fun serve(answer: ByteArray? = null) =
        thread(isDaemon = true) {
            val socket = server.accept()
            synchronized(accepted) { accepted.add(socket) }
            socket.getInputStream().read(ByteArray(4096))
            answer?.let { socket.getOutputStream().apply { write(it) }.flush() }
        }

    // Connection: close, so OkHttp does not pool the line: a second fetch reusing it would wait out
    // the 30 s read timeout on a server thread that already answered, and fail rather than read.
    private fun response(body: ByteArray) = "HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".encodeToByteArray() + body

    @Test
    fun aCancelledFetchStopsWithoutWaitingForTheServer() =
        runBlocking {
            serve()
            val started = System.nanoTime()
            val fetch = async(Dispatchers.Default) { blobs.fetch(url, 1024) }
            delay(300)
            fetch.cancel()
            val ended = withTimeoutOrNull(5_000) { fetch.join() }
            val elapsedMs = (System.nanoTime() - started) / 1_000_000
            assertTrue("the cancel ends the fetch now, not at the 30 s read timeout ($elapsedMs ms)", ended != null && elapsedMs < 5_000)
        }

    @Test
    fun aFetchReadsTheBlobUpToItsLimit() =
        runBlocking {
            val bytes = ByteArray(100) { it.toByte() }
            serve(response(bytes))
            assertArrayEquals(bytes, blobs.fetch(url, 100))
            serve(response(bytes))
            assertNull("longer than allowed", blobs.fetch(url, 99))
        }

    /**
     * Answers one upload with a descriptor of [hash], or with 401 when [refuse], and returns the
     * request's `Authorization` header.
     */
    private fun serveUpload(
        hash: String,
        refuse: Boolean = false,
    ): () -> String? {
        var header: String? = null
        val t =
            thread(isDaemon = true) {
                val socket = server.accept()
                synchronized(accepted) { accepted.add(socket) }
                val head = StringBuilder()
                val input = socket.getInputStream()
                while (!head.endsWith("\r\n\r\n")) {
                    val c = input.read()
                    if (c < 0) break
                    head.append(c.toChar())
                }
                header =
                    head
                        .lines()
                        .firstOrNull { it.startsWith("Authorization:", ignoreCase = true) }
                        ?.substringAfter(':')
                        ?.trim()
                val length =
                    head
                        .lines()
                        .firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
                        ?.substringAfter(':')
                        ?.trim()
                        ?.toInt() ?: 0
                input.readNBytes(length)
                val body = """{"url":"http://127.0.0.1:${server.localPort}/$hash","sha256":"$hash","size":$length,"uploaded":1}""".encodeToByteArray()
                // One request per connection, so the next upload comes to the next accept.
                val answer =
                    if (refuse) {
                        "HTTP/1.1 401 Unauthorized\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".encodeToByteArray()
                    } else {
                        "HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".encodeToByteArray() + body
                    }
                socket.getOutputStream().apply { write(answer) }.flush()
                socket.close()
            }
        return {
            t.join(10_000)
            header
        }
    }

    private fun authorPubKey(header: String?): String {
        val event = Event.fromJson(Base64.getDecoder().decode(header!!.removePrefix("Nostr ")).decodeToString())
        assertEquals(24242, event.kind)
        return event.pubKey
    }

    @Test
    fun eachHistoryUploadIsAuthorizedByItsOwnOneTimeKey() =
        runBlocking {
            val root = "http://127.0.0.1:${server.localPort}"
            val uploads = BlossomHistoryBlobs({ listOf(root) }, account) { client }
            val ciphertext = ByteArray(64) { it.toByte() }
            val hash = sha256(ciphertext).toHexKey()
            val first = serveUpload(hash)
            assertEquals(listOf(root), uploads.upload(ciphertext))
            val second = serveUpload(hash)
            assertEquals(listOf(root), uploads.upload(ciphertext))
            val one = authorPubKey(first())
            val two = authorPubKey(second())
            assertNotEquals("a new key for every bundle", one, two)
            assertNotEquals("never the account's", account.pubKey, one)
            assertNotEquals("never the account's", account.pubKey, two)
        }

    @Test
    fun aServerThatRefusesTheOneTimeKeyGetsTheAccountsSignature() =
        runBlocking {
            val root = "http://127.0.0.1:${server.localPort}"
            val uploads = BlossomHistoryBlobs({ listOf(root) }, account) { client }
            val ciphertext = ByteArray(64) { (it * 3).toByte() }
            val hash = sha256(ciphertext).toHexKey()
            val refused = serveUpload(hash, refuse = true)
            val upload = async(Dispatchers.Default) { uploads.upload(ciphertext) }
            val oneTime = authorPubKey(refused())
            val taken = serveUpload(hash)
            assertEquals(listOf(root), upload.await())
            assertNotEquals(account.pubKey, oneTime)
            assertEquals(account.pubKey, authorPubKey(taken()))
        }

    /**
     * A backup blob is named to the writer at each server before its upload starts there (MDK
     * `record_backup_run_blob`), so a crash mid-upload leaves a blob the next pass deletes.
     */
    @Test
    fun aBackupBlobIsRecordedAtEachServerBeforeItsUpload() =
        runBlocking {
            val root = "http://127.0.0.1:${server.localPort}"
            val one = "$root/one"
            val two = "$root/two"
            val backups = MarmotHistoryBackupBlobs(BlossomHistoryBlobs({ listOf(one, two) }, account) { client })
            val bytes = ByteArray(64) { (it * 5).toByte() }
            val hash = sha256(bytes).toHexKey()
            val recorded = ArrayList<Pair<String, Int>>()
            val refused = serveUpload(hash, refuse = true)
            val upload =
                async(Dispatchers.Default) {
                    backups.upload(bytes) { target -> recorded += target to synchronized(accepted) { accepted.size } }
                }
            assertEquals("a backup blob is the account's", account.pubKey, authorPubKey(refused()))
            val taken = serveUpload(hash)
            assertEquals(two, upload.await())
            assertEquals(account.pubKey, authorPubKey(taken()))
            assertEquals("each server named before a request reached it", listOf(one to 0, two to 1), recorded)
        }

    /** With no server to upload to, a backup asks the account's signer for nothing: a remote signer would prompt for it. */
    @Test
    fun aBackupUploadWithNoServersSignsNothing() =
        runBlocking {
            val signer = RefusingSigner(account)
            val none = BlossomHistoryBlobs({ emptyList() }, signer) { client }
            assertNull(none.uploadAsAccount(ByteArray(64)) { error("no server to name") })
            assertEquals(0, signer.signed)
        }
}
