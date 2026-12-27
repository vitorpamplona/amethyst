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

import com.vitorpamplona.amethyst.cli.secrets.SecretStore
import com.vitorpamplona.amethyst.cli.secrets.TerminalPrompt
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip49PrivKeyEnc.Nip49
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** A key for one run (`--sec`, `--sec-file`, `--prompt-sec`, `AMY_SECRET_KEY`): it signs, and nothing of it stays. */
class OneOffKeyTest {
    private val key = Identity.create()
    private val nsec = checkNotNull(key.nsec)
    private val secretHex = checkNotNull(key.privKeyHex)
    private val files = Files.createTempDirectory("amy-key-test").toFile()

    @AfterTest
    fun teardown() {
        TerminalPrompt.answers = null
        files.deleteRecursively()
    }

    private fun temporaryFolders() = File(System.getProperty("java.io.tmpdir")).list { _, name -> Regex("amy-\\d+").matches(name) }.orEmpty().toSet()

    private fun signer(vararg argv: String): String = Event.fromJson(amyJson("event", "--kind", "1", "--content", "x", *argv)["event"].toString()).pubKey

    private fun file(text: String) = File(files, "key").apply { writeText(text) }.path

    @Test
    fun everySourceSignsAndSavesNothing() =
        withSharedAmyHome { home ->
            val before = temporaryFolders()
            assertEquals(key.pubKeyHex, signer("--sec", nsec))
            assertEquals(key.pubKeyHex, signer("--sec", secretHex), "bare hex is a private key")
            assertEquals(key.pubKeyHex, signer("--sec-file", file(nsec + "\n")))
            TerminalPrompt.answers = { _, hidden -> nsec.takeIf { hidden } }
            assertEquals(key.pubKeyHex, signer("--prompt-sec"))
            withEnv(Env.SECRET_KEY to nsec) { assertEquals(key.pubKeyHex, signer()) }

            assertEquals(emptyList(), DataDir.listAccounts(File(home, ".amy")))
            assertEquals(before, temporaryFolders())
            assertTrue(home.walkTopDown().filter { it.isFile }.none { secretHex in it.readText(Charsets.ISO_8859_1) }, "the key is nowhere under the home")
        }

    @Test
    fun anEncryptedKeyTakesItsPasswordNotTheStoragePassphrase() =
        withSharedAmyHome {
            val ncryptsec = Nip49().encrypt(secretHex, "right", 4)
            withEnv(Env.KEY_PASSWORD to "right") { assertEquals(key.pubKeyHex, signer("--sec", ncryptsec)) }
            assertEquals(key.pubKeyHex, signer("--sec", ncryptsec, "--password-file", file("right\n")))

            val typed = ArrayDeque(listOf("wrong", "right"))
            TerminalPrompt.answers = { _, _ -> typed.removeFirst() }
            assertEquals(key.pubKeyHex, signer("--sec", ncryptsec), "a typed password gets another try")

            var asked = 0
            TerminalPrompt.answers = { _, _ -> "wrong".also { asked++ } }
            assertEquals(2, amy("event", "--kind", "1", "--sec", ncryptsec).exit)
            assertEquals(3, asked)
        }

    @Test
    fun anExplicitKeyThatCannotApplyIsRefusedAndTheVariableIsNot() =
        withSharedAmyHome {
            val me = initAccount()["hex"].asText()
            for (command in listOf(listOf("event", "--kind", "1", "--account", "me"), listOf("login", "npub"), listOf("use"), listOf("key", "generate"), listOf("marmot", "group", "list"), listOf("event", "--kind", "1", "--nip07"))) {
                val r = amy("--json", *command.toTypedArray(), "--sec", nsec)
                assertEquals(2, r.exit, "$command: ${r.stderr}")
                assertFalse(nsec in r.stderr, "the key is not repeated")
            }
            withEnv(Env.SECRET_KEY to nsec) {
                assertEquals(me, signer("--account", "me"), "--account wins over the variable")
                assertEquals(0, amy("key", "generate").exit)
                assertEquals(0, amy("use").exit)
                assertEquals(0, amy("--secret-backend", "plaintext", "--account", "other", "init").exit)
            }
        }

    @Test
    fun aMistypedKeyIsNotRepeated() {
        val bad = nsec.dropLast(1)
        val r = amy("--json", "event", "--kind", "1", "--sec", bad)
        assertEquals(2, r.exit)
        assertFalse(bad in r.stderr, r.stderr)
        assertFalse(bad in amy("--json", "init", "--nsec", bad).stderr)
    }

