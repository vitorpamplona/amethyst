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
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip19Bech32.toNsec
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The key amy logs in to a remote signer with: chosen, saved before it is used, and not lost with an unanswered login. */
class BunkerLoginTest {
    private fun errorOf(process: AmyProcess) = JsonNode.parse(process.stderr.last { it.startsWith("{") })

    @Test
    fun theChosenClientKeyIsTheOneTheSignerSees() =
        BunkerRig().use { rig ->
            rig.run("init")
            val bunker = rig.start("bunker", rig.relay())
            val address = bunker.json()["bunker_uri"].asText()

            val key = KeyPair()
            val byFlag = rig.run("login", address, "--connect-as", key.privKey!!.toNsec(), account = "bob")
            assertEquals(key.pubKey.toHexKey(), byFlag["client_pubkey"].asText())
            val status = rig.run("status", account = "bob")
            assertTrue(status.toString().contains("\"client_pubkey\":\"${key.pubKey.toHexKey()}\""), status.toString())

            val file = File(rig.home, "client.key").apply { writeText(KeyPair().privKey!!.toHexKey() + "\n") }
            rig.run("login", address, "--connect-as-file", file.path, account = "carol")

            val env = KeyPair()
            val byEnv = rig.run("login", address, account = "dave", env = mapOf("NOSTR_CLIENT_KEY" to env.privKey!!.toHexKey()))
            assertEquals(env.pubKey.toHexKey(), byEnv["client_pubkey"].asText())

            val fresh = rig.run("login", address, account = "erin")["client_pubkey"].asText()
            assertFalse(fresh == env.pubKey.toHexKey() || fresh == key.pubKey.toHexKey())
        }

    @Test
    fun aBadClientKeyIsRefusedAndNotRepeated() =
        BunkerRig().use { rig ->
            val typo = "z".repeat(64)
            val process = rig.start("login", "bunker://${"a".repeat(64)}?relay=ws://127.0.0.1:1", "--connect-as", typo)
            assertEquals(2, process.exit(), process.log())
            assertFalse(process.log().contains(typo))
        }

    /** The signer may have spent the address's secret on our key without us hearing it. */
    @Test
    fun anUnansweredLoginIsFinishedWithTheSameKey() =
        BunkerRig().use { rig ->
            rig.run("init")
            val relay = rig.relay()
            val first = rig.start("bunker", relay)
            val address = first.json()["bunker_uri"].asText()
            first.interrupt()

            val unanswered = rig.start("login", address, "--timeout", "3", account = "bob")
            assertEquals(1, unanswered.exit(), unanswered.log())
            val error = errorOf(unanswered)
            assertEquals("signer_error", error["error"].asText())
            assertTrue(error["pending_login"].asBoolean())

            rig.start("bunker", relay).json()
            val finished = rig.run("login", address, account = "bob")
            assertEquals(error["client_pubkey"].asText(), finished["client_pubkey"].asText())
            assertFalse(File(rig.home, ".amy/bob/pending-login.json").exists())
        }

    /** The retry that reached nobody spent nothing, but the login before it may have. */
    @Test
    fun aRetryThatReachesNobodyKeepsTheKeyOfTheLoginBefore() =
        BunkerRig().use { rig ->
            rig.run("init")
            val relay = rig.relay()
            val address =
                rig.start("bunker", relay).run {
                    json()["bunker_uri"].asText().also { interrupt() }
                }
            val client = errorOf(rig.start("login", address, "--timeout", "3", account = "bob").also { it.exit() })["client_pubkey"].asText()

            rig.stopRelay(relay)
            val offline = rig.start("login", address, "--timeout", "3", account = "bob")
            assertEquals(1, offline.exit(), offline.log())
            val error = errorOf(offline)
            assertEquals("signer_error", error["error"].asText())
            assertTrue(error["pending_login"].asBoolean(), offline.log())
            assertEquals(client, error["client_pubkey"].asText())

            // Nor does another address nobody could be asked at take its place.
            val other = rig.start("login", "bunker://${KeyPair().pubKey.toHexKey()}?relay=ws://127.0.0.1:1&secret=s", "--timeout", "3", account = "bob")
            assertEquals(1, other.exit(), other.log())
            assertFalse(errorOf(other)["pending_login"].asBoolean())

            rig.startRelayAgain(relay)
            rig.start("bunker", relay).json()
            assertEquals(client, rig.run("login", address, account = "bob")["client_pubkey"].asText())
            assertFalse(File(rig.home, ".amy/bob/pending-login.json").exists())
        }

    @Test
    fun anUnansweredLoginCanBeForgotten() =
        BunkerRig().use { rig ->
            val address = "bunker://${KeyPair().pubKey.toHexKey()}?relay=${rig.relay()}&secret=s"
            assertEquals(1, rig.start("login", address, "--timeout", "2", account = "bob").exit())
            assertTrue(rig.run("login", "--discard-pending", account = "bob")["discarded"].asBoolean())
            assertFalse(rig.run("login", "--discard-pending", account = "bob")["discarded"].asBoolean())
        }

    /** An address whose relays are all down was never used, so there is nothing to come back to. */
    @Test
    fun aLoginThatReachedNobodyLeavesNothing() =
        BunkerRig().use { rig ->
            val process = rig.start("login", "bunker://${KeyPair().pubKey.toHexKey()}?relay=ws://127.0.0.1:1&secret=s", "--timeout", "3", account = "bob")
            assertEquals(1, process.exit(), process.log())
            assertFalse(errorOf(process)["pending_login"].asBoolean())
            assertFalse(File(rig.home, ".amy/bob/pending-login.json").exists())
        }

    @Test
    fun aSignerThatForgotUsSaysWhichKeyToAuthorize() =
        BunkerRig().use { rig ->
            rig.run("init")
            val relay = rig.relay()
            val first = rig.start("bunker", relay)
            val client = rig.run("login", first.json()["bunker_uri"].asText(), account = "bob")["client_pubkey"].asText()
            first.interrupt()
            // A new secret, and a store that no longer knows bob.
            check(File(rig.home, ".amy/alice/app").deleteRecursively())
            val second = rig.start("bunker", relay, "--secret", "another")
            val address = second.json()["bunker_uri"].asText()
            val identity = File(rig.home, ".amy/bob/identity.json")
            identity.writeText(identity.readText().replace(Regex("\"remotePubkey\"\\s*:\\s*\"[0-9a-f]{64}\""), "\"remotePubkey\":\"${address.substringAfter("bunker://").substringBefore('?')}\""))

            val refused = rig.start("event", "--kind", "1", "--content", "hi", account = "bob")
            assertEquals(1, refused.exit(), refused.log())
            val error = errorOf(refused)
            assertEquals("signer_error", error["error"].asText())
            assertEquals(client, error["client_pubkey"].asText())
        }
}
