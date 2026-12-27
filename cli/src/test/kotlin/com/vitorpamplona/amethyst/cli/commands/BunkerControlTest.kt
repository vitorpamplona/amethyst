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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.AmyProcess
import com.vitorpamplona.amethyst.cli.BunkerRig
import com.vitorpamplona.amethyst.cli.JsonNode
import com.vitorpamplona.amethyst.commons.domain.nip46.NostrConnectLoginUseCase
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The verbs that reach the bunker already running: pair, list, unpair, change its address. */
class BunkerControlTest {
    private fun errorOf(process: AmyProcess): JsonNode {
        assertEquals(1, process.exit(), process.log())
        return JsonNode.parse(process.stderr.last { it.startsWith("{") })
    }

    @Test
    fun anOfferIsHandedToTheRunningBunker(): Unit =
        BunkerRig().use { rig ->
            rig.run("init")
            val home = rig.relay()
            val theirs = rig.relay()
            val bunker = rig.start("bunker", home, "--perms", "sign_event:7")
            bunker.json()
            runBlocking {
                coroutineScope {
                    val code = NostrConnectLoginUseCase.generateUri(KeyPair(), listOf(theirs), null)
                    val login =
                        async {
                            NostrConnectLoginUseCase.awaitAndLogin(code, rig.client, onListening = {
                                val out = rig.run("bunker", "connect", code.uri)
                                assertTrue(out["handed_to_running"].asBoolean())
                                assertEquals(code.ephemeralKeyPair.pubKey.toHexKey(), out["connected_to"].asText())
                            })
                        }
                    val app = login.await().signer
                    // Served by the running one, under its own policy.
                    assertEquals(7, rig.sign(app, kind = 7).kind)
                    assertFailsWith<SignerExceptions> { rig.sign(app, kind = 1) }
                    app.closeSubscription()
                }
            }
            assertTrue(bunker.isAlive)

            val refused = rig.start("bunker", "connect", "nostrconnect://${"a".repeat(64)}?relay=$theirs&secret=s", "--perms", "sign_event:1")
            assertEquals("already_running", errorOf(refused)["error"].asText())
        }

    @Test
    fun oneBunkerPerAccount(): Unit =
        BunkerRig().use { rig ->
            rig.run("init")
            val relay = rig.relay()
            val first = rig.start("bunker", relay)
            first.json()
            assertEquals("already_running", errorOf(rig.start("bunker", relay))["error"].asText())
            first.interrupt()
            assertFalse(File(rig.home, ".amy/alice/bunker.sock").exists())
            rig.start("bunker", relay).json()
        }

    /** A killed bunker leaves its socket file behind; the next one must not take it for a running bunker. */
    @Test
    fun aKilledBunkerDoesNotLockTheAccount(): Unit =
        BunkerRig().use { rig ->
            rig.run("init")
            val relay = rig.relay()
            val first = rig.start("bunker", relay)
            first.json()
            first.kill()
            rig.start("bunker", relay).json()
        }

    @Test
    fun onlyTheOwnerReachesTheSocket(): Unit =
        BunkerRig().use { rig ->
            rig.run("init")
            rig.start("bunker", rig.relay()).json()
            val socket = File(rig.home, ".amy/alice/bunker.sock").toPath()
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(socket)))
            assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(socket.parent)))
        }

    @Test
    fun clientsAreListedAndUnpaired(): Unit =
        BunkerRig().use { rig ->
            rig.run("init")
            val relay = rig.relay()
            val bunker = rig.start("bunker", relay)
            val address = bunker.json()["bunker_uri"].asText()
            val client = rig.run("login", address, account = "bob")["client_pubkey"].asText()
            rig.run("login", address, account = "carol")

            // Through the running bunker.
            val listed = rig.run("bunker", "clients")["clients"]
            assertEquals(2, listed.size())
            val bob = listed.single { it["pubkey"].asText() == client }
            assertEquals("full_trust", bob["policy"].asText())
            assertTrue(bob["last_used"].asLong() > 0)
            assertEquals(client, rig.run("bunker", "forget", client)["forgotten"][0].asText())
            assertEquals("not_found", errorOf(rig.start("bunker", "forget", client))["error"].asText())
            bunker.interrupt()

            // And with none running.
            assertEquals(1, rig.run("bunker", "clients")["clients"].size())
            assertEquals(1, rig.run("bunker", "forget", "--all")["forgotten"].size())
            assertEquals(0, rig.run("bunker", "clients")["clients"].size())
        }

    @Test
    fun aRotatedAddressPairsNobodyWithTheOldOne(): Unit =
        BunkerRig().use { rig ->
            rig.run("init")
            val bunker = rig.start("bunker", rig.relay())
            val old = bunker.json()["bunker_uri"].asText()
            val rotated = rig.run("bunker", "rotate")["bunker_uri"].asText()
            assertEquals(rotated, rig.run("bunker", "uri")["bunker_uri"].asText())
            assertEquals(1, rig.start("login", old, "--timeout", "20", account = "bob").exit())
            rig.run("login", rotated, account = "carol")

            val moved = rig.run("bunker", "rotate", "--address")
            assertFalse(rotated.contains(moved["transport_pubkey"].asText()))
            rig.run("login", moved["bunker_uri"].asText(), account = "dave")
            bunker.kill()
            assertEquals("not_running", errorOf(rig.start("bunker", "uri"))["error"].asText())
        }

    /** `$XDG_RUNTIME_DIR/amy`, when the home folder is too deep for a socket, must be ours and closed. */
    @Test
    fun aFolderOthersCouldHavePreparedIsRefused(): Unit =
        BunkerRig().use { rig ->
            val account = "a".repeat(64)
            val runtime = Files.createTempDirectory("amy-run")
            val env = mapOf("XDG_RUNTIME_DIR" to runtime.toString())
            try {
                rig.run("init", account = account, env = env)
                val relay = rig.relay()
                val process = rig.start("bunker", relay, account = account, env = env)
                process.json()
                val sockets = Files.list(runtime.resolve("amy")).use { files -> files.map { it.fileName.toString() }.toList() }
                assertEquals(1, sockets.count { it.endsWith(".sock") }, sockets.toString())
                process.interrupt()

                runtime.resolve("amy").toFile().deleteRecursively()
                val elsewhere = Files.createDirectory(runtime.resolve("elsewhere"))
                Files.createSymbolicLink(runtime.resolve("amy"), elsewhere)
                val refused = rig.start("bunker", relay, account = account, env = env)
                assertContains(errorOf(refused)["detail"].asText(), "is not a folder")
            } finally {
                runtime.toFile().deleteRecursively()
            }
        }
}
