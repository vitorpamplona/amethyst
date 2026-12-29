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
import com.vitorpamplona.amethyst.cli.JsonNode
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

/** What `amy bunker` printed is what the account keeps. */
class BunkerStateTest {
    @Test
    fun theAddressOutlivesAKillRightAfterItIsPrinted() =
        BunkerRig().use { rig ->
            rig.run("init")
            val relay = rig.relay()
            val first = rig.start("bunker", relay)
            val address = first.json()["bunker_uri"].asText()
            first.kill()
            assertEquals(address, rig.start("bunker", relay).json()["bunker_uri"].asText())
        }

    /** Every verb that loads the account saves it as it closes: not over the secret of a running bunker. */
    @Test
    fun anotherVerbDoesNotUndoTheRunningBunkersSecret() =
        BunkerRig().use { rig ->
            rig.run("init")
            val relay = rig.relay()
            val first = rig.start("bunker", relay)
            first.json()
            first.interrupt()

            val running = rig.start("bunker", relay, "--secret", "the-new-one")
            val address = running.json()["bunker_uri"].asText()
            rig.run("settings", "list")
            running.kill()

            val after = rig.start("bunker", relay).json()
            assertEquals("the-new-one", after["secret"].asText())
            assertEquals(address, after["bunker_uri"].asText())
        }

    @Test
    fun onlyTheRelaysGivenAreInTheAddress() =
        BunkerRig().use { rig ->
            rig.run("init")
            val (one, two, inbox) = List(3) { rig.relay() }
            rig.run("relay", "inbox", "set", inbox)

            fun relays(vararg argv: String): Set<String> {
                val bunker = rig.start("bunker", *argv)
                return bunker
                    .json()["relays"]
                    .map { it.asText() }
                    .toSet()
                    .also { bunker.interrupt() }
            }
            assertEquals(setOf(one, two), relays(one, "--relay", two))
            assertEquals(setOf(one, inbox), relays(one, "--with-inbox"))
            assertEquals(setOf(inbox), relays())
        }

    @Test
    fun anAddressNobodyCouldReachIsNotPrinted() =
        BunkerRig().use { rig ->
            rig.run("init")
            val down = "ws://127.0.0.1:1/"
            for (argv in listOf(arrayOf("bunker", down), arrayOf("bunker", down, "--dev-transport-self"), arrayOf("bunker", "connect", "nostrconnect://${"a".repeat(64)}?relay=$down&secret=s"))) {
                val bunker = rig.start(*argv)
                assertEquals(1, bunker.exit(), bunker.log())
                assertEquals(emptyList(), bunker.stdout.toList())
                val error = JsonNode.parse(bunker.stderr.single { it.startsWith("{") })
                assertEquals("relays_unreachable", error["error"].asText())
                assertEquals(down, error["failed_relays"][0]["relay"].asText())
            }
        }

    @Test
    fun aRelayThatIsDownIsReportedBesideOneThatIsUp() =
        BunkerRig().use { rig ->
            rig.run("init")
            val up = rig.relay()
            val public = "wss://relay.example.com/"
            val out = rig.start("bunker", up, "ws://127.0.0.1:1/", public).json()
            assertEquals(listOf(up), out["connected_relays"].map { it.asText() })
            val failed = out["failed_relays"].associate { it["relay"].asText() to it["reason"].asText() }
            assertEquals(setOf("ws://127.0.0.1:1/", public), failed.keys)
            assertContains(failed.getValue(public), "AMY_LOCAL_ONLY")
        }
}
