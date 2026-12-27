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

import com.vitorpamplona.quartz.utils.Log
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.net.Socket
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedTrustManager

/**
 * Which certificate authorities amy trusts, for every OkHttp client ([LocalOnly.httpClientBuilder]):
 *
 * - with `javax.net.ssl.trustStore` set, that store alone, as in any JVM;
 * - with `SSL_CERT_FILE` or `SSL_CERT_DIR` set, the PEM certificates there **instead of** the default
 *   ones, as curl, OpenSSL and nak read them;
 * - else Java's own list, and for a chain it does not know, the operating system's store too, where a
 *   company's or a developer's own CA is installed.
 *
 * A certificate is always checked; only the list of who may issue one changes. QUIC (audio rooms) has
 * its own TLS and does not read this.
 */
internal object SystemTrust {
    private const val TAG = "SystemTrust"

    /** Where the Linux distributions and BSDs keep their bundle; the first one there is the system's. */
    private val BUNDLES =
        listOf(
            "/etc/ssl/certs/ca-certificates.crt",
            "/etc/pki/tls/certs/ca-bundle.crt",
            "/etc/ssl/ca-bundle.pem",
            "/etc/pki/tls/cacert.pem",
            "/etc/pki/ca-trust/extracted/pem/tls-ca-bundle.pem",
            "/etc/ssl/cert.pem",
        )

    private val shared: X509ExtendedTrustManager? by lazy {
        if (System.getProperty("javax.net.ssl.trustStore").isNullOrBlank()) {
            of(System::getenv) { OsCertificates.read() }
        } else {
            null
        }
    }

    // One for the process: a client of its own would parse the roots again.
    private val factory by lazy { shared?.let(::socketFactory) }

    fun install(builder: OkHttpClient.Builder) {
        factory?.let { builder.sslSocketFactory(it, shared!!) }
    }

