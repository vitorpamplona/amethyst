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
package com.vitorpamplona.amethyst.cli.commands

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.service.upload.BlossomClient
import com.vitorpamplona.amethyst.commons.service.upload.PartialFiles
import com.vitorpamplona.amethyst.commons.service.upload.SiteBlobServers
import com.vitorpamplona.amethyst.commons.service.upload.SiteFileResult
import com.vitorpamplona.quartz.nip5aStaticWebsites.tags.PathTag
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toOkioPath
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

/**
 * Serves a resolved NIP-5A/5D manifest over a local HTTP server so you can open it in a browser. Each
 * request is resolved through commons' [SiteBlobServers] — the blob is downloaded from the manifest's
 * Blossom servers to a temporary file and **sha256-verified** against the pin before it is served, as
 * the on-device host does. SPA fallback to `index.html` mirrors the host's behavior.
 *
 * Thin assembly over that + commons [BlossomClient] + the JDK HTTP server. NOTE: this serves
 * the **static content** only — a napplet's `window.napplet.*` runtime needs the Android/desktop shell
 * + broker, which this does not provide; use it to inspect that the files load and route correctly.
 */
internal object StaticSiteServe {
    suspend fun serve(
        paths: List<PathTag>,
        servers: SiteBlobServers,
        port: Int,
        blossom: BlossomClient,
    ): Int {
        if (servers.isEmpty()) return StaticSiteFetch.noServers()

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", port), 0)
        val directory = Files.createTempDirectory("amy-site").toFile()
        PartialFiles.shared.track(directory.toOkioPath())
        server.createContext("/") { exchange -> handle(exchange, paths, servers, blossom, directory) }
        // Without one, requests run one after another: a page waits for the sum of its files.
        server.executor = Executors.newVirtualThreadPerTaskExecutor()
        server.start()

        val actualPort = server.address.port
        Output.emit(
            mapOf(
                "serving" to "http://127.0.0.1:$actualPort/",
                "port" to actualPort,
                "paths" to paths.size,
                "servers" to servers.known,
                "note" to "static content only; napplet runtime APIs need the Amethyst host. Ctrl+C to stop.",
            ),
        )

        // Block until the process is interrupted (Ctrl+C), then stop cleanly.
        val done = CountDownLatch(1)
        Runtime.getRuntime().addShutdownHook(
            Thread {
                server.stop(0)
                done.countDown()
            },
        )
        val _ = runCatching { done.await() }
        return 0
    }

    private fun handle(
        exchange: HttpExchange,
        paths: List<PathTag>,
        servers: SiteBlobServers,
        blossom: BlossomClient,
        directory: File,
    ) {
        exchange.use {
            if (!exchange.requestMethod.equals("GET", ignoreCase = true)) {
                exchange.sendResponseHeaders(405, -1)
                return@use
            }
            val requestPath = exchange.requestURI.path
            val file = File(directory, UUID.randomUUID().toString())
            try {
                respond(exchange, requestPath, paths, servers, blossom, file)
            } catch (e: IOException) {
                // The browser went away, or the disk is full: the exchange just ends.
                Log.w(TAG, "could not serve $requestPath", e)
            } finally {
                if (!file.delete() && file.exists()) Log.w(TAG) { "could not delete $file" }
            }
        }
    }

    private fun respond(
        exchange: HttpExchange,
        requestPath: String,
        paths: List<PathTag>,
        servers: SiteBlobServers,
        blossom: BlossomClient,
        file: File,
    ) {
        val target = file.toOkioPath()
        var resolution = runBlocking { servers.resolveInto(blossom, requestPath, paths, target) }
        var status = 200
        // NIP-5A: an unknown path is answered with the site's own /404.html when it ships one.
        if (resolution is SiteFileResult.PathNotInManifest && paths.any { it.path == NOT_FOUND_PAGE }) {
            resolution = runBlocking { servers.resolveInto(blossom, NOT_FOUND_PAGE, paths, target) }
            status = 404
        }
        // SPA fallback: an unknown route falls back to the verified index.html (browsers send Accept: text/html).
        if (resolution !is SiteFileResult.Found && requestPath != "/" && acceptsHtml(exchange)) {
            resolution = runBlocking { servers.resolveInto(blossom, "/", paths, target) }
            status = 200
        }

        if (resolution is SiteFileResult.Found) {
            exchange.responseHeaders.set("Content-Type", resolution.contentType)
            exchange.sendResponseHeaders(status, if (resolution.size == 0L) -1 else resolution.size)
            if (resolution.size > 0) exchange.responseBody.use { out -> file.inputStream().use { it.copyTo(out) } }
        } else {
            val body = "Not found: $requestPath".encodeToByteArray()
            exchange.responseHeaders.set("Content-Type", "text/plain")
            exchange.sendResponseHeaders(404, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
    }

    private fun acceptsHtml(exchange: HttpExchange): Boolean = exchange.requestHeaders.getFirst("Accept")?.contains("text/html", ignoreCase = true) == true

    private const val NOT_FOUND_PAGE = "/404.html"
    private const val TAG = "StaticSiteServe"
}
