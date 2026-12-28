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

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import com.vitorpamplona.amethyst.commons.claudecode.PushScope
import com.vitorpamplona.amethyst.commons.util.deleteRecursivelyQuietly
import com.vitorpamplona.quartz.utils.Log
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.SequenceInputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.security.MessageDigest
import java.time.Duration
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

/** A push the proxy let through or refused, for the workstream's record. */
data class ProxiedPush(
    val repo: String,
    val updates: List<RefUpdate>,
    /** Why each refused ref was refused; empty when the push went to GitHub. */
    val refusals: Map<String, String>,
    /** GitHub's HTTP status, when it went there. */
    val status: Int? = null,
    val at: Long = System.currentTimeMillis(),
)

/**
 * GitHub for the agents in containers, without their holding a credential: git's smart HTTP,
 * forwarded to github.com with the user's own token (`gh auth token`), for the repositories of
 * the workstream whose secret is in the URL and nothing else, as Claude Code on the web's GitHub
 * proxy does. Pushes are read first: each ref update goes through [PushRules] with the workstream's
 * [PushScope], and a push with any refused ref goes nowhere and tells git why.
 *
 * URLs: `http://<host>:<port>/<secret>/github.com/<owner>/<name>.git/…`, which git in the
 * container gets from `url.<that>.insteadOf https://github.com/` ([AgentContainers]).
 */
