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

import com.vitorpamplona.quartz.nip49PrivKeyEnc.Nip49
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A private key typed in the wrong place is an error, and the error must not print it. */
class WithoutKeysTest {
    private val key = Identity.create()
    private val nsec = checkNotNull(key.nsec)
    private val secretHex = checkNotNull(key.privKeyHex)

    @Test
    fun noArgumentErrorRepeatsAKey() =
        withSharedAmyHome {
            for (secret in listOf(nsec, nsec.uppercase(), nsec.dropLast(2), secretHex, secretHex.drop(1), Nip49().encrypt(secretHex, "x", 4))) {
                val runs =
                    listOf(
                        listOf("--prompt-sec=$secret", "whoami"),
                        listOf("--auth", secret, "whoami"),
                        listOf("--no-open=$secret", "whoami"),
                        listOf("event", "--kind", secret),
                        listOf("event", "--kind", "1", "--timeout", secret),
                        listOf("event", "--kind", "1", "--$secret"),
                        listOf("event", "--kind", "1", secret),
                        listOf("event", "--kind", "1", "--tag", secret),
                        listOf("status", secret),
                        listOf("--connect-timeout", secret, "status"),
                    )
                for (argv in runs) {
                    val r = amy("--json", *argv.toTypedArray())
                    assertEquals(2, r.exit, "$argv: ${r.stderr}")
                    assertFalse(secret.takeLast(20) in r.stderr || secret in r.stderr, "${argv.map { it.take(12) }} printed the key: ${r.stderr}")
                }
            }
        }

    @Test
    fun whatIsCutStaysRecognizable() {
        assertEquals("unknown flag: --nsec1…", withoutKeys("unknown flag: --$nsec"))
        assertEquals("bunker://${key.pubKeyHex.take(4)}…?relay=wss://a.example&secret=…", withoutKeys("bunker://${key.pubKeyHex}?relay=wss://a.example&secret=abc"))
        assertTrue(key.npub in withoutKeys("no such user: ${key.npub}"))
    }
}
