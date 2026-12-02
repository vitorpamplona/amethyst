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

import okhttp3.tls.HandshakeCertificates
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.Socket
import java.nio.file.Files
import java.util.Base64
import javax.net.ssl.SSLSocket
import kotlin.test.Test
import kotlin.test.assertTrue

/** The egress proxy answering as api.github.com, signed by the app's CA, as a container's gh sees it. */
class GitHubApiInterceptionTest {
    private fun call(
        proxyPort: Int,
        certificates: AgentCertificates,
        request: String,
    ): String {
        Socket(InetAddress.getLoopbackAddress(), proxyPort).use { raw ->
            val auth = Base64.getEncoder().encodeToString("ws:s3cret".toByteArray())
            raw.getOutputStream().write("CONNECT api.github.com:443 HTTP/1.1\r\nHost: api.github.com:443\r\nProxy-Authorization: Basic $auth\r\n\r\n".toByteArray())
            val reader = BufferedReader(InputStreamReader(raw.getInputStream()))
            val status = reader.readLine()
            assertTrue(status.contains("200"), status)
            while (reader.readLine().isNotEmpty()) Unit
            // Trusting only the app's CA: the proxy's answer must be signed by it.
            val trust = HandshakeCertificates.Builder().addTrustedCertificate(certificates.authority.certificate).build()
            val tls = trust.sslSocketFactory().createSocket(raw, "api.github.com", 443, false) as SSLSocket
            tls.startHandshake()
            tls.outputStream.write(request.toByteArray())
            tls.outputStream.flush()
            return tls.inputStream.readBytes().decodeToString()
        }
    }

    @Test
    fun aMergeFromAContainerIsRefusedThere() {
        val certificates = AgentCertificates(Files.createTempDirectory("ca").toFile())
        val proxy = EgressProxy(certificates = certificates, token = { "real-token" })
        proxy.grant("s3cret", EgressProxy.Grant("ws", { AgentEnvironment("e", "E", network = NetworkLevel.NONE) }, github = { setOf("o/app") }))
        try {
            val body = """{"query":"mutation { mergePullRequest(input: {}) { clientMutationId } }"}"""
            val answer =
                call(
                    proxy.port(),
                    certificates,
                    "POST /graphql HTTP/1.1\r\nHost: api.github.com\r\nAuthorization: token proxy-injected\r\nContent-Type: application/json\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body",
                )
            assertTrue(answer.startsWith("HTTP/1.1 403"), answer)
            assertTrue("mergePullRequest is the user's to do from Amethyst" in answer, answer)
        } finally {
            proxy.stop()
        }
    }

    /** Reaches the real api.github.com: `AGENT_CONTAINER_LIVE=1`. */
    @Test
    fun aReadGoesToGitHub() {
        if (System.getenv("AGENT_CONTAINER_LIVE") != "1") return
        val certificates = AgentCertificates(Files.createTempDirectory("ca").toFile())
        val proxy = EgressProxy(certificates = certificates, token = { null })
        proxy.grant("s3cret", EgressProxy.Grant("ws", { AgentEnvironment("e", "E", network = NetworkLevel.NONE) }, github = { setOf("o/app") }))
        try {
            val answer = call(proxy.port(), certificates, "GET /zen HTTP/1.1\r\nHost: api.github.com\r\nUser-Agent: amethyst-test\r\nConnection: close\r\n\r\n")
            assertTrue(answer.startsWith("HTTP/1.1 200"), answer.take(300))
        } finally {
            proxy.stop()
        }
    }
}
