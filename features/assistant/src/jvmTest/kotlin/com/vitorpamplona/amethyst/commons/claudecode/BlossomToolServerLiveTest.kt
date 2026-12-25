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

import com.vitorpamplona.amethyst.commons.service.http.EmptyRoleBasedHttpClientBuilder
import com.vitorpamplona.amethyst.commons.service.upload.BlossomClient
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.utils.Hex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.io.encoding.Base64
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The Blossom tools end to end, on the app's [BlossomClient] and OkHttp, against a stand-in
 * Blossom server: it keeps blobs by sha256, lists them, answers HEAD, and records each request's
 * kind 24242 authorization so the tests can check what the user's key signed.
 */
class BlossomToolServerLiveTest {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val signer = NostrSignerInternal(KeyPair())
    private val account = testAccount(signer, EmptyNostrClient(), scope)

    private val blobs = ConcurrentHashMap<String, ByteArray>()
    private val auths = CopyOnWriteArrayList<Pair<String, Event>>()
    private val server = MockWebServer()
    private lateinit var base: String

    private val tools =
        BlossomToolServer(
            accountOf = { account },
            httpClients = { EmptyRoleBasedHttpClientBuilder() },
            blossomClient = { BlossomClient(OkHttpClient()) },
        )

    private fun descriptor(hash: String) = """{"url":"$base/$hash","sha256":"$hash","size":${blobs[hash]!!.size},"type":"text/plain","uploaded":1700000000}"""

    @BeforeTest
    fun setUp() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    request.headers["Authorization"]?.removePrefix("Nostr ")?.let { token ->
                        auths.add(request.method + " " + request.url.encodedPath to Event.fromJson(Base64.decode(token).decodeToString()))
                    }
                    val path = request.url.encodedPath.trimStart('/')
                    val hash = path.substringBefore('.')
                    return when {
                        request.method == "PUT" && path == "upload" -> {
                            val bytes = request.body!!.toByteArray()
                            val h = Hex.encode(sha256(bytes))
                            blobs[h] = bytes
                            MockResponse
                                .Builder()
                                .code(200)
                                .body(descriptor(h))
                                .build()
                        }

                        request.method == "GET" && path.startsWith("list/") -> {
                            MockResponse
                                .Builder()
                                .code(200)
                                .body("[" + blobs.keys.joinToString(",") { descriptor(it) } + "]")
                                .build()
                        }

                        request.method == "HEAD" -> {
                            MockResponse.Builder().code(if (blobs.containsKey(hash)) 200 else 404).build()
                        }

                        request.method == "GET" && blobs.containsKey(hash) -> {
                            MockResponse
                                .Builder()
                                .code(200)
                                .addHeader("Content-Type", "text/plain")
                                .body(blobs[hash]!!.decodeToString())
                                .build()
                        }

                        request.method == "DELETE" -> {
                            MockResponse.Builder().code(if (blobs.remove(hash) != null) 200 else 404).build()
                        }

                        else -> {
                            MockResponse
                                .Builder()
                                .code(404)
                                .body("not found")
                                .build()
                        }
                    }
                }
            }
        server.start()
        base = server.url("/").toString().trimEnd('/')
    }

    @AfterTest
    fun tearDown() {
        server.close()
        scope.cancel()
    }

    private fun args(json: String) = Json.parseToJsonElement(json).jsonObject

    @Test
    fun uploadListCheckDownloadAndDelete() =
        runBlocking {
            val text = "hello blossom from the assistant"
            val hash = Hex.encode(sha256(text.encodeToByteArray()))

            val uploaded = tools.call(BlossomToolServer.UPLOAD, args("""{"text":"$text","servers":["$base"]}"""))
            assertFalse(uploaded.isError, uploaded.text)
            assertContains(uploaded.text, hash)
            val (_, uploadAuth) = auths.single { it.first == "PUT /upload" }
            assertEquals(24242, uploadAuth.kind)
            assertEquals(signer.pubKey, uploadAuth.pubKey)
            assertTrue(uploadAuth.tags.any { it[0] == "t" && it[1] == "upload" })
            assertTrue(uploadAuth.tags.any { it[0] == "x" && it[1] == hash })

            val listed = tools.call(BlossomToolServer.LIST, args("""{"servers":["$base"]}"""))
            assertContains(listed.text, "1 blob")
            assertContains(listed.text, hash)

            assertContains(tools.call(BlossomToolServer.CHECK, args("""{"hash":"$hash","servers":["$base"]}""")).text, "has it")

            val downloaded = tools.call(BlossomToolServer.DOWNLOAD, args("""{"url":"$base/$hash.txt"}"""))
            assertContains(downloaded.text, "(matches the link)")
            assertContains(downloaded.text, text)

            val deleted = tools.call(BlossomToolServer.DELETE, args("""{"hash":"$hash","servers":["$base"]}"""))
            assertContains(deleted.text, "deleted")
            assertTrue(
                auths
                    .single { it.first == "DELETE /$hash" }
                    .second.tags
                    .any { it[0] == "t" && it[1] == "delete" },
            )
            assertContains(tools.call(BlossomToolServer.CHECK, args("""{"hash":"$hash","servers":["$base"]}""")).text, "doesn't have it")
        }

    @Test
    fun rawRequestsCarryTheAuthorizationAsked() =
        runBlocking {
            val got = tools.call(BlossomToolServer.GET, args("""{"url":"$base/list/${signer.pubKey}","auth":{"verb":"list"}}"""))
            assertFalse(got.isError, got.text)
            assertContains(got.text, "→ 200")
            assertTrue(
                auths
                    .single()
                    .second.tags
                    .any { it[0] == "t" && it[1] == "list" },
            )

            // Only reads on the read-only tool.
            assertTrue(tools.call(BlossomToolServer.GET, args("""{"url":"$base/x","method":"DELETE"}""")).isError)
            assertTrue(tools.call(BlossomToolServer.GET, args("""{"url":"$base/x","auth":{"verb":"delete"}}""")).isError)
            assertTrue(tools.call(BlossomToolServer.HTTP, args("""{"url":"$base/x","method":"GET","headers":{"Authorization":"Nostr abc"}}""")).isError)

            val put = tools.call(BlossomToolServer.HTTP, args("""{"url":"$base/upload","method":"PUT","text":"raw body","auth":{"verb":"upload"}}"""))
            assertFalse(put.isError, put.text)
            val hash = Hex.encode(sha256("raw body".encodeToByteArray()))
            assertContains(put.text, hash)
            // The hash and size of the body went into the token by themselves.
            assertTrue(
                auths
                    .last()
                    .second.tags
                    .any { it[0] == "x" && it[1] == hash },
            )
        }

    @Test
    fun theCardsNameWhatAndWhere() {
        val delete = tools.card(BlossomToolServer.DELETE, args("""{"hash":"${"a".repeat(64)}","servers":["https://cdn.example.com"]}"""))!!
        assertEquals(CardKey.BLOSSOM_DELETE, (delete.lines.single() as CardText.Text).key)
        val http = tools.card(BlossomToolServer.HTTP, args("""{"url":"https://cdn.example.com/upload","method":"put","auth":{"verb":"upload"},"text":"x"}"""))!!
        assertEquals(listOf(CardKey.BLOSSOM_REQUEST, CardKey.BLOSSOM_REQUEST_SIGNED, CardKey.EVENT_CONTENT), http.lines.map { (it as CardText.Text).key })
    }
}
