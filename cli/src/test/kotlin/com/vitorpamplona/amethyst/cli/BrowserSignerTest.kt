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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.amethyst.cli.nip07.BrowserSigner
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** `--nip07` against a stand-in for the browser: it polls the page's own endpoints as the page's script does. */
class BrowserSignerTest {
    private val keys = KeyPair()
    private val signer = NostrSignerInternal(keys)
    private val peer = KeyPair().pubKey.toHexKey()

    private fun browsing(
        url: String,
        answer: (method: String, params: JsonNode) -> JsonElement,
    ) = thread(isDaemon = true) {
        val http = HttpClient.newHttpClient()
        val session = claim(url).body()
        while (true) {
            val next = runCatching { http.send(HttpRequest.newBuilder(URI("${url}next")).header(SESSION, session).build(), BodyHandlers.ofString()) }.getOrNull() ?: return@thread
            if (next.statusCode() == 204) continue
            if (next.statusCode() != 200) return@thread
            val request = JsonNode.parse(next.body())
            val body =
                buildJsonObject {
                    put("id", request["id"].asText())
                    runCatching { answer(request["method"].asText(), request["params"]) }.onSuccess { put("result", it) }.onFailure { put("error", it.message) }
                }
            http.send(
                HttpRequest
                    .newBuilder(URI("${url}result"))
                    .header(SESSION, session)
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                    .build(),
                BodyHandlers.discarding(),
            )
        }
    }

    private fun extension(
        method: String,
        params: JsonNode,
        sign: (JsonNode) -> Event = ::signed,
    ): JsonElement =
        when (method) {
            "getPublicKey" -> JsonPrimitive(keys.pubKey.toHexKey())
            "signEvent" -> CliJson.parse(sign(params[0]).toJson())
            "nip44.encrypt" -> JsonPrimitive(runBlocking { signer.nip44Encrypt(params[1].asText(), params[0].asText()) })
            "nip44.decrypt" -> JsonPrimitive(runBlocking { signer.nip44Decrypt(params[1].asText(), params[0].asText()) })
            else -> error("no $method here")
        }

    private fun signed(template: JsonNode): Event =
        NostrSignerSync(keys).sign(
            template["created_at"].asLong(),
            template["kind"].asInt(),
            template["tags"].map { tag -> tag.map { it.asText() }.toTypedArray() }.toTypedArray(),
            template["content"].asText(),
        )

    private fun connected(
        answer: (String, JsonNode) -> JsonElement = { method, params -> extension(method, params) },
        body: suspend (BrowserSigner) -> Unit,
    ) = BrowserSigner.start(open = false, timeoutMs = 5_000).use { page ->
        browsing(page.url, answer)
        runBlocking { body(page) }
    }

    @Test
    fun theExtensionSignsAndEncrypts() =
        connected {
            val nip07 = it.signer()
            assertEquals(keys.pubKey.toHexKey(), nip07.pubKey)
            val event: Event = nip07.sign(1_700_000_000, 1, arrayOf(arrayOf("t", "\"quoted\"")), "line\nbreak")
            assertTrue(event.verify())
            assertEquals("line\nbreak", event.content)
            assertEquals("hello", nip07.nip44Decrypt(nip07.nip44Encrypt("hello", peer), peer))
            assertFailsWith<SignerExceptions> { nip07.nip04Encrypt("hello", peer) }
        }

    @Test
    fun anEventTheExtensionChangedIsRefused() =
        connected({ method, params -> extension(method, params) { template -> NostrSignerSync(keys).sign(template["created_at"].asLong(), 1, emptyArray(), "something else") } }) {
            val nip07 = it.signer()
            assertFailsWith<SignerExceptions> { nip07.sign<Event>(1_700_000_000, 1, emptyArray(), "mine") }
        }

    @Test
    fun nobodyAnsweringEndsInATimeout() {
        BrowserSigner.start(open = false, timeoutMs = 300).use { page -> assertFailsWith<AwaitTimeout> { runBlocking { page.signer() } } }
    }

    @Test
    fun onlyItsOwnPageMayTalkToIt() {
        BrowserSigner.start(open = false).use { page ->
            assertEquals(200, status(page.url))
            assertEquals(404, status(page.url.substringBeforeLast('/', "").substringBeforeLast('/') + "/guess/next"))
            assertEquals(403, status(page.url + "elsewhere"))
            assertEquals(404, rawStatus(page.url, "Host: evil.example"))
            assertEquals(404, rawStatus(page.url, "Host: ${URI(page.url).authority}\r\nOrigin: https://evil.example"))
        }
    }

    /** Every user of the machine can read a command line, and whoever has the address can sign for the user. */
    @Test
    fun theBrowserIsToldToOpenAPrivateFileAndNotTheAddress() {
        var opened: Path? = null
        BrowserSigner.start(open = true, browse = { opened = it }).use { page ->
            val file = checkNotNull(opened)
            assertFalse(page.url.substringAfter("127.0.0.1:") in file.toString())
            assertTrue(page.url in Files.readString(file))
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)))
            assertEquals(200, status(page.url))
            waitUntilGone(file)
        }
        BrowserSigner.start(open = true, browse = { opened = it }).close()
        assertFalse(Files.exists(checkNotNull(opened)), "a run that ends before the page loads leaves nothing")
    }

    @Test
    fun onlyThePageThatClaimedTheSessionGetsRequests() {
        BrowserSigner.start(open = false).use { page ->
            assertEquals(403, status(page.url + "next"), "nobody signs yet")
            assertEquals(200, claim(page.url).statusCode())
            assertEquals(403, status(page.url + "next"), "it takes the session")
            assertEquals(200, status(page.url), "a reload still shows the page")
        }
    }

    /** One of the two is not the user's, and its extension would sign as someone else. */
    @Test
    fun aSecondPageEndsTheRun() {
        BrowserSigner.start(open = false, timeoutMs = 5_000).use { page ->
            browsing(page.url) { method, params -> extension(method, params) }
            runBlocking {
                val nip07 = page.signer()
                assertEquals(409, claim(page.url).statusCode())
                val e = assertFailsWith<SignerExceptions> { nip07.sign<Event>(1_700_000_000, 1, emptyArray(), "x") }
                assertTrue("second window" in e.message.orEmpty(), e.message)
            }
        }
        BrowserSigner.start(open = false, timeoutMs = 60_000).use { page ->
            assertEquals(200, claim(page.url).statusCode())
            thread(isDaemon = true) {
                Thread.sleep(300)
                claim(page.url)
            }
            assertFailsWith<SignerExceptions>("also a request that already waits") { runBlocking { page.signer() } }
        }
    }

    private fun waitUntilGone(file: Path) {
        val until = System.nanoTime() + 5_000_000_000
        while (Files.exists(file) && System.nanoTime() < until) Thread.sleep(20)
        assertFalse(Files.exists(file), "$file is left")
    }

    private fun claim(url: String) = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI("${url}claim")).POST(HttpRequest.BodyPublishers.noBody()).build(), BodyHandlers.ofString())

    private fun status(url: String) = (URI(url).toURL().openConnection() as HttpURLConnection).responseCode

    private fun rawStatus(
        url: String,
        headers: String,
    ): Int {
        val uri = URI(url)
        return Socket(uri.host, uri.port).use { socket ->
            socket.getOutputStream().write("GET ${uri.path} HTTP/1.1\r\n$headers\r\nConnection: close\r\n\r\n".encodeToByteArray())
            socket
                .getInputStream()
                .bufferedReader()
                .readLine()
                .split(' ')[1]
                .toInt()
        }
    }

    private companion object {
        const val SESSION = "X-Amy-Session"
    }
}
