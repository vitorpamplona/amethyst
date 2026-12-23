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

import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** `amy nwc add` runs the add-wallet screen's check, and a broken stored wallet fails cleanly. */
class NwcAddValidationTest {
    private val wallet = KeyPair().pubKey.toHexKey()
    private val secret = KeyPair().privKey!!.toHexKey()
    private val relay = "ws%3A%2F%2F127.0.0.1%3A9"
    private val notAPoint = "f".repeat(64)

    private fun run(vararg argv: String) = amy("--json", "--secret-backend", "plaintext", "--account", "T", *argv)

    @Test
    fun badConnectionStringsExit2() {
        withSharedAmyHome {
            assertEquals(0, run("init").exit)
            listOf(
                "https://example.com",
                "nostr+walletconnect://abcd?relay=$relay&secret=$secret",
                "nostr+walletconnect://$notAPoint?relay=$relay&secret=$secret",
                "nostr+walletconnect://$wallet?secret=$secret",
                "nostr+walletconnect://$wallet?relay=$relay",
                "nostr+walletconnect://$wallet?relay=$relay&secret=nothex",
            ).forEach { uri ->
                val r = run("nwc", "add", uri)
                assertEquals(2, r.exit, "$uri → ${r.stdout}${r.stderr}")
                assertTrue("bad_args" in r.stdout + r.stderr, uri)
            }
            assertEquals(0, run("nwc", "add", "nostr+walletconnect://$wallet?relay=$relay&secret=$secret").exit)
        }
    }

    @Test
    fun aBrokenStoredWalletIsACleanError() {
        withSharedAmyHome { home ->
            assertEquals(0, run("init").exit)
            assertEquals(0, run("nwc", "add", "nostr+walletconnect://$wallet?relay=$relay&secret=$secret", "--name", "w").exit)
            // A wallet stored before the check (or edited by hand) with a pubkey that is no curve point.
            val file = home.walk().first { it.name == "nwc.json" }
            file.writeText(file.readText().replace(wallet, notAPoint))
            val r = run("nwc", "balance", "--timeout", "1")
            assertEquals(1, r.exit, r.stdout + r.stderr)
            assertTrue("bad_wallet" in r.stdout + r.stderr, r.stdout + r.stderr)
            assertFalse("Exception" in r.stdout + r.stderr, r.stdout + r.stderr)
        }
    }
}
