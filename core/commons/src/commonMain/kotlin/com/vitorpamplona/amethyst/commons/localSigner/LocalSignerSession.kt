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
package com.vitorpamplona.amethyst.commons.localSigner

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerClientMetadata
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fClientHello
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fPermission
import com.vitorpamplona.quartz.nip5fSocketSigner.client.Nip5fClient
import com.vitorpamplona.quartz.nip5fSocketSigner.client.NostrSignerSocket

/**
 * One account's connection to a NIP-5F local signer: its own socket and its own client secret.
 * Each account keeps a separate secret, so the signer sees one client per Amethyst account.
 */
class LocalSignerSession(
    val client: Nip5fClient,
    val signer: NostrSignerSocket,
) {
    fun close() = client.close()

    companion object {
        fun client(
            port: LocalSignerPort,
            socket: String,
            metadata: BunkerClientMetadata?,
            secret: () -> String?,
            onSecret: suspend (String) -> Unit,
        ) = Nip5fClient(
            connector = port.connector(socket),
            hello = { Nip5fClientHello(client = metadata?.name ?: DEFAULT_NAME, url = metadata?.url, image = metadata?.image, secret = secret()) },
            onSecret = onSecret,
        )

        fun open(
            port: LocalSignerPort,
            socket: String,
            pubKey: HexKey,
            metadata: BunkerClientMetadata?,
            secret: () -> String?,
            onSecret: suspend (String) -> Unit,
        ): LocalSignerSession {
            val client = client(port, socket, metadata, secret, onSecret)
            return LocalSignerSession(client, NostrSignerSocket(pubKey, client))
        }

        private const val DEFAULT_NAME = "Amethyst"

        /**
         * What Amethyst asks to do without a prompt at login; the user decides. The kinds it signs
         * in the background (relay auth, HTTP auth, Blossom, reactions) and the decryptions of a feed.
         */
        val REQUESTED_PERMISSIONS =
            listOf(
                Nip5fPermission("sign_event", 22242),
                Nip5fPermission("sign_event", 27235),
                Nip5fPermission("sign_event", 24242),
                Nip5fPermission("sign_event", 7),
                Nip5fPermission("nip44_encrypt"),
                Nip5fPermission("nip44_decrypt"),
                Nip5fPermission("nip04_decrypt"),
            )
    }
}

/** The result of a NIP-5F login: the account the user picked, and the secret the signer gave us. */
class LocalSignerLogin(
    val socket: String,
    val pubKey: HexKey,
    val secret: String?,
) {
    companion object {
        /**
         * Logs in to the signer at [socket]: it asks the user to pick an account. Throws a
         * [com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fException] when the user declines, and
         * [com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fSignerUnavailableException]
         * when no signer listens there.
         */
        suspend fun execute(
            port: LocalSignerPort,
            socket: String,
            metadata: BunkerClientMetadata?,
        ): LocalSignerLogin {
            var secret: String? = null
            val client = LocalSignerSession.client(port, socket, metadata, secret = { secret }, onSecret = { secret = it })
            try {
                val pubKey = client.getPublicKey(LocalSignerSession.REQUESTED_PERMISSIONS)
                return LocalSignerLogin(socket, pubKey, secret)
            } finally {
                client.close()
            }
        }
    }
}
