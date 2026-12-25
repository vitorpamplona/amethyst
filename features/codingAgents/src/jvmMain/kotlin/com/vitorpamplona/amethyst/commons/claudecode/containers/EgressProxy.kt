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
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.time.Duration
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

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
    /** The CA the GitHub API's names are signed with, for [GitHubApi]; null to tunnel them like any host. */
    private val certificates: AgentCertificates? = null,
    /** The user's GitHub token, added to the API calls of a workstream that has GitHub ([Grant.github]). */
    private val token: () -> String? = { null },
    private val login: () -> String? = { null },
) {
    /** Who a secret is, and the environment that decides for it now. */
    class Grant(
        val workstream: String,
        val environment: () -> AgentEnvironment,
        val onAttempt: (EgressAttempt) -> Unit = {},
        /** The workstream's repositories, `owner/name` lower case, when it may call the GitHub API with the user's token. */
        val github: () -> Set<String>? = { null },
    )

    private val http: HttpClient by lazy { HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build() }

    private val apiContext: SSLContext? by lazy { certificates?.serverContext(GITHUB_API_HOSTS) }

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
                // The GitHub API, for a workstream that has GitHub: read here, the user's token added, as the web's proxy does.
                val repos = grant.github()
                val context = apiContext
                if (method == "CONNECT" && host.lowercase() in GITHUB_API_HOSTS && repos != null && context != null) {
                    grant.onAttempt(EgressAttempt(host, port, true))
                    socket.soTimeout = 0
                    out.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray())
                    out.flush()
                    serveGitHubApi(socket, context, host.lowercase(), repos)
                    return
                }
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

    /**
     * Answers the GitHub API calls on [socket] as [host], over TLS signed by the app's CA: each
     * request checked ([GitHubApiRules]) and sent on to the real API with the user's token, the
     * container's placeholder dropped. HTTP/1.1, one request after another, until the client closes.
     */
    private fun serveGitHubApi(
        socket: Socket,
        context: SSLContext,
        host: String,
        repos: Set<String>,
    ) {
        val tls = context.socketFactory.createSocket(socket, host, socket.port, false) as SSLSocket
        tls.useClientMode = false
        tls.use { s ->
            val input = BufferedInputStream(s.inputStream)
            val out = s.outputStream
            while (true) {
                val head = readHead(input) ?: return
                val lines = head.split("\r\n")
                val parts = lines.first().split(' ')
                val method = parts.getOrNull(0) ?: return
                val path = parts.getOrNull(1) ?: return
                val headers = lines.drop(1).filter { ':' in it }.map { it.substringBefore(':').trim() to it.substringAfter(':').trim() }
                val length = headers.firstOrNull { it.first.equals("Content-Length", true) }?.second?.toLongOrNull() ?: 0
                if (length > MAX_API_BODY) return
                val body = if (length > 0) input.readNBytes(length.toInt()) else null
                val close = headers.any { it.first.equals("Connection", true) && it.second.equals("close", true) }
                val refusal = GitHubApiRules.refusal(method, path, body, repos, login())
                if (refusal != null) {
                    val text = "{\"message\":\"amethyst: ${refusal.replace("\"", "'")}\"}"
                    respond(out, "403 Forbidden", text, contentType = "application/json")
                    return
                }
                val request = HttpRequest.newBuilder(URI.create("https://$host$path")).timeout(Duration.ofMinutes(5))
                headers.forEach { (name, value) ->
                    if (name.lowercase() !in DROPPED_REQUEST_HEADERS) request.header(name, value)
                }
                token()?.let { request.header("Authorization", "token $it") }
                request.method(method, if (body != null) HttpRequest.BodyPublishers.ofByteArray(body) else HttpRequest.BodyPublishers.noBody())
                val response =
                    try {
                        http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray())
                    } catch (e: IOException) {
                        respond(out, "502 Bad Gateway", "amethyst: could not reach $host: ${e.message}\n")
                        return
                    }
                val bytes = response.body()
                val reply = StringBuilder("HTTP/1.1 ${response.statusCode()} ${reason(response.statusCode())}\r\n")
                response.headers().map().forEach { (name, values) ->
                    if (name.lowercase() !in DROPPED_RESPONSE_HEADERS && !name.startsWith(":")) values.forEach { reply.append("$name: $it\r\n") }
                }
                reply.append("Content-Length: ${bytes.size}\r\n")
                if (close) reply.append("Connection: close\r\n")
                reply.append("\r\n")
                out.write(reply.toString().toByteArray(Charsets.ISO_8859_1))
                out.write(bytes)
                out.flush()
                if (close) return
            }
        }
    }

    private fun reason(code: Int) =
        when (code) {
            200 -> "OK"
            201 -> "Created"
            204 -> "No Content"
            304 -> "Not Modified"
            401 -> "Unauthorized"
            403 -> "Forbidden"
            404 -> "Not Found"
            422 -> "Unprocessable Entity"
            else -> "Status"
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
        contentType: String = "text/plain; charset=utf-8",
    ) {
        val bytes = body.toByteArray()
        val head = "HTTP/1.1 $status\r\nContent-Type: $contentType\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n" + (extraHeader?.let { "$it\r\n" } ?: "") + "\r\n"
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

        /** The GitHub API's names: read by the proxy, the user's token added. */
        val GITHUB_API_HOSTS = listOf("api.github.com", "uploads.github.com")
        private const val MAX_API_BODY = 64L shl 20
        private val DROPPED_REQUEST_HEADERS = setOf("authorization", "host", "connection", "content-length", "expect", "upgrade", "proxy-authorization", "proxy-connection", "keep-alive", "transfer-encoding", "te")
        private val DROPPED_RESPONSE_HEADERS = setOf("content-length", "transfer-encoding", "connection", "keep-alive")
        private const val MAX_HEAD = 64 * 1024
        private const val HEAD_TIMEOUT_MS = 30_000
        private const val CONNECT_TIMEOUT_MS = 20_000
    }
}
