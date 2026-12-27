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

import com.vitorpamplona.amethyst.cli.secrets.TerminalPrompt
import com.vitorpamplona.quartz.nip49PrivKeyEnc.Nip49
import java.io.ByteArrayInputStream
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KeyVerbsTest {
    private val key = Identity.create()
    private val nsec = checkNotNull(key.nsec)
    private val secretHex = checkNotNull(key.privKeyHex)

    @AfterTest
    fun teardown() {
        TerminalPrompt.answers = null
    }

    private fun <T> typing(
        text: String,
        body: () -> T,
    ): T {
        val before = System.`in`
        System.setIn(ByteArrayInputStream(text.encodeToByteArray()))
        return try {
            body()
        } finally {
            System.setIn(before)
        }
    }

    @Test
    fun aKeyThatIsNoPointOnTheCurveIsInvalid() {
        assertTrue(amyJson("key", "validate", key.pubKeyHex)["valid"].asBoolean())
        assertTrue(amyJson("key", "validate", key.npub)["valid"].asBoolean())
        // 5 is no point's x coordinate.
        assertFalse(amyJson("key", "validate", "5".padStart(64, '0'))["valid"].asBoolean())
        assertFalse(amyJson("key", "validate", "nonsense")["valid"].asBoolean())
    }

    @Test
    fun aBatchPrintsOneResultEachAndFailsWhenOneDoes() {
        val r = typing("${key.npub}\nnope\n${key.pubKeyHex}\n") { amy("--json", "key", "validate", "-") }
        assertEquals(1, r.exit)
        assertEquals(listOf(true, false, true), r.stdoutLines.map { JsonNode.parse(it)["valid"].asBoolean() })
        assertEquals(2, amy("--json", "key", "public", nsec, secretHex).stdoutLines.size)
    }

    @Test
    fun aSecretOutsideTheCurveOrderIsNotEncrypted() {
        val r = amy("--json", "key", "encrypt", "0".repeat(64), "--password", "x")
        assertEquals("bad_args", r.error()["error"].asText())
        assertEquals("", r.stdout)
    }

    @Test
    fun encryptAndDecryptAskForThePasswordOnlyWhenNoneWasGiven() {
        assertEquals(2, amy("key", "encrypt", nsec, "--password", "x", "--logn", "23").exit)
        val ncryptsec = amyJson("key", "encrypt", nsec, "--password", "pass", "--logn", "4")["ncryptsec"].asText()
        assertEquals(nsec, withEnv(Env.KEY_PASSWORD to "pass") { amyJson("key", "decrypt", ncryptsec) }["nsec"].asText())

        val typed = ArrayDeque(listOf("one", "two"))
        TerminalPrompt.answers = { _, _ -> typed.removeFirst() }
        assertEquals(2, amy("key", "encrypt", nsec, "--logn", "4").exit, "two different passwords")

        TerminalPrompt.answers = { _, _ -> null }
        val r = amy("--json", "key", "encrypt", nsec)
        assertEquals("bad_args", r.error()["error"].asText())
        assertEquals("decrypt_failed", amy("--json", "key", "decrypt", ncryptsec, "--password", "wrong").error()["error"].asText())
    }

    @Test
    fun publicAlsoGivesTheCompressedForm() {
        val compressed = amyJson("key", "public", nsec)["compressed"].asText()
        assertEquals(66, compressed.length)
        assertTrue(compressed.endsWith(key.pubKeyHex) && compressed.take(2) in setOf("02", "03"), compressed)
    }

    @Test
    fun expandPadsAShortKey() {
        assertEquals("abc".padStart(64, '0'), amyJson("key", "expand", "ABC")["hex"].asText())
        assertEquals(2, amy("key", "expand", "xyz").exit)
        assertEquals(2, amy("key", "expand", "0".repeat(65)).exit)
    }

    @Test
    fun exportPrintsTheAccountsOwnKey() =
        withSharedAmyHome {
            assertEquals(2, amy("key", "export").exit, "no account")
            amyJson("--secret-backend", "plaintext", "--account", "me", "init", "--nsec", secretHex)
            assertEquals(nsec, amyJson("key", "export")["nsec"].asText())
            assertEquals(nsec, amyJson("key", "default")["nsec"].asText())
            val ncryptsec = amyJson("key", "export", "--ncryptsec", "--logn", "4", "--password", "p")["ncryptsec"].asText()
            assertEquals(secretHex, Nip49().decrypt(ncryptsec, "p"))
            amyJson("--account", "reader", "login", key.npub)
            assertEquals("no_private_key", amy("--json", "--account", "reader", "key", "export").error()["error"].asText())
        }

    @Test
    fun loginTakesTheKeyFromAFileStdinOrAPrompt() =
        withSharedAmyHome {
            val dir = Files.createTempDirectory("amy-key-test").toFile()
            try {
                val file = dir.resolve("key").apply { writeText(nsec + "\n") }

                fun login(
                    name: String,
                    vararg how: String,
                ) = amyJson("--secret-backend", "plaintext", "--account", name, "login", *how)["hex"].asText()
                assertEquals(key.pubKeyHex, login("a", "--key-file", file.path))
                assertEquals(key.pubKeyHex, typing(nsec + "\n") { login("b", "--key-stdin") })
                TerminalPrompt.answers = { _, hidden -> nsec.takeIf { hidden } }
                assertEquals(key.pubKeyHex, login("c", "--prompt"))
                assertEquals(2, amy("--account", "d", "login", key.npub, "--key-file", file.path).exit)
                val hex = amy("--account", "e", "login", key.pubKeyHex)
                assertTrue("--private" in hex.stderr, hex.stderr)
            } finally {
                dir.deleteRecursively()
            }
        }
}
