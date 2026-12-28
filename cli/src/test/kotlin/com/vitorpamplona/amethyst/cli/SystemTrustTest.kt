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

import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.nio.file.Files
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.X509ExtendedTrustManager
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Private certificate authorities, against a TLS server whose certificate one of them issued. Made with the JDK's keytool. */
class SystemTrustTest {
    private val dir: File = Files.createTempDirectory("amy-ca").toFile()
    private val ca = authority("ca")
    private val stranger = authority("stranger")
    private val server = tlsServer()

    @AfterTest
    fun cleanup() {
        server.stop(0)
        dir.deleteRecursively()
    }

    private fun keytool(vararg args: String) {
        val tool = File(System.getProperty("java.home"), "bin/keytool")
        val process = ProcessBuilder(listOf(tool.path) + args + listOf("-storepass", "changeit", "-keypass", "changeit")).directory(dir).redirectErrorStream(true).start()
        val output = process.inputStream.readBytes().decodeToString()
        check(process.waitFor(60, TimeUnit.SECONDS) && process.exitValue() == 0) { output }
    }

    /** A self-signed CA in `<name>.p12`, its certificate in `<name>.pem`. */
    private fun authority(name: String): File {
        keytool("-genkeypair", "-alias", name, "-keyalg", "EC", "-dname", "CN=$name", "-ext", "bc:c", "-validity", "2", "-keystore", "$name.p12")
        keytool("-exportcert", "-rfc", "-alias", name, "-file", "$name.pem", "-keystore", "$name.p12")
        return File(dir, "$name.pem")
    }

    private fun tlsServer(): HttpsServer {
        keytool("-genkeypair", "-alias", "leaf", "-keyalg", "EC", "-dname", "CN=localhost", "-validity", "2", "-keystore", "leaf.p12")
        keytool("-certreq", "-alias", "leaf", "-file", "leaf.csr", "-keystore", "leaf.p12")
        keytool("-gencert", "-rfc", "-alias", "ca", "-ext", "san=dns:localhost", "-validity", "2", "-infile", "leaf.csr", "-outfile", "leaf.pem", "-keystore", "ca.p12")
        keytool("-importcert", "-noprompt", "-alias", "ca", "-file", "ca.pem", "-keystore", "leaf.p12")
        keytool("-importcert", "-noprompt", "-alias", "leaf", "-file", "leaf.pem", "-keystore", "leaf.p12")
        val keys = KeyStore.getInstance(File(dir, "leaf.p12"), "changeit".toCharArray())
        val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keys, "changeit".toCharArray()) }
        val context = SSLContext.getInstance("TLS").apply { init(managers.keyManagers, null, null) }
        return HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            httpsConfigurator = HttpsConfigurator(context)
            createContext("/") { exchange ->
                exchange.sendResponseHeaders(204, -1)
                exchange.close()
            }
            start()
        }
    }

    private fun trust(
        env: Map<String, String> = emptyMap(),
        system: () -> List<File> = { emptyList() },
    ) = SystemTrust.of(env::get) { system().flatMap(SystemTrust::readPem) }

    private fun reach(
        trust: X509ExtendedTrustManager,
        host: String = "localhost",
    ): Int =
        OkHttpClient
            .Builder()
            .proxy(Proxy.NO_PROXY)
            // The server is on IPv4 alone. Where localhost is ::1 too, that would be tried after a refused
            // certificate, and its "connection refused" reported instead.
            .dns { listOf(InetAddress.getByAddress(it, byteArrayOf(127, 0, 0, 1))) }
            .sslSocketFactory(SystemTrust.socketFactory(trust), trust)
            .build()
            .newCall(Request.Builder().url("https://$host:${server.address.port}/").build())
            .execute()
            .use { it.code }

    @Test
    fun aCertificateNoOneVouchesForIsRefused() {
        assertFailsWith<SSLException> { reach(trust()) }
        assertFailsWith<SSLException> { reach(trust { listOf(stranger) }) }
        assertFailsWith<SSLException> { reach(trust(mapOf("SSL_CERT_FILE" to stranger.path))) }
    }

    @Test
    fun aCaOfTheSystemIsTrusted() {
        assertEquals(204, reach(trust { listOf(ca) }))
        // The name is still checked: the certificate is for localhost.
        assertFailsWith<SSLException> { reach(trust { listOf(ca) }, host = "127.0.0.1") }
    }

    @Test
    fun theVariablesNameTheWholeList() {
        assertEquals(204, reach(trust(mapOf("SSL_CERT_FILE" to ca.path))))
        // Set to restrict trust, they do: what the system trusts is no longer asked.
        assertFailsWith<SSLException> { reach(trust(mapOf("SSL_CERT_FILE" to stranger.path)) { listOf(ca) }) }
        assertEquals(1, trust(mapOf("SSL_CERT_FILE" to ca.path)).acceptedIssuers.size)
        val certificates = File(dir, "certs").apply { mkdirs() }
        ca.copyTo(File(certificates, "0.pem"))
        File(certificates, "junk.pem").writeText("-----BEGIN CERTIFICATE-----\nAAAA\n-----END CERTIFICATE-----\n")
        assertEquals(204, reach(trust(mapOf("SSL_CERT_DIR" to certificates.path))))
    }

    @Test
    fun anUnreadableListFallsBackToTheDefaultsAndNotToTrustingAll() {
        val missing = trust(mapOf("SSL_CERT_FILE" to File(dir, "nope").path))
        assertFailsWith<SSLException> { reach(missing) }
        assertEquals(204, reach(trust(mapOf("SSL_CERT_FILE" to File(dir, "nope").path)) { listOf(ca) }))
    }

    @Test
    fun theSystemsListIsReadOnlyForAStrangersCertificate() {
        var read = 0
        val trust = trust { listOf(ca).also { read++ } }
        assertEquals(0, read)
        repeat(2) { assertEquals(204, reach(trust)) }
        assertEquals(1, read)
    }
}