class GitHubProxy(
    /** The user's GitHub token; null when they aren't logged in to `gh`. */
    private val token: () -> String?,
    /** The user's own GitHub login, whose forks of a workstream's repositories are allowed too. */
    private val login: () -> String? = { null },
    /** The bare mirror of a repository URL, brought up to date: the objects a push builds on. */
    private val mirrorOf: (url: String) -> File?,
    /** Where git's smart HTTP goes: GitHub, or a local server in tests. */
    private val upstream: String = "https://github.com",
    /** Where the proxy listens: this computer only where the runtime reaches it there (macOS, Windows). */
    private val bindAddress: InetAddress = defaultBindAddress(),
) {
    /** What workstream a secret stands for, and what it may reach and push. */
    class Grant(
        val workstream: String,
        /** `owner/name`, lower case. */
        val repos: Set<String>,
        val scope: PushScope,
        val onPush: (ProxiedPush) -> Unit = {},
    )

    private val grants = ConcurrentHashMap<String, Grant>()
    private val http =
        HttpClient
            .newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(20))
            .build()

    @Volatile
    private var server: HttpServer? = null

    /** The port it listens on, starting it on first use. */
    @Synchronized
    fun port(): Int {
        server?.let { return it.address.port }
        val s = HttpServer.create(InetSocketAddress(bindAddress, 0), 64)
        s.createContext("/") { exchange ->
            try {
                handle(exchange)
            } catch (e: Exception) {
                Log.w(TAG, "GitHub proxy request failed", e)
                try {
                    reply(exchange, 502, "amethyst: the GitHub proxy failed: ${e.message}\n")
                } catch (_: IOException) {
                }
            } finally {
                exchange.close()
            }
        }
        s.executor = Executors.newVirtualThreadPerTaskExecutor()
        s.start()
        server = s
        return s.address.port
    }

    @Synchronized
    fun stop() {
        server?.stop(0)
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

    /** The grant [secret] stands for, for the GitHub API calls the egress proxy carries. */
    fun grantOf(secret: String): Grant? = grants[secret]

    private fun handle(exchange: HttpExchange) {
        val path = exchange.requestURI.rawPath
        val parts = path.trimStart('/').split('/')
        // <secret>/github.com/<owner>/<name>[.git]/<rest...>
        if (parts.size < 5 || parts[1] != "github.com") return reply(exchange, 404, "amethyst: not a GitHub repository URL\n")
        val grant = grants.entries.firstOrNull { constantTimeEquals(it.key, parts[0]) }?.value ?: return reply(exchange, 403, "amethyst: this proxy URL is not for a running workstream\n")
        val owner = parts[2]
        val name = parts[3].removeSuffix(".git")
        val slug = "$owner/$name".lowercase()
        if (!allowed(grant, slug)) {
            return reply(exchange, 403, "amethyst: GitHub access to $owner/$name is not enabled for this workstream\n")
        }
        val rest = parts.drop(4).joinToString("/")
        val query = exchange.requestURI.rawQuery
        val target = "$upstream/$owner/$name.git/$rest" + (query?.let { "?$it" } ?: "")
        when {
            rest == "info/refs" && (query?.contains("service=git-upload-pack") == true || query?.contains("service=git-receive-pack") == true) -> forward(exchange, target, null)
            rest == "git-upload-pack" && exchange.requestMethod == "POST" -> forward(exchange, target, exchange.requestBody)
            rest == "git-receive-pack" && exchange.requestMethod == "POST" -> push(exchange, grant, "$owner/$name", target)
            else -> reply(exchange, 403, "amethyst: only git's smart HTTP goes through this proxy\n")
        }
    }

    private fun allowed(
        grant: Grant,
        slug: String,
    ): Boolean {
        if (slug in grant.repos) return true
        // The user's fork of one of them: where a push goes without write access to the original.
        val owner = slug.substringBefore('/')
        val name = slug.substringAfter('/')
        val me = login()?.lowercase() ?: return false
        return owner == me && grant.repos.any { it.substringAfter('/') == name }
    }

    private fun push(
        exchange: HttpExchange,
        grant: Grant,
        repo: String,
        target: String,
    ) {
        // The ref updates in memory, the pack on disk: a push can be gigabytes, and several run at once.
        val pack = Files.createTempFile("amethyst-push", ".pack").toFile()
        try {
            val head = spoolBody(exchange, pack)
            pushSpooled(exchange, grant, repo, target, head, pack)
        } finally {
            if (!pack.delete()) pack.deleteOnExit()
        }
    }

    private fun pushSpooled(
        exchange: HttpExchange,
        grant: Grant,
        repo: String,
        target: String,
        head: ByteArray,
        pack: File,
    ) {
        val request = ReceivePackRequest.parse(head)
        val refusals = LinkedHashMap<String, String>()
        val history = if (PushRules.needsHistory(grant.scope, request.updates)) PushedHistory.open(mirrorOf("https://github.com/$repo.git"), pack) else null
        try {
            request.updates.forEach { update ->
                PushRules.refusal(grant.scope, update) { old, new -> history?.isAncestor(old, new) ?: false }?.let { refusals[update.ref] = it }
            }
        } finally {
            history?.close()
        }
        if (refusals.isNotEmpty()) {
            grant.onPush(ProxiedPush(repo, request.updates, refusals))
            val response = request.refusedResponse(refusals)
            exchange.responseHeaders.add("Content-Type", "application/x-git-receive-pack-result")
            exchange.responseHeaders.add("Cache-Control", "no-cache")
            exchange.sendResponseHeaders(200, response.size.toLong())
            exchange.responseBody.write(response)
            return
        }
        val status = forward(exchange, target, SequenceInputStream(head.inputStream(), pack.inputStream()), decoded = true)
        grant.onPush(ProxiedPush(repo, request.updates, emptyMap(), status))
    }

    /** Sends the request on to GitHub with the user's token and streams the answer back. Its status. */
    private fun forward(
        exchange: HttpExchange,
        target: String,
        body: InputStream?,
        decoded: Boolean = false,
    ): Int {
        val builder = HttpRequest.newBuilder(URI.create(target)).timeout(Duration.ofMinutes(30))
        FORWARDED_HEADERS.forEach { name ->
            if (decoded && name == "Content-Encoding") return@forEach
            exchange.requestHeaders.getFirst(name)?.let { builder.header(name, it) }
        }
        token()?.let { builder.header("Authorization", "Basic " + Base64.getEncoder().encodeToString("x-access-token:$it".toByteArray())) }
        if (body != null) builder.POST(HttpRequest.BodyPublishers.ofInputStream { body }) else builder.GET()
        val response = http.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream())
        RETURNED_HEADERS.forEach { name -> response.headers().firstValue(name).ifPresent { exchange.responseHeaders.add(name, it) } }
        exchange.sendResponseHeaders(response.statusCode(), 0)
        response.body().use { it.copyTo(exchange.responseBody) }
        return response.statusCode()
    }

    /**
     * Reads a receive-pack request: its pkt-lines up to the flush that ends them (and the push
     * options' flush, when there are some) are returned; the pack after them goes to [pack].
     */
    private fun spoolBody(
        exchange: HttpExchange,
        pack: File,
    ): ByteArray {
        val raw = exchange.requestBody
        val stream = if (exchange.requestHeaders.getFirst("Content-Encoding")?.equals("gzip", ignoreCase = true) == true) GZIPInputStream(raw) else raw
        val head = ByteArrayOutputStream()
        var flushes = 0
        var pushOptions = false
        while (true) {
            val len = String(stream.readNBytes(4)).takeIf { it.length == 4 }?.toIntOrNull(16) ?: break
            head.write("%04x".format(len).toByteArray())
            if (len == 0) {
                flushes++
                if (flushes == 1 && pushOptions) continue
                break
            }
            if (len > MAX_PKT) throw IOException("a pkt-line of $len bytes")
            val line = stream.readNBytes(len - 4)
            if (flushes == 0 && line.contains(0)) pushOptions = "push-options" in String(line).substringAfter('\u0000')
            head.write(line)
        }
        var total = 0L
        pack.outputStream().use { out ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = stream.read(buffer)
                if (n < 0) break
                total += n
                if (total > MAX_PUSH_BYTES) throw IOException("a push over ${MAX_PUSH_BYTES shr 20} MB")
                out.write(buffer, 0, n)
            }
        }
        return head.toByteArray()
    }

    private fun reply(
        exchange: HttpExchange,
        status: Int,
        text: String,
    ) {
        val bytes = text.toByteArray()
        exchange.responseHeaders.add("Content-Type", "text/plain; charset=utf-8")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.write(bytes)
    }

    companion object {
        private const val TAG = "GitHubProxy"
        private const val MAX_PUSH_BYTES = 2L shl 30
        private const val MAX_PKT = 65_520
        private val FORWARDED_HEADERS = listOf("Content-Type", "Content-Encoding", "Accept", "Git-Protocol", "User-Agent")
        private val RETURNED_HEADERS = listOf("Content-Type", "Cache-Control", "Expires", "Pragma")

        fun defaultBindAddress(): InetAddress {
            val os = System.getProperty("os.name").lowercase()
            // Docker Desktop and OrbStack bring host.docker.internal to this computer's loopback; a
            // Linux runtime reaches the host through its bridge, so it listens there too (the secret guards it).
            return if (os.contains("mac") || os.contains("win")) InetAddress.getLoopbackAddress() else InetAddress.getByName("0.0.0.0")
        }

        private fun constantTimeEquals(
            a: String,
            b: String,
        ) = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())
    }
}

