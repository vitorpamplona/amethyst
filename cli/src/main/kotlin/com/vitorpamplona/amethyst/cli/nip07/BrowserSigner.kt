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
package com.vitorpamplona.amethyst.cli.nip07

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import com.vitorpamplona.amethyst.cli.AwaitTimeout
import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.withoutKeys
import com.vitorpamplona.amethyst.commons.domain.nip07.Nip07Page
import com.vitorpamplona.amethyst.commons.domain.nip07.NostrSignerNip07
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.Volatile

/**
 * `--nip07`: serves a page on this machine and asks the browser extension installed there to sign. The
 * page polls `next` for a request, calls `window.nostr`, and posts the answer to `result`.
 *
 * Only one page may talk to it, and it has to be the user's: whoever answers `getPublicKey` decides
 * which account this run signs as, and sees every text it encrypts.
 *
 * - It listens on the loopback address, under a path no other page can guess, and answers no request
 *   made under another host name (DNS rebinding) or from another origin.
 * - The path is never on a command line, which every user of the machine can read: the browser is told to
 *   open a file only this user can read ([opener]), which leads to the page and is gone once that loaded.
 * - The first page that finds an extension claims a session, and only that session gets requests. A second
 *   claim means that two pages know the path, and this run can't tell which one is the user's: it ends
 *   with an error, rather than go on with a key that may be someone else's.
 */
