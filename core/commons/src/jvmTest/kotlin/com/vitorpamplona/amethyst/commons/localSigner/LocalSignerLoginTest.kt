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

import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrSignerOp
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerClientMetadata
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestNip44Decrypt
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestSign
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fPermission
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fCaller
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fLoginDecision
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fLoginRequest
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fOperation
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fSession
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fSignerHost
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fSignerServer
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fSocketInUseException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LocalSignerLoginTest {
    private class OneAccountHost(
        val account: NostrSignerInternal,
    ) : Nip5fSignerHost {
        override val name = "test"
        val logins = ConcurrentHashMap.newKeySet<String>()
        val hellos = mutableListOf<Nip5fLoginRequest>()

        override suspend fun isKnownClient(clientId: String) = clientId in logins

        override suspend fun login(request: Nip5fLoginRequest): Nip5fLoginDecision {
            hellos.add(request)
            logins.add(request.client.id)
            return Nip5fLoginDecision.Approved(account.pubKey)
        }

        override suspend fun isLoggedIn(
            clientId: String,
            pubKey: HexKey,
        ) = clientId in logins && pubKey == account.pubKey

        override suspend fun logout(
            clientId: String,
            pubKey: HexKey,
        ) {
            logins.remove(clientId)
        }

        override suspend fun authorize(
            client: Nip5fCaller,
            pubKey: HexKey,
            operation: Nip5fOperation,
        ) = true

        override suspend fun signerFor(pubKey: HexKey): NostrSigner? = account
    }

    @Test
    fun logsInAndSignsWithTheSecretItWasGiven() =
        runBlocking {
            val dir = Files.createTempDirectory("nip5f")
            val socket = dir.resolve("signer.sock").toString()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val host = OneAccountHost(NostrSignerInternal(KeyPair()))
            val server = Nip5fSignerServer(JvmLocalSignerPort.listen(socket), host).also { it.start(scope) }
            try {
                withTimeout(20_000) {
                    val metadata = BunkerClientMetadata(name = "Amethyst", url = "https://amethyst.social")
                    val login = LocalSignerLogin.execute(JvmLocalSignerPort, socket, metadata)
                    assertEquals(host.account.pubKey, login.pubKey)
                    val secret = assertNotNull(login.secret, "the signer hands a new client a secret")
                    assertEquals(
                        "Amethyst",
                        host.hellos
                            .single()
                            .client.hello.client,
                    )
                    assertEquals(LocalSignerSession.REQUESTED_PERMISSIONS, host.hellos.single().permissions)

                    // A later launch: the saved secret makes it the same client, still logged in.
                    val session = LocalSignerSession.open(JvmLocalSignerPort, socket, login.pubKey, metadata, secret = { secret }, onSecret = {})
                    val event = session.signer.sign<Event>(1700000000, 1, emptyArray(), "from amethyst")
                    assertTrue(event.verify())
                    assertEquals(login.pubKey, event.pubKey)
                    assertEquals(
                        Nip5fSession.idOf(secret),
                        host.hellos
                            .single()
                            .client.id,
                    )
                    session.close()

                    // Amethyst serving while another signer has the socket must not take it over.
                    assertFailsWith<Nip5fSocketInUseException> { JvmLocalSignerPort.listen(socket) }
                    assertTrue(JvmLocalSignerPort.isListening(socket))
                }
            } finally {
                server.stop()
                scope.cancel()
                dir.toFile().deleteRecursively()
            }
        }

    @Test
    fun permissionsAndOperationsMapToTheLedger() {
        assertEquals(NostrSignerOp.SignKind(1), LocalSignerHost.opOf(Nip5fPermission("sign_event", 1)))
        assertEquals(null, LocalSignerHost.opOf(Nip5fPermission("sign_event")))
        assertEquals(NostrSignerOp.Decrypt, LocalSignerHost.opOf(Nip5fPermission("nip44_decrypt")))
        assertEquals(null, LocalSignerHost.opOf(Nip5fPermission("get_public_key")))

        val peer = "a".repeat(64)
        val decrypt = LocalSignerHost.requestOf(Nip5fOperation.Decrypt("nip44_decrypt", peer, "c"))
        assertEquals(peer, assertIs<BunkerRequestNip44Decrypt>(decrypt).pubKey)
        val template = EventTemplate<Event>(1, 7, emptyArray(), "+")
        assertEquals(7, assertIs<BunkerRequestSign>(LocalSignerHost.requestOf(Nip5fOperation.SignEvent(template))).event.kind)
    }
}
