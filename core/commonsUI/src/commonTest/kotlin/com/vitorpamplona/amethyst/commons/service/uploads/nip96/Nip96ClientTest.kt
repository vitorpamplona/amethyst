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

import com.vitorpamplona.quartz.nip96FileStorage.info.ServerInfo
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** One multipart POST the fake transport received. */
internal class FakeNip96Post(
    val url: String,
    val authorization: String?,
    val fields: List<Pair<String, String>>,
    val fileName: String,
    val contentType: String?,
    val body: ByteArray,
)

/** A NIP-96 server scripted per test: it records what it was sent and answers with the replies set. */
internal class FakeNip96Transport : Nip96HttpTransport<ByteArray> {
    val posts = mutableListOf<FakeNip96Post>()
    val gets = mutableListOf<String>()
    val deletes = mutableListOf<String>()
    var postReply = Nip96HttpResponse(200, "")
    var getReply: (String) -> Nip96HttpResponse = { Nip96HttpResponse(404, "") }
    var deleteReply = Nip96HttpResponse(200, """{"status":"success","message":"File deleted."}""")

    override suspend fun get(
        url: String,
        accept: String?,
    ): Nip96HttpResponse {
        gets += url
        return getReply(url)
    }

    override suspend fun postMultipart(
        url: String,
        authorization: String?,
        fields: List<Pair<String, String>>,
        fileName: String,
        contentType: String?,
        length: Long,
        body: ByteArray,
        onUploadProgress: ((Long, Long) -> Unit)?,
    ): Nip96HttpResponse {
        posts += FakeNip96Post(url, authorization, fields, fileName, contentType, body)
        return postReply
    }

    override suspend fun delete(
        url: String,
        authorization: String?,
    ): Nip96HttpResponse {
        deletes += url
        return deleteReply
    }
}

/** The NIP-96 steps every platform shares, over a scripted transport. */
class Nip96ClientTest {
    private val server = ServerInfo(apiUrl = "https://files.example.com/api/v2")

    private suspend fun Nip96Client<ByteArray>.send(
        bytes: ByteArray = byteArrayOf(1, 2, 3),
        contentType: String? = "image/png",
        alt: String? = "a cat",
        sensitive: String? = null,
        progress: MutableList<Float> = mutableListOf(),
    ) = upload(bytes, bytes.size.toLong(), contentType, alt, sensitive, server, { progress += it }, { _, _, _ -> null })

    @Test
    fun sendsTheFieldsAndTheFileWithAnExtension() =
        runTest {
            val transport = FakeNip96Transport()
            transport.postReply = Nip96HttpResponse(200, """{"status":"success","nip94_event":{"tags":[["url","https://files.example.com/a.png"],["x","abc"],["m","image/png"],["dim","10x20"]]}}""")

            val result = Nip96Client(transport).send(sensitive = "nsfw")

            val sent = transport.posts.single()
            assertEquals(server.apiUrl, sent.url)
            assertNull(sent.authorization)
            assertEquals(listOf("expiration" to "", "size" to "3", "alt" to "a cat", "content-warning" to "nsfw", "content_type" to "image/png"), sent.fields)
            assertTrue(sent.fileName.endsWith(".png"), sent.fileName)
            assertEquals("image/png", sent.contentType)
            assertEquals(listOf<Byte>(1, 2, 3), sent.body.toList())

            assertEquals("https://files.example.com/a.png", result.url)
            assertEquals("abc", result.sha256)
            assertEquals("image/png", result.type)
            assertEquals(10, result.dimension?.width)
        }

    @Test
    fun waitsForTheServersProcessing() =
        runTest {
            val transport = FakeNip96Transport()
            transport.postReply = Nip96HttpResponse(202, """{"status":"processing","processing_url":"https://files.example.com/proc/1","percentage":0}""")
            var polls = 0
            transport.getReply = {
                polls++
                if (polls < 3) {
                    Nip96HttpResponse(200, """{"status":"processing","percentage":${polls * 40}}""")
                } else {
                    Nip96HttpResponse(201, """{"status":"success","percentage":100,"nip94_event":{"tags":[["url","https://files.example.com/b.mp4"]]}}""")
                }
            }
            val progress = mutableListOf<Float>()

            val result = Nip96Client(transport, pollIntervalMs = 1).send(contentType = "video/mp4", progress = progress)

            assertEquals("https://files.example.com/b.mp4", result.url)
            assertEquals(3, polls)
            assertEquals(listOf(0f, 0.4f, 0.8f, 1f), progress)
        }

    @Test
    fun givesUpOnAProcessingUrlThatKeepsFailing() =
        runTest {
            val transport = FakeNip96Transport()
            transport.postReply = Nip96HttpResponse(202, """{"status":"processing","processing_url":"https://files.example.com/proc/1","percentage":0}""")
            transport.getReply = { Nip96HttpResponse(500, "") }

            assertFailsWith<RuntimeException> { Nip96Client(transport, pollIntervalMs = 1).send() }
            assertEquals(Nip96Client.MAX_FAILED_POLLS, transport.gets.size)
        }

    @Test
    fun aFileOfUnknownTypeIsNamedWithoutATrailingDot() =
        runTest {
            val transport = FakeNip96Transport()
            transport.postReply = Nip96HttpResponse(200, """{"status":"success","nip94_event":{"tags":[["url","https://files.example.com/a"]]}}""")

            Nip96Client(transport).send(contentType = null)
            Nip96Client(transport).delete("abc", null, server, { _, _, _ -> null })

            val name = transport.posts.single().fileName
            assertTrue(name.isNotEmpty() && !name.contains('.'), name)
            assertEquals(listOf("https://files.example.com/api/v2/abc"), transport.deletes)
        }

    @Test
    fun deletesByHashAndExtension() =
        runTest {
            val transport = FakeNip96Transport()

            val deleted = Nip96Client(transport).delete("abc", "image/jpeg", server, { _, _, _ -> null })

            assertTrue(deleted)
            assertEquals(listOf("https://files.example.com/api/v2/abc.jpg"), transport.deletes)
        }

    @Test
    fun readsTheServersInfo() =
        runTest {
            val transport = FakeNip96Transport()
            transport.getReply = { Nip96HttpResponse(200, """{"api_url":"https://files.example.com/api/v2"}""") }

            val info = Nip96Client(transport).loadServerInfo("https://files.example.com")

            assertEquals("https://files.example.com/.well-known/nostr/nip96.json", transport.gets.single())
            assertEquals("https://files.example.com/api/v2", info.apiUrl)
        }
}
