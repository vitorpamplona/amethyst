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
package com.vitorpamplona.amethyst.commons.claudecode.containers

import com.vitorpamplona.quartz.utils.Log
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** One connection the proxy allowed or refused, for the workstream's network log. */
data class EgressAttempt(
    val host: String,
    val port: Int,
    val allowed: Boolean,
    val at: Long = System.currentTimeMillis(),
)

/**
 * The way out of a container on the app's internal network: an HTTP proxy (`CONNECT` for HTTPS,
 * forwarding for plain HTTP) that knows each container by its workstream's credentials
 * (`http://<workstream>:<secret>@…` in `HTTPS_PROXY`) and lets a connection through only to the
 * hosts its environment allows ([AgentEnvironment.allows]), read at each connection so a change
 * applies at once. Hostnames are matched; nothing is decrypted.
 */
class EgressProxy(
    private val bindAddress: InetAddress = GitHubProxy.defaultBindAddress(),
) {
    /** Who a secret is, and the environment that decides for it now. */
    class Grant(
        val workstream: String,
        val environment: () -> AgentEnvironment,
        val onAttempt: (EgressAttempt) -> Unit = {},
    )

    private val grants = ConcurrentHashMap<String, Grant>()

    @Volatile
    private var server: ServerSocket? = null
    private val pool = Executors.newVirtualThreadPerTaskExecutor()

    @Synchronized
    fun port(): Int {
        server?.let { return it.localPort }
        val socket = ServerSocket()
        socket.reuseAddress = true
        socket.bind(InetSocketAddress(bindAddress, 0), 256)
        server = socket
        Thread({
            while (!socket.isClosed) {
                val client =
                    try {
                        socket.accept()
                    } catch (_: IOException) {
                        break
                    }
                pool.execute { serve(client) }
            }
        }, "egress-proxy").apply {
            isDaemon = true
            start()
        }
        return socket.localPort
    }

    @Synchronized
    fun stop() {
        server?.close()
        server = null
    }

    fun grant(
        secret: String,
        grant: Grant,
    ) {
        grants[secret] = grant
    }

    fun revoke(secret: String) {
        grants.remove(secret)
    }

    private fun serve(client: Socket) {
        client.use { socket ->
            try {
                socket.soTimeout = HEAD_TIMEOUT_MS
                val input = BufferedInputStream(socket.getInputStream())
                val out = socket.getOutputStream()
                val head = readHead(input) ?: return
                val lines = head.split("\r\n")
                val (method, target) = lines.first().split(' ').let { (it.getOrNull(0) ?: "") to (it.getOrNull(1) ?: "") }
                val headers = lines.drop(1).filter { it.isNotEmpty() }
                val grant = authorize(headers)
                if (grant == null) {
                    respond(out, "407 Proxy Authentication Required", "amethyst: this proxy is for Amethyst's agent containers\n", "Proxy-Authenticate: Basic realm=\"amethyst\"")
                    return
                }
                val (host, port) = if (method == "CONNECT") hostPort(target, 443) else URI.create(target).let { (it.host ?: "") to (if (it.port > 0) it.port else 80) }
                val environment = grant.environment()
                // The proxy dials from this computer: its own loopback (local databases, dev servers, a
                // Docker API) stays out at every level, as it would be from inside the container.
                val allowed = host.isNotEmpty() && environment.allows(host) && !isThisComputer(host)
                grant.onAttempt(EgressAttempt(host, port, allowed))
                if (!allowed) {
                    respond(out, "403 Forbidden", "amethyst: $host is not reachable from environment \"${environment.name}\" (network: ${environment.network.name.lowercase()}). Add it to the environment's allowed domains in Amethyst.\n")
                    return
                }
                val upstream =
                    try {
                        Socket().apply { connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS) }
                    } catch (e: IOException) {
                        respond(out, "502 Bad Gateway", "amethyst: could not reach $host:$port: ${e.message}\n")
                        return
                    }
                upstream.use { up ->
                    socket.soTimeout = 0
                    if (method == "CONNECT") {
                        out.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray())
                        out.flush()
                    } else {
                        // Origin form, without the proxy's headers, one request per connection.
                        val uri = URI.create(target)
                        val path = (uri.rawPath?.ifEmpty { "/" } ?: "/") + (uri.rawQuery?.let { "?$it" } ?: "")
                        val kept = headers.filterNot { it.startsWith("Proxy-", ignoreCase = true) || it.startsWith("Connection:", ignoreCase = true) }
                        val request = "$method $path ${lines.first().substringAfterLast(' ')}\r\n" + (kept + "Connection: close").joinToString("\r\n") + "\r\n\r\n"
                        up.getOutputStream().write(request.toByteArray())
                    }
                    relay(input, out, up)
                }
            } catch (e: IOException) {
                Log.d(TAG) { "Connection ended: ${e.message}" }
            }
        }
    }

    private fun authorize(headers: List<String>): Grant? {
        val value = headers.firstOrNull { it.startsWith("Proxy-Authorization:", ignoreCase = true) }?.substringAfter(':')?.trim() ?: return null
        if (!value.startsWith("Basic ", ignoreCase = true)) return null
        val decoded =
            try {
                String(Base64.getDecoder().decode(value.substring(6).trim()))
            } catch (_: IllegalArgumentException) {
                return null
            }
        val secret = decoded.substringAfter(':', "")
        return grants.entries.firstOrNull { MessageDigest.isEqual(it.key.toByteArray(), secret.toByteArray()) }?.value
    }

    /** Copies both ways until either side ends. */
    private fun relay(
        clientIn: InputStream,
        clientOut: OutputStream,
        upstream: Socket,
    ) {
        val upIn = upstream.getInputStream()
        val upOut = upstream.getOutputStream()
        val back = pool.submit { pump(upIn, clientOut) { clientOut.flush() } }
        pump(clientIn, upOut) {
            try {
                upstream.shutdownOutput()
            } catch (_: IOException) {
            }
        }
        try {
            back.get()
        } catch (_: Exception) {
        }
    }

    private fun pump(
        from: InputStream,
        to: OutputStream,
        done: () -> Unit,
    ) {
        val buffer = ByteArray(64 * 1024)
        try {
            while (true) {
                val n = from.read(buffer)
                if (n < 0) break
                to.write(buffer, 0, n)
                to.flush()
            }
        } catch (_: IOException) {
        } finally {
            done()
        }
    }

    private fun readHead(input: InputStream): String? {
        val out = ByteArrayOutputStream()
        var last4 = 0
        while (out.size() < MAX_HEAD) {
            val b = input.read()
            if (b < 0) return null
            out.write(b)
            last4 = (last4 shl 8) or b
            if (last4 == 0x0d0a0d0a) return out.toString(Charsets.ISO_8859_1).removeSuffix("\r\n\r\n")
        }
        return null
    }

    private fun respond(
        out: OutputStream,
        status: String,
        body: String,
        extraHeader: String? = null,
    ) {
        val bytes = body.toByteArray()
        val head = "HTTP/1.1 $status\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n" + (extraHeader?.let { "$it\r\n" } ?: "") + "\r\n"
        out.write(head.toByteArray())
        out.write(bytes)
        out.flush()
    }

    private fun isThisComputer(host: String): Boolean {
        val h = host.lowercase().trimEnd('.')
        if (h == "localhost" || h.endsWith(".localhost")) return true
        return try {
            InetAddress.getAllByName(h).any { it.isLoopbackAddress || it.isAnyLocalAddress }
        } catch (_: IOException) {
            false
        }
    }

    private fun hostPort(
        target: String,
        defaultPort: Int,
    ): Pair<String, Int> {
        if (target.startsWith("[")) {
            val end = target.indexOf(']')
            return target.substring(1, end) to (target.substring(end + 1).removePrefix(":").toIntOrNull() ?: defaultPort)
        }
        val colon = target.lastIndexOf(':')
        return if (colon > 0) target.substring(0, colon) to (target.substring(colon + 1).toIntOrNull() ?: defaultPort) else target to defaultPort
    }

    companion object {
        private const val TAG = "EgressProxy"
        private const val MAX_HEAD = 64 * 1024
        private const val HEAD_TIMEOUT_MS = 30_000
        private const val CONNECT_TIMEOUT_MS = 20_000
    }
}