    /** As in the apps, a text with a private key in it is refused, not published and not reworded. */
    @Test
    fun aTextWithAPrivateKeyIsNotSigned() =
        withSharedAmyHome {
            val other = checkNotNull(Identity.create().nsec)
            for (text in listOf("mine is $nsec", "https://example.com/?k=$other", secretHex)) {
                for (argv in listOf(
                    listOf("event", "--kind", "1", "--content", text),
                    listOf("event", "--kind", "1", "--content", "x", "--tag", "subject=$text"),
                    listOf("notes", "post", text, "--relay", "ws://127.0.0.1:9"),
                    listOf("geochat", "send", "u4pruyd", text, "--seed", "00".repeat(32), "--relay", "ws://127.0.0.1:9"),
                )) {
                    val r = amy("--json", *argv.toTypedArray(), "--sec", nsec)
                    assertEquals(1, r.exit, "$argv: ${r.stdout} ${r.stderr}")
                    assertTrue("secret_key_in_text" in r.stderr, r.stderr)
                    assertEquals("", r.stdout)
                    for (secret in listOf(nsec, other, secretHex)) assertFalse(secret in r.stderr, "the key is not repeated")
                }
            }
        }

    @Test
    fun whoamiAndStatusNameIt() =
        withSharedAmyHome {
            val who = amyJson("whoami", "--sec", nsec)
            assertEquals(key.npub, who["npub"].asText())
            assertTrue(who["one_off"].asBoolean())
            assertEquals(key.npub, amyJson("status", "--sec", nsec)["one_off_key"]["npub"].asText())
            assertFalse(amyJson("status").has("one_off_key"))
        }

    /** Each of these would stop to ask: for a password, in a browser, or at a bunker that never answers. */
    @Test
    fun aRunThatNeedsNoKeyAsksForNone() =
        withSharedAmyHome {
            var asked = 0
            TerminalPrompt.answers = { _, _ -> "wrong".also { asked++ } }
            val keys = listOf(Nip49().encrypt(secretHex, "right", 4), "nip07", "bunker://${key.pubKeyHex}?relay=ws://127.0.0.1:1")
            val runs = listOf(listOf("status") to 0, listOf("store", "stat") to 0, listOf("evnt") to 2, listOf("event", "--kind", "1", "--no-such-flag") to 2)
            for (given in keys) {
                for ((command, exit) in runs) {
                    val byVariable = withEnv(Env.SECRET_KEY to given) { amy("--json", *command.toTypedArray()) }
                    val byOption = amy("--json", *command.toTypedArray(), "--sec", given)
                    for (r in listOf(byVariable, byOption)) {
                        assertEquals(exit, r.exit, "$command: ${r.stderr}")
                        assertFalse("[nip07]" in r.stderr, "$command: ${r.stderr}")
                    }
                }
            }
            assertEquals(0, asked)
            withEnv(Env.SECRET_KEY to "nip07") { assertEquals(0, amy("--no-open", "store", "stat").exit, "--no-open goes with the variable too") }
            assertEquals("bunker", amyJson("status", "--sec", keys.last())["one_off_key"]["signer"].asText())
        }

    @Test
    fun ephemeralIsNewEachRunAndMachineIsNot() =
        withSharedAmyHome {
            assertNotEquals(signer("--sec", "ephemeral"), signer("--sec", "ephemeral"))
            assertEquals(signer("--sec", "machine"), signer("--sec", "machine"))
        }

    @Test
    fun aMachineWithoutAnIdKeepsARandomKey() {
        val first = MachineKey.load(files, id = null)
        assertContentEquals(first, MachineKey.load(files, id = null))
        assertFalse(first.contentEquals(MachineKey.load(files, id = "abc")))
        assertContentEquals(MachineKey.load(files, id = "abc"), MachineKey.load(File(files, "elsewhere"), id = "abc"))
    }

    /** One operator master per machine: a run that made its own would orphan every card signed before. */
    @Test
    fun theOperatorKeyIsTheMachinesOwn() =
        withSharedAmyHome { home ->
            initAccount()
            System.setProperty("amy.home", home.path)
            try {
                val secrets = SecretStore.from("plaintext", passphraseFile = null)
                val account = DataDir.resolve("me", secrets).operatorKeys().masterPubKey()
                val oneOff = DataDir.forOneOff(File(files, "account").apply { mkdirs() }, lazyOf(key), secrets).operatorKeys().masterPubKey()
                assertEquals(account, oneOff)
            } finally {
                System.clearProperty("amy.home")
            }
        }
}
