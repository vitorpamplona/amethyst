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
package com.vitorpamplona.amethyst.commons.service.http

import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.GZIPOutputStream
import kotlin.concurrent.thread

/**
 * A one-file HTTP/1.1 server on 127.0.0.1 for tests that need real sockets (gzip, redirects,
 * endless bodies), without MockWebServer, which `commons` doesn't depend on. Every response
 * closes its connection. [handler] writes the status line, headers and body itself.
 */
class TinyHttpServer(
    private val handler: (request: TinyRequest, out: OutputStream) -> Unit,
) : AutoCloseable {
    class TinyRequest(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
    ) {
        fun header(name: String): String? = headers[name.lowercase()]
    }

    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    val requests = CopyOnWriteArrayList<TinyRequest>()

    val port: Int get() = server.localPort

    fun url(path: String) = "http://127.0.0.1:$port$path"

    init {
        thread(isDaemon = true, name = "tiny-http") {
            while (!server.isClosed) {
                val socket =
                    try {
                        server.accept()
                    } catch (_: IOException) {
                        break
                    }
                thread(isDaemon = true) { serve(socket) }
            }
        }
    }

    private fun serve(socket: Socket) {
        socket.use {
            try {
                val input = it.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                val requestLine = input.readLine() ?: return
                val headers = mutableMapOf<String, String>()
                while (true) {
                    val line = input.readLine() ?: break
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                }
                val parts = requestLine.split(' ')
                val request = TinyRequest(parts[0], parts.getOrElse(1) { "/" }, headers)
                requests.add(request)
                val out = it.getOutputStream().buffered()
                handler(request, out)
                out.flush()
            } catch (_: IOException) {
                // The client hung up: expected when it refuses a body.
            }
        }
    }

    override fun close() = server.close()

    companion object {
        fun OutputStream.head(
            status: String = "200 OK",
            vararg headers: Pair<String, String>,
        ) {
            val text =
                buildString {
                    append("HTTP/1.1 ").append(status).append("\r\n")
                    headers.forEach { (k, v) -> append(k).append(": ").append(v).append("\r\n") }
                    append("Connection: close\r\n\r\n")
                }
            write(text.toByteArray(Charsets.ISO_8859_1))
        }

        /** Writes zeros, gzipped, until the client hangs up or [limit] inflated bytes went out. */
        fun OutputStream.endlessGzip(limit: Long = Long.MAX_VALUE) {
            val gzip = GZIPOutputStream(this, 64 * 1024)
            val zeros = ByteArray(64 * 1024)
            var sent = 0L
            while (sent < limit) {
                gzip.write(zeros)
                sent += zeros.size
            }
            gzip.finish()
        }

        /** Writes zeros until the client hangs up or [limit] bytes went out. */
        fun OutputStream.endless(limit: Long = Long.MAX_VALUE) {
            val zeros = ByteArray(64 * 1024)
            var sent = 0L
            while (sent < limit) {
                write(zeros)
                sent += zeros.size
            }
        }
    }
}