class BrowserSigner private constructor(
    private val server: HttpServer,
    private val timeoutMs: Long,
) : Nip07Page,
    AutoCloseable {
    private val authority = "127.0.0.1:${server.address.port}"
    private val path = "/${RandomInstance.bytes(16).toHexKey()}/"
    val url: String = "http://$authority$path"

    private val requests = LinkedBlockingQueue<JsonObject>()
    private val pending = ConcurrentHashMap<String, CompletableDeferred<JsonObject>>()
    private val executor = Executors.newVirtualThreadPerTaskExecutor()

    /** The secret of the page that signs, once there is one. */
    private val session = AtomicReference<String>()

    /** Why this signer can't be used any more: two pages claimed it. */
    @Volatile
    private var refused: SignerExceptions? = null

    /** The file the browser was told to open, until the page has loaded. */
    private val opener = AtomicReference<Path>()
    private val cleanup = Thread { deleteOpener() }.also(Runtime.getRuntime()::addShutdownHook)

    private fun listen() {
        server.executor = executor
        server.createContext("/") { exchange -> exchange.use(::answer) }
        server.start()
    }

    /** The account the extension holds, asked once. */
    suspend fun signer(): NostrSignerNip07 = NostrSignerNip07.connect(this)

    override suspend fun call(
        method: String,
        params: JsonArray,
    ): JsonElement {
        val id = RandomInstance.bytes(8).toHexKey()
        val answer = CompletableDeferred<JsonObject>()
        pending[id] = answer
        // Read after `pending` has the answer: a claim refused in between fails either this or that.
        refused?.let {
            pending.remove(id)
            throw it
        }
        val request =
            buildJsonObject {
                put("id", id)
                put("method", method)
                put("params", params)
            }
        try {
            requests.put(request)
            val said =
                withTimeoutOrNull(timeoutMs) { answer.await() }
                    ?: throw AwaitTimeout("no answer to $method from the browser in ${timeoutMs / 1000}s: open $url in one with a NIP-07 extension")
            val error = (said["error"] as? JsonPrimitive)?.contentOrNull
            if (!error.isNullOrEmpty()) throw SignerExceptions.CouldNotPerformException("the NIP-07 extension refused $method: $error")
            return said["result"] ?: JsonNull
        } finally {
            requests.remove(request)
            pending.remove(id)
        }
    }

    private fun answer(exchange: HttpExchange) {
        val origin = exchange.requestHeaders.getFirst("Origin")
        val ours = exchange.requestHeaders.getFirst("Host") == authority && (origin == null || origin == "http://$authority")
        val asked = exchange.requestURI.path
        try {
            when {
                !ours || !asked.startsWith(path) -> exchange.sendResponseHeaders(404, NO_BODY)
                exchange.requestMethod == "GET" && asked == path -> page(exchange)
                exchange.requestMethod == "POST" && asked == path + "claim" -> claim(exchange)
                !isSession(exchange) -> exchange.sendResponseHeaders(403, NO_BODY)
                exchange.requestMethod == "GET" && asked == path + "next" -> next(exchange)
                exchange.requestMethod == "POST" && asked == path + "result" -> result(exchange)
                else -> exchange.sendResponseHeaders(404, NO_BODY)
            }
        } catch (e: IOException) {
            Log.d(TAG) { "the browser went away: ${e.message}" }
        }
    }

    private fun page(exchange: HttpExchange) {
        reply(exchange, "text/html; charset=utf-8", PAGE)
        deleteOpener()
    }

    /** Makes the page that asks the one that signs. It keeps the session in its tab, so a reload goes on with it. */
    private fun claim(exchange: HttpExchange) {
        val secret = RandomInstance.bytes(16).toHexKey()
        if (session.compareAndSet(null, secret)) return reply(exchange, "text/plain", secret.encodeToByteArray())
        exchange.sendResponseHeaders(409, NO_BODY)
        val why = SignerExceptions.CouldNotPerformException("the signer page was opened in a second window, so amy stopped: it can't tell which one is yours. Close both and run the command again")
        refused = why
        System.err.println("[nip07] ${why.message}")
        pending.values.forEach { it.completeExceptionally(why) }
    }

    private fun isSession(exchange: HttpExchange): Boolean {
        val given = exchange.requestHeaders.getFirst(SESSION_HEADER) ?: return false
        val secret = session.get() ?: return false
        return refused == null && MessageDigest.isEqual(given.encodeToByteArray(), secret.encodeToByteArray())
    }

    /** Holds the page's request until there is something to ask, or it is time to ask again. */
    private fun next(exchange: HttpExchange) {
        val request = requests.poll(POLL_SECS, TimeUnit.SECONDS) ?: return exchange.sendResponseHeaders(204, NO_BODY)
        try {
            reply(exchange, "application/json", request.toString().encodeToByteArray())
        } catch (e: IOException) {
            // A page closed or reloaded while it waited: the next one gets the request.
            requests.put(request)
            throw e
        }
    }

    private fun result(exchange: HttpExchange) {
        val body = exchange.requestBody.readNBytes(MAX_ANSWER_BYTES).decodeToString()
        val said = CliJson.parseOrNull(body) as? JsonObject
        val id = (said?.get("id") as? JsonPrimitive)?.contentOrNull
        if (said == null || id == null) return exchange.sendResponseHeaders(400, NO_BODY)
        pending[id]?.complete(said)
        exchange.sendResponseHeaders(204, NO_BODY)
    }

    private fun reply(
        exchange: HttpExchange,
        type: String,
        body: ByteArray,
    ) {
        exchange.responseHeaders.apply {
            set("Content-Type", type)
            set("Cache-Control", "no-store")
            set("Referrer-Policy", "no-referrer")
            set("X-Frame-Options", "DENY")
        }
        exchange.sendResponseHeaders(200, body.size.toLong())
        exchange.responseBody.write(body)
    }

    override fun close() {
        server.stop(0)
        executor.shutdownNow()
        deleteOpener()
        try {
            Runtime.getRuntime().removeShutdownHook(cleanup)
        } catch (e: IllegalStateException) {
            Log.d(TAG) { "shutting down: the hook deletes the file" }
        }
    }

    /** Opens the page in the user's browser, through a file that leads there. */
    private fun open(browse: (Path) -> Unit) {
        try {
            // Made readable to its owner alone.
            val file = Files.createTempFile("amy-signer-", ".html")
            opener.set(file)
            Files.writeString(file, OPENER.replace("URL", url))
            browse(file)
        } catch (e: IOException) {
            Log.w(TAG, "could not open a browser: open the address above yourself", e)
        }
    }

    private fun deleteOpener() {
        val file = opener.getAndSet(null) ?: return
        try {
            Files.deleteIfExists(file)
        } catch (e: IOException) {
            Log.w(TAG, "could not delete $file", e)
        }
    }

    companion object {
        private const val TAG = "BrowserSigner"
        private const val NO_BODY = -1L
        private const val POLL_SECS = 25L
        private const val MAX_ANSWER_BYTES = 4 * 1024 * 1024
        private const val SESSION_HEADER = "X-Amy-Session"

        /** `replace`, so that the way back leads to no file that is gone. */
        private const val OPENER = """<!doctype html><meta charset="utf-8"><meta name="referrer" content="no-referrer"><title>amy signer</title><script>location.replace("URL")</script><noscript><a href="URL">Open the amy signer</a></noscript>"""

        /** Time to find the tab, read the prompt and approve it. */
        private const val ANSWER_TIMEOUT_MS = 120_000L

        private val PAGE: ByteArray by lazy { checkNotNull(BrowserSigner::class.java.getResourceAsStream("/nip07/signer.html")) { "the NIP-07 page is missing from this build" }.use { it.readBytes() } }

        /** Serves the page, prints where it is, and with [open] also opens it. */
        fun start(
            open: Boolean,
            timeoutMs: Long = ANSWER_TIMEOUT_MS,
            browse: (Path) -> Unit = ::openInBrowser,
        ): BrowserSigner {
            val server = HttpServer.create(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), 0), 0)
            val signer = BrowserSigner(server, timeoutMs)
            signer.listen()
            System.err.println("[nip07] signing with the extension in your browser: keep ${signer.url} open there")
            if (open) signer.open(browse)
            return signer
        }

        private fun openInBrowser(page: Path) {
            val os = System.getProperty("os.name").orEmpty().lowercase()
            val command =
                when {
                    "mac" in os -> listOf("open", page.toString())
                    "windows" in os -> listOf("rundll32", "url.dll,FileProtocolHandler", page.toString())
                    else -> listOf("xdg-open", page.toString())
                }
            val _ =
                ProcessBuilder(command)
                    .withoutKeys()
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start()
        }
    }
}
