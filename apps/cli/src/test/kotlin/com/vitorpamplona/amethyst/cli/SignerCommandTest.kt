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

import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fClientHello
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fError
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fException
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fPermission
import com.vitorpamplona.quartz.nip5fSocketSigner.UnixSocketConnector
import com.vitorpamplona.quartz.nip5fSocketSigner.UnixSocketListener
import com.vitorpamplona.quartz.nip5fSocketSigner.client.Nip5fClient
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** `amy signer` (NIP-5F) driven by Quartz's own socket client. */
class SignerCommandTest {
    private fun initAlice() = assertEquals(0, amy("--secret-backend", "plaintext", "--account", "alice", "init").exit)

    /** Runs the signer for [seconds] on a thread, waits for its socket, and runs [body] against it. */
    private fun withSigner(
        socket: Path,
        seconds: Int,
        vararg extra: String,
        body: suspend ((String?) -> Nip5fClient) -> Unit,
    ): CliResult {
        var result: CliResult? = null
        val runner = thread { result = amy("--json", "--account", "alice", "signer", "--socket", socket.toString(), "--timeout", "$seconds", *extra) }
        val deadline = System.currentTimeMillis() + 10_000
        while (!Files.exists(socket) && runner.isAlive && System.currentTimeMillis() < deadline) Thread.sleep(50)
        assertTrue(Files.exists(socket), "the signer never bound $socket")
        runBlocking { body { secret -> Nip5fClient(UnixSocketConnector(socket), { Nip5fClientHello(client = "test", secret = secret) }, onSecret = { saved = it }) } }
        runner.join()
        return result!!
    }

    private var saved: String? = null

    @Test
    fun signsForALoggedInClientAndRemembersItAcrossRestarts() =
        withSharedAmyHome {
            initAlice()
            val socket = Files.createTempDirectory("amy5f").resolve("s.sock")
            var pubKey = ""

            val first =
                withSigner(socket, 4, "--perms", "sign_event:1") { connect ->
                    val client = connect(null)
                    pubKey = client.getPublicKey(listOf(Nip5fPermission("sign_event", 1)))
                    val event = client.signEvent(1_700_000_000, 1, emptyArray(), "hi", pubKey)
                    assertTrue(event.verify())
                    assertEquals(pubKey, event.pubKey)
                    val declined = assertFailsWith<Nip5fException> { client.signEvent(1_700_000_000, 7, emptyArray(), "+", pubKey) }
                    assertEquals(Nip5fError.DECLINED, declined.code)
                    client.close()
                }
            assertEquals(0, first.exit, first.stderr)
            assertTrue(first.stdout.contains("\"pubkey\":\"$pubKey\""), first.stdout)
            val secret = saved!!

            val second =
                withSigner(socket, 3) { connect ->
                    val client = connect(secret)
                    assertTrue(client.ping(pubKey), "a known secret stays logged in after a restart")
                    assertTrue(client.disconnect(pubKey))
                    assertEquals(false, client.ping(pubKey))
                    client.close()
                }
            assertEquals(0, second.exit, second.stderr)
            assertTrue(Files.notExists(socket), "the socket goes with the process")
        }

    @Test
    fun refusesASocketAnotherSignerHolds() =
        withSharedAmyHome {
            initAlice()
            val socket = Files.createTempDirectory("amy5f").resolve("s.sock")
            val other = UnixSocketListener.bind(socket)
            try {
                val r = amy("--json", "--account", "alice", "signer", "--socket", socket.toString(), "--timeout", "1")
                assertEquals(1, r.exit)
                assertTrue(r.stderr.contains("socket_in_use"), r.stderr)
                assertTrue(Files.exists(socket), "the other signer's socket is left alone")
            } finally {
                other.close()
            }
        }
}