    fun socketFactory(trust: X509ExtendedTrustManager) = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }.socketFactory

    /** What [env] and the operating system's certificates ([system], read only when needed) make of it. */
    fun of(
        env: (String) -> String?,
        system: () -> List<X509Certificate>,
    ): X509ExtendedTrustManager {
        named(env)?.let { return managerOf(it) }
        return WithSystemRoots(javaDefault()) {
            // Java's list was already asked, so only what it lacks is worth adding.
            system().ifEmpty { null }?.let(::managerOf)
        }
    }

    /** The certificates the variables point at, or null when they aren't set or nothing there can be read. */
    private fun named(env: (String) -> String?): List<X509Certificate>? {
        val file = env("SSL_CERT_FILE")?.takeIf { it.isNotBlank() }
        val directories = env("SSL_CERT_DIR")?.takeIf { it.isNotBlank() }
        if (file == null && directories == null) return null
        val found = mutableListOf<X509Certificate>()
        if (file != null) {
            val certificates = readPem(File(file))
            if (certificates.isEmpty()) System.err.println("[amy] SSL_CERT_FILE: no certificate could be read from $file")
            found += certificates
        }
        if (directories != null) {
            val certificates =
                directories.split(File.pathSeparatorChar).flatMap { directory ->
                    File(directory)
                        .listFiles()
                        .orEmpty()
                        .filter { it.isFile }
                        .flatMap(::readPem)
                }
            if (certificates.isEmpty()) System.err.println("[amy] SSL_CERT_DIR: no certificate could be read from $directories")
            found += certificates
        }
        if (found.isEmpty()) System.err.println("[amy] using the default certificate authorities")
        return found.ifEmpty { null }
    }

    /** Every certificate of a PEM file that parses. One that doesn't costs only itself. */
    fun readPem(file: File): List<X509Certificate> {
        val text =
            try {
                file.readText(Charsets.ISO_8859_1)
            } catch (e: IOException) {
                Log.d(TAG, "could not read $file", e)
                return emptyList()
            }
        val factory = CertificateFactory.getInstance("X.509")
        return PEM
            .findAll(text)
            .mapNotNull { block ->
                try {
                    factory.generateCertificate(block.value.byteInputStream()) as? X509Certificate
                } catch (e: CertificateException) {
                    Log.d(TAG, "skipping a certificate of $file", e)
                    null
                }
            }.toList()
    }

    private val PEM = Regex("-----BEGIN CERTIFICATE-----[^-]+-----END CERTIFICATE-----")

    private fun managerOf(certificates: List<X509Certificate>): X509ExtendedTrustManager {
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
        certificates.distinct().forEachIndexed { i, certificate -> store.setCertificateEntry("ca-$i", certificate) }
        return managerOf(store)
    }

    private fun javaDefault() = managerOf(null as KeyStore?)

    private fun managerOf(store: KeyStore?): X509ExtendedTrustManager {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(store) }
        return factory.trustManagers.filterIsInstance<X509ExtendedTrustManager>().first()
    }

    /** The certificate authorities the operating system trusts, as each one keeps them. */
    private object OsCertificates {
        fun read(): List<X509Certificate> {
            val os = System.getProperty("os.name").lowercase()
            return when {
                "mac" in os -> {
                    keyStore("KeychainStore-ROOT") + keyStore("KeychainStore")
                }

                // Windows-ROOT alone: Windows-MY holds the user's own certificates, which vouch for no one.
                "windows" in os -> {
                    keyStore("Windows-ROOT")
                }

                else -> {
                    BUNDLES
                        .map(::File)
                        .firstOrNull { it.isFile }
                        ?.let(::readPem)
                        .orEmpty()
                }
            }
        }

        private fun keyStore(type: String): List<X509Certificate> =
            try {
                val store = KeyStore.getInstance(type).apply { load(null, null) }
                store
                    .aliases()
                    .toList()
                    .filter { store.isCertificateEntry(it) }
                    .mapNotNull { store.getCertificate(it) as? X509Certificate }
            } catch (e: GeneralSecurityException) {
                Log.d(TAG, "no $type here", e)
                emptyList()
            } catch (e: IOException) {
                Log.d(TAG, "could not read $type", e)
                emptyList()
            }
    }

    /**
     * [java]'s answer, and for a server chain it does not trust, the one of the [system] roots. Most
     * connections never need those, and reading them costs more than the rest of amy's start.
     */
    private class WithSystemRoots(
        private val java: X509ExtendedTrustManager,
        system: () -> X509ExtendedTrustManager?,
    ) : X509ExtendedTrustManager() {
        private val system by lazy(system)

        private inline fun check(ask: X509ExtendedTrustManager.() -> Unit) {
            try {
                java.ask()
            } catch (e: CertificateException) {
                val other = system ?: throw e
                try {
                    other.ask()
                } catch (second: CertificateException) {
                    e.addSuppressed(second)
                    throw e
                }
            }
        }

        override fun checkServerTrusted(
            chain: Array<X509Certificate>,
            authType: String,
        ) = check { checkServerTrusted(chain, authType) }

        override fun checkServerTrusted(
            chain: Array<X509Certificate>,
            authType: String,
            socket: Socket,
        ) = check { checkServerTrusted(chain, authType, socket) }

        override fun checkServerTrusted(
            chain: Array<X509Certificate>,
            authType: String,
            engine: SSLEngine,
        ) = check { checkServerTrusted(chain, authType, engine) }

        override fun checkClientTrusted(
            chain: Array<X509Certificate>,
            authType: String,
        ) = java.checkClientTrusted(chain, authType)

        override fun checkClientTrusted(
            chain: Array<X509Certificate>,
            authType: String,
            socket: Socket,
        ) = java.checkClientTrusted(chain, authType, socket)

        override fun checkClientTrusted(
            chain: Array<X509Certificate>,
            authType: String,
            engine: SSLEngine,
        ) = java.checkClientTrusted(chain, authType, engine)

        override fun getAcceptedIssuers(): Array<X509Certificate> = java.acceptedIssuers
    }
}