/**
 * A `git-receive-pack` request: its ref updates, the client's capabilities, and the pack. Read
 * from git's pkt-lines: `<old> <new> <ref>\0<capabilities>` first, one update per line, a flush,
 * push options and a flush when the client sends them, then the pack.
 */
class ReceivePackRequest(
    val updates: List<RefUpdate>,
    val capabilities: Set<String>,
    val pack: ByteArray,
) {
    /** git's report-status for a push refused whole: each refused ref with its reason, the rest not pushed with it. */
    fun refusedResponse(refusals: Map<String, String>): ByteArray {
        val report = ByteArrayOutputStream()
        report.write(pkt("unpack ok\n"))
        updates.forEach { u ->
            val reason = refusals[u.ref] ?: "not pushed: another ref in this push was refused"
            report.write(pkt("ng ${u.ref} ${reason.replace('\n', ' ')}\n"))
        }
        report.write(FLUSH)
        if ("side-band-64k" !in capabilities && "side-band" !in capabilities) return report.toByteArray()
        val out = ByteArrayOutputStream()
        refusals.forEach { (ref, why) -> out.write(pkt(byteArrayOf(2) + "amethyst: not pushed: $ref: $why\n".toByteArray())) }
        report
            .toByteArray()
            .toList()
            .chunked(SIDEBAND_CHUNK)
            .forEach { out.write(pkt(byteArrayOf(1) + it.toByteArray())) }
        out.write(FLUSH)
        return out.toByteArray()
    }

    companion object {
        private val FLUSH = "0000".toByteArray()
        private const val SIDEBAND_CHUNK = 65_000

        fun pkt(text: String) = pkt(text.toByteArray())

        fun pkt(payload: ByteArray): ByteArray = "%04x".format(payload.size + 4).toByteArray() + payload

        fun parse(body: ByteArray): ReceivePackRequest {
            val updates = ArrayList<RefUpdate>()
            var capabilities = emptySet<String>()
            var i = 0
            var flushes = 0
            while (i + 4 <= body.size) {
                val len = String(body, i, 4).toInt(16)
                if (len == 0) {
                    i += 4
                    flushes++
                    // Push options follow the first flush, when the client asked for them, and end in a second.
                    if (flushes == 1 && "push-options" in capabilities) continue
                    break
                }
                val line = String(body, i + 4, len - 4).trimEnd('\n')
                i += len
                if (flushes > 0) continue
                val parts = line.split('\u0000', limit = 2)
                if (parts.size == 2) capabilities = parts[1].split(' ').filter { it.isNotEmpty() }.toSet()
                val words = parts[0].split(' ')
                if (words.size >= 3 && words[0].length >= 40) updates += RefUpdate(words[0], words[1], words[2])
            }
            return ReceivePackRequest(updates, capabilities, body.copyOfRange(i.coerceAtMost(body.size), body.size))
        }
    }
}

