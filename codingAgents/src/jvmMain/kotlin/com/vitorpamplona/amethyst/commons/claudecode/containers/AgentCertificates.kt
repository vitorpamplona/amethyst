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
import okhttp3.tls.HeldCertificate
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext

/**
 * The certificate authority of this installation's agent containers, as Claude Code on the web
 * has its TLS inspection CA: the containers trust it, and the egress proxy signs the GitHub API's
 * names with it, so it can read `gh`'s calls and add the user's token, which never enters a
 * container. Made once and kept in `~/.amethyst/agents/ca/` (the key readable only by the user).
 */
class AgentCertificates(
    agentsRoot: File,
) {
    private val dir = File(agentsRoot, "ca")
    private val certFile = File(dir, "ca.pem")
    private val keyFile = File(dir, "ca-key.pem")

    /** The CA: read from disk, or made and saved on first use. */
    val authority: HeldCertificate by lazy { load() ?: make() }

    /** The CA certificate in PEM, as the containers install it. */
    val authorityPem: String get() = authority.certificatePem()

    /** A server context for [hosts], signed by [authority]: what the proxy answers them with. */
    fun serverContext(hosts: List<String>): SSLContext {
        val leaf =
            HeldCertificate
                .Builder()
                .commonName(hosts.first())
                .apply { hosts.forEach { addSubjectAlternativeName(it) } }
                .duration(LEAF_DAYS, TimeUnit.DAYS)
                .signedBy(authority)
                .build()
        return HandshakeCertificates
            .Builder()
            .heldCertificate(leaf, authority.certificate)
            .build()
            .sslContext()
    }

    private fun load(): HeldCertificate? =
        try {
            if (certFile.isFile && keyFile.isFile) HeldCertificate.decode(certFile.readText() + keyFile.readText()) else null
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun make(): HeldCertificate {
        val ca =
            HeldCertificate
                .Builder()
                .certificateAuthority(0)
                .commonName("Amethyst agent containers CA")
                .organizationalUnit("Amethyst")
                .duration(CA_DAYS, TimeUnit.DAYS)
                .build()
        if (!dir.mkdirs() && !dir.isDirectory) throw IOException("Could not create $dir")
        keyFile.writeText(ca.privateKeyPkcs8Pem())
        try {
            Files.setPosixFilePermissions(keyFile.toPath(), PosixFilePermissions.fromString("rw-------"))
        } catch (_: UnsupportedOperationException) {
        }
        certFile.writeText(ca.certificatePem())
        return ca
    }

    companion object {
        private const val CA_DAYS = 3650L
        private const val LEAF_DAYS = 365L
    }
}
