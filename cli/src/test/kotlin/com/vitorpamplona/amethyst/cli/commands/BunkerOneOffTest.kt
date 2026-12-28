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

import com.vitorpamplona.amethyst.cli.BunkerRig
import com.vitorpamplona.amethyst.cli.Env
import com.vitorpamplona.amethyst.cli.Identity
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** A bunker for a key amy never saves, and a key that is behind a bunker, for one run each. */
class BunkerOneOffTest {
    private val key = Identity.create()
    private val nsec = checkNotNull(key.nsec)
    private val secretHex = checkNotNull(key.privKeyHex)
    private val asKey = mapOf(Env.SECRET_KEY to nsec)

    private fun everyFileOf(home: File) = home.walkTopDown().filter { it.isFile }

    @Test
    fun aHostedKeyKeepsItsAddressAndItsAppsAreNamedInTheRestart(): Unit =
        BunkerRig().use { rig ->
            val relay = rig.relay()
            val app = KeyPair()
            val first = rig.start("bunker", relay, "--perms", "sign_event:1", account = null, env = asKey)
            val address = first.json()
            assertNotEquals(key.pubKeyHex, address["transport_pubkey"].asText(), "the address does not name the account")
            val paired = rig.app(address["bunker_uri"].asText(), app)
            runBlocking {
                paired.connect()
                assertEquals(key.pubKeyHex, rig.sign(paired).pubKey)
            }
            val hint = " -k ${app.pubKey.toHexKey()}"
            first.awaitThat("the way to start again") { first.stderr.any { it.endsWith("amy --sec KEY bunker $relay --perms sign_event:1$hint") } }
            first.interrupt()
            assertFalse("could not delete" in first.log(), first.log())
            assertFalse(listOf(nsec, secretHex).any { it in first.log() }, "the hosted key is never printed")
            assertTrue(everyFileOf(rig.home).none { secretHex in it.readText(Charsets.ISO_8859_1) || it.name.startsWith("bunker.sock") })

            val second = rig.start("bunker", relay, "-k", app.pubKey.toHexKey(), account = null, env = asKey)
            assertEquals(address["transport_pubkey"].asText(), second.json()["transport_pubkey"].asText())
            assertNotEquals(address["secret"].asText(), second.json()["secret"].asText())
            // The same app, which never hears of the new secret.
            runBlocking { assertEquals(key.pubKeyHex, rig.sign(paired).pubKey) }
        }

    @Test
    fun aBunkerAddressSignsRunAfterRunAsTheSameClient(): Unit =
        BunkerRig().use { rig ->
            val account = rig.run("init")["hex"].asText()
            val address = rig.start("bunker", rig.relay(), "--one-time").json()
            val signer = address["transport_pubkey"].asText()
            val behind = mapOf(Env.SECRET_KEY to address["bunker_uri"].asText())

            // The second run finds the address spent, and is let in as the client that spent it.
            repeat(2) {
                assertEquals(account, rig.run("event", "--kind", "1", "--content", "hi", account = null, env = behind)["event"]["pubkey"].asText())
            }
            val client = rig.run("bunker", "clients")["clients"][0]["pubkey"].asText()

            val folder = File(rig.home, ".amy/shared/bunker-clients")
            assertEquals(listOf(signer), folder.list()?.toList())
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(File(folder, signer).toPath())))
            assertEquals(client, KeyPair(privKey = File(folder, signer).readText().hexToByteArray()).pubKey.toHexKey())
            assertEquals(1, rig.run("bunker", "clients")["clients"].size())
        }

    @Test
    fun whatAOneOffKeyCannotDoIsRefused(): Unit =
        BunkerRig().use { rig ->
            for (command in listOf(listOf("bunker"), listOf("bunker", "clients"), listOf("bunker", "rotate"), listOf("event", "--connect-as", nsec))) {
                val run = rig.start(*command.toTypedArray(), "--sec", nsec, account = null)
                assertEquals(2, run.exit(), "$command: ${run.log()}")
                assertFalse(nsec in run.log())
            }
            rig.run("init")
            val address = rig.start("bunker", rig.relay()).json()["bunker_uri"].asText()
            val hosting = rig.start("bunker", rig.relay(), "--sec", address, account = null)
            assertEquals(1, hosting.exit(), hosting.log())
            assertTrue("bad_account" in hosting.log())
            // The variable is only a default: the account's own bunker is still asked.
            assertEquals(1, rig.run("bunker", "clients", env = mapOf(Env.SECRET_KEY to nsec))["clients"].size())
        }

    @Test
    fun theRestartCommandIsSafeToPaste() {
        val relays = setOf("wss://relay.example/a'b?x=1&y=2".normalizeRelayUrl())
        val command = BunkerRestart(relays, "sign_event:1,nip44_encrypt", interactive = false, oneTime = true, authorized = setOf("ab")).command()
        assertEquals("amy --sec KEY bunker '${relays.first().url.replace("'", "'\\''")}' --perms sign_event:1,nip44_encrypt --one-time -k ab", command)
    }
}