/**
 * The commits a push brings, readable beside the mirror's: its pack indexed into a scratch bare
 * repository that borrows the mirror's objects, so ancestry can be asked before anything reaches
 * GitHub.
 */
class PushedHistory private constructor(
    private val dir: File,
) : AutoCloseable {
    fun isAncestor(
        old: String,
        new: String,
    ): Boolean = git(dir, listOf("merge-base", "--is-ancestor", old, new)).first == 0

    override fun close() {
        if (!FileSystem.SYSTEM.deleteRecursivelyQuietly(dir.toOkioPath())) Log.w("GitHubProxy") { "could not delete $dir" }
    }

    companion object {
        fun open(
            mirror: File?,
            pack: File,
        ): PushedHistory {
            val dir = Files.createTempDirectory("amethyst-push").toFile()
            git(dir, listOf("init", "--quiet", "--bare", dir.absolutePath))
            if (mirror != null) File(dir, "objects/info/alternates").writeText(File(mirror, "objects").absolutePath + "\n")
            if (pack.length() > 12) git(dir, listOf("index-pack", "--stdin", "--fix-thin"), pack)
            return PushedHistory(dir)
        }

        private fun git(
            dir: File,
            args: List<String>,
            input: File? = null,
        ): Pair<Int, String> {
            val p = ProcessBuilder(listOf("git") + args).directory(dir).redirectErrorStream(true).start()
            val reader = Thread { p.inputStream.readAllBytes() }.apply { start() }
            p.outputStream.use { out -> input?.inputStream()?.use { it.copyTo(out) } }
            if (!p.waitFor(5, TimeUnit.MINUTES)) {
                p.destroyForcibly()
                return -1 to "timed out"
            }
            reader.join()
            return p.exitValue() to ""
        }
    }
}
