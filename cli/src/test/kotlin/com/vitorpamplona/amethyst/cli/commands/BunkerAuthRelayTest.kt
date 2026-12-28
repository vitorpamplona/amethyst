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
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.Test
import kotlin.test.assertEquals

/** A bunker and its client on a relay that requires a login (NIP-42) and shows a key only its own messages. */
class BunkerAuthRelayTest {
    @Test
    fun bothEndsLogInWithTheKeysTheyUseThere() =
        BunkerRig().use { rig ->
            val account = rig.run("init")["hex"].asText()
            val loggedIn: MutableSet<HexKey> = ConcurrentHashMap.newKeySet()
            val bunker = rig.start("bunker", rig.relayWithLogin(loggedIn), "--one-time")
            val address = bunker.json()
            val client = rig.run("login", address["bunker_uri"].asText(), "--timeout", "30", account = "bob")["client_pubkey"].asText()

            // A saved bunker account reaches its signer the same way.
            val event = rig.run("event", "--kind", "1", "--content", "hi", account = "bob")
            assertEquals(account, event["event"]["pubkey"].asText())
            // Neither end told the relay whose signer this is.
            assertEquals(setOf(client, address["transport_pubkey"].asText()), loggedIn.toSet())
        }

    @Test
    fun anOfferOnSuchARelayIsAnswered() =
        BunkerRig().use { rig ->
            val account = rig.run("init")["hex"].asText()
            val relay = rig.relayWithLogin(ConcurrentHashMap.newKeySet())
            rig.start("bunker", relay).json()
            val login = rig.start("login", "--nostrconnect", "--relay", relay, account = "bob")
            login.awaitThat("the offer") { login.stderr.any { it.startsWith("nostrconnect://") } }
            rig.run("bunker", "connect", login.stderr.first { it.startsWith("nostrconnect://") })
            assertEquals(0, login.exit(), login.log())
            assertEquals(account, login.json()["hex"].asText())
        }
}
