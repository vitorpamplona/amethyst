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

import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.Executors

/**
 * GitHub's git smart HTTP for tests: `git http-backend` over bare repositories at
 * `<root>/<owner>/<name>.git`, pushes allowed, every request's Authorization header remembered.
 */
class FakeGitHub(
    val root: File,
) : AutoCloseable {
    val authorizations = mutableListOf<String?>()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 16)

    init {
        server.createContext("/") { exchange ->
            synchronized(authorizations) { authorizations += exchange.requestHeaders.getFirst("Authorization") }
            val backend =
                ProcessBuilder("git", "http-backend")
                    .apply {
                        environment().putAll(
                            mapOf(
                                "GIT_PROJECT_ROOT" to root.absolutePath,
                                "GIT_HTTP_EXPORT_ALL" to "1",
                                "REQUEST_METHOD" to exchange.requestMethod,
                                "PATH_INFO" to exchange.requestURI.rawPath,
                                "QUERY_STRING" to (exchange.requestURI.rawQuery ?: ""),
                                "CONTENT_TYPE" to (exchange.requestHeaders.getFirst("Content-Type") ?: ""),
                                "HTTP_CONTENT_ENCODING" to (exchange.requestHeaders.getFirst("Content-Encoding") ?: ""),
                                "GIT_PROTOCOL" to (exchange.requestHeaders.getFirst("Git-Protocol") ?: ""),
                                "REMOTE_USER" to "test",
                                "REMOTE_ADDR" to "127.0.0.1",
                            ),
                        )
                    }.start()
            val writer =
                Thread {
                    backend.outputStream.use { out -> exchange.requestBody.copyTo(out) }
                }.apply { start() }
            val output = backend.inputStream.readAllBytes()
            writer.join()
            backend.waitFor()
            // CGI: headers, a blank line, the body.
            val split = indexOfBlankLine(output)
            val headers = String(output, 0, split.first).lines().filter { it.isNotBlank() }
            var status = 200
            headers.forEach { line ->
                val name = line.substringBefore(':').trim()
                val value = line.substringAfter(':').trim()
                if (name.equals("Status", ignoreCase = true)) status = value.substringBefore(' ').toInt() else exchange.responseHeaders.add(name, value)
            }
            val body = output.copyOfRange(split.second, output.size)
            exchange.sendResponseHeaders(status, if (body.isEmpty()) -1 else body.size.toLong())
            if (body.isNotEmpty()) exchange.responseBody.write(body)
            exchange.close()
        }
        server.executor = Executors.newCachedThreadPool()
        server.start()
    }

    val url get() = "http://127.0.0.1:${server.address.port}"

    /** A bare repository `owner/name` with one commit on main, pushes allowed. Its folder. */
    fun repo(
        owner: String,
        name: String,
    ): File {
        val bare = File(root, "$owner/$name.git")
        val seed = File(root.parentFile, "seed-$owner-$name").apply { mkdirs() }
        git(root, "init", "--quiet", "--bare", "--initial-branch=main", bare.absolutePath)
        git(bare, "config", "http.receivepack", "true")
        git(seed, "init", "--quiet", "--initial-branch=main")
        File(seed, "README.md").writeText("$name\n")
        git(seed, "add", ".")
        git(seed, "-c", "user.name=t", "-c", "user.email=t@t", "commit", "--quiet", "-m", "init")
        git(bare, "fetch", "--quiet", seed.absolutePath, "main:main")
        return bare
    }

    fun head(
        bare: File,
        branch: String,
    ): String? {
        val p = ProcessBuilder("git", "rev-parse", "--verify", "--quiet", "refs/heads/$branch").directory(bare).start()
        val out =
            p.inputStream
                .bufferedReader()
                .readText()
                .trim()
        return if (p.waitFor() == 0) out else null
    }

    override fun close() = server.stop(0)

    companion object {
        fun git(
            dir: File,
            vararg args: String,
        ) {
            val p = ProcessBuilder(listOf("git") + args).directory(dir).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            check(p.waitFor() == 0) { "git ${args.joinToString(" ")}: $out" }
        }

        private fun indexOfBlankLine(bytes: ByteArray): Pair<Int, Int> {
            val out = ByteArrayOutputStream()
            for (i in 0 until bytes.size - 1) {
                if (bytes[i] == '\n'.code.toByte() && bytes[i + 1] == '\n'.code.toByte()) return i to i + 2
                if (i + 3 < bytes.size && bytes[i] == '\r'.code.toByte() && bytes[i + 1] == '\n'.code.toByte() && bytes[i + 2] == '\r'.code.toByte() && bytes[i + 3] == '\n'.code.toByte()) return i to i + 4
            }
            out.close()
            return bytes.size to bytes.size
        }
    }
}
