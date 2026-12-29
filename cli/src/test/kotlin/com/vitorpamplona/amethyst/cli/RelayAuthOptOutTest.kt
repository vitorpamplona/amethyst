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

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Whom amy tells a relay it is, for the verbs that never load the account and its NIP-42 settings. */
class RelayAuthOptOutTest {
    private val gated = AuthRelay().also { it.hold(NostrSignerSync(KeyPair()).sign(TextNoteEvent.build("members only"))) }

    @AfterTest
    fun teardown() = gated.close()

    private fun fetch(vararg more: String) = amy("--json", "fetch", "--kind", "1", "--relay", gated.url, "--timeout", "5", *more)

    @Test
    fun nothingSavedLogsIn() =
        withSharedAmyHome {
            val me = initAccount()["hex"].asText()
            val r = fetch()
            assertEquals(0, r.exit, r.stderr)
            assertEquals(listOf(me), gated.logins.distinct())
        }

    @Test
    fun noAuthNeverLogsIn() =
        withSharedAmyHome {
            initAccount()
            val r = fetch("--no-auth")
            assertEquals(1, r.exit, r.stdout)
            assertEquals("no_relay_served", r.error()["error"].asText())
            assertEquals(emptyList(), gated.logins)
        }

    /** The policy is the account's, saved by a run that loaded it; `fetch` reads amy's copy, or makes one from what an older amy saved. */
    @Test
    fun aSavedNeverHoldsWithAndWithoutTheCopy() =
        withSharedAmyHome { home ->
            OpenRelay().use { open ->
                initAccount()
                amyJson("relay", "add", open.url)
                assertEquals("never", amyJson("settings", "set", "relay-auth-policy", "never")["value"].asText())

                assertEquals(1, fetch().exit)
                assertEquals(emptyList(), gated.logins, "with the copy")

                val copy = home.walkTopDown().single { it.name == AmyLocalSettings.FILE_NAME }
                forget(copy)
                assertEquals(1, fetch().exit)
                assertEquals(emptyList(), gated.logins, "from what the account saved")
                assertTrue("NEVER" in copy.readText(), "and the copy is back: ${copy.readText()}")

                assertEquals(0, fetch("--auth").exit, "--auth is for this run")
                assertEquals(1, gated.logins.distinct().size)
            }
        }

    private fun forget(copy: File) {
        assertTrue("NEVER" in copy.readText())
        copy.writeText(copy.readLines().filterNot { it.startsWith("relay-auth") }.joinToString("\n"))
    }

    @Test
    fun withoutAnAccountOnlyAuthLogsInAndWithAKeyOfItsOwn() =
        withSharedAmyHome {
            val refused = fetch()
            assertEquals(1, refused.exit)
            assertTrue("--auth" in refused.error()["detail"].asText(), "the error names the way in: ${refused.stderr}")
            assertEquals(emptyList(), gated.logins)

            assertEquals(0, fetch("--auth").exit)
            assertEquals(0, fetch("--auth").exit)
            assertEquals(2, gated.logins.distinct().size, "a new key each run: ${gated.logins}")
        }

    @Test
    fun preAuthLogsInBeforeTheFirstRequestAndSaysSo() =
        withSharedAmyHome {
            OpenRelay().use { open ->
                initAccount()
                val r = fetch("--pre-auth", "--relay", open.url)
                assertEquals(0, r.exit, r.stderr)
                val outcomes = JsonNode.parse(r.stdoutLines.single())["pre_auth"]
                assertEquals("authenticated", outcomes[gated.url.normalized()].asText(), "$outcomes")
                assertEquals("no_challenge", outcomes[open.url.normalized()].asText(), "$outcomes")
                assertTrue("never asked for a login" in r.stderr, r.stderr)
                assertEquals("bad_args", fetch("--pre-auth", "--no-auth").error()["error"].asText())
            }
        }

    /** It asked: saying that it never did sends the user looking in the wrong place. */
    @Test
    fun preAuthSaysWhenALoginWasAskedForAndNotSigned() =
        withSharedAmyHome {
            assertEquals(0, amy("--json", "--account", "reader", "login", Identity.create().npub).exit)
            val r = amy("--json", "--account", "reader", "fetch", "--kind", "1", "--relay", gated.url, "--timeout", "3", "--pre-auth")
            assertFalse("never asked" in r.stderr, r.stderr)
            assertTrue("asked for a login and got none" in r.stderr, r.stderr)
        }

    @Test
    fun severalEventsLogInOncePerRelay() =
        withSharedAmyHome {
            OpenRelay().use { open ->
                initAccount()
                // Each author has another outbox, so no two events go to the same set of relays.
                val events =
                    (1..3).map { n ->
                        val author = NostrSignerSync(KeyPair())
                        open.hold(author.sign<Event>(1000, 10002, arrayOf(arrayOf("r", "wss://out$n.invalid/", "write")), ""))
                        author.sign<Event>(2000, 1, emptyArray(), "hi $n").toJson()
                    }
                assertEquals(3, amyJson("fetch", "--kind", "10002", "--relay", open.url)["count"].asInt())
                val r = amy("--json", "publish", *events.toTypedArray(), "--relay", open.url, "--outbox", "--pre-auth", "--timeout", "2")
                assertEquals(0, r.exit, r.stderr)
                assertEquals(1, r.stderr.lines().count { open.url in it && "never asked for a login" in it }, r.stderr)
                r.stdoutLines.forEach { assertEquals("no_challenge", JsonNode.parse(it)["pre_auth"][open.url.normalized()].asText()) }
            }
        }

    @Test
    fun preAuthLetsACountAndASyncThrough() =
        withSharedAmyHome {
            initAccount()
            val count = amyJson("count", "--kind", "1", "--relay", gated.url, "--pre-auth", "--timeout", "5")
            assertEquals(1, count["total"].asInt(), "$count")
            val sync = amyJson("sync", "--kind", "1", "--relay", gated.url, "--pre-auth", "--timeout", "5")
            assertEquals(1, sync["downloaded"].asInt(), "$sync")
            assertEquals("authenticated", sync["pre_auth"][gated.url.normalized()].asText())
        }

    @Test
    fun serveKeepsItsOwnAuthFlag() {
        val globals = GlobalArgs.parse(arrayOf("serve", "--auth", "--port", "1"))
        assertEquals(null, globals.auth)
        assertTrue("--auth" in globals.command)
        assertNotEquals(null, GlobalArgs.parse(arrayOf("fetch", "--auth", "--no-auth")).error)
    }

    @Test
    fun aCommandThatLogsInNowhereRefusesTheFlags() = assertEquals(2, amy("key", "generate", "--no-auth").exit)
}

internal fun String.normalized() = if (endsWith("/")) this else "$this/"
