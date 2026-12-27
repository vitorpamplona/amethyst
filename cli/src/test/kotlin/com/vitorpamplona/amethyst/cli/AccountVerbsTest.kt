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

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Runs `amy` with `--json` semantics expected to succeed, and returns its one JSON object. */
internal fun amyOk(vararg argv: String): JsonNode {
    val r = amy("--secret-backend", "plaintext", "--json", *argv)
    assertEquals(0, r.exit, "amy ${argv.joinToString(" ")} → ${r.stderr}")
    return JsonNode.parse(r.stdout.trim())
}

internal fun assertBadArgs(vararg argv: String) {
    val r = amy(*argv)
    assertEquals(2, r.exit, "amy ${argv.joinToString(" ")} → ${r.stderr}")
    assertTrue(r.stderr.contains("bad_args"), r.stderr)
}

/** The account verbs that need no relay: keys in and out, names, and what each refuses. */
class AccountVerbsTest {
    @Test
    fun malformedArgumentsExit2() {
        for (argv in listOf(
            arrayOf("account"),
            arrayOf("account", "rename", "a"),
            arrayOf("account", "rename", "a", "b", "c"),
            arrayOf("alias", "set", "bob"),
            arrayOf("alias", "remove"),
            arrayOf("nip05"),
            arrayOf("nip05", "resolve"),
            arrayOf("key", "export", "--password", "x", "--plain"),
            arrayOf("key", "export"),
            arrayOf("key", "export", "--plain", "extra"),
            arrayOf("key", "generate", "--pasword", "x"),
            arrayOf("key", "encrypt", "nsec1x"),
            arrayOf("use", "a", "b"),
            arrayOf("login"),
        )) {
            assertBadArgs(*argv)
        }
    }

    @Test
    fun theKeyIsPrintedByKeyExportOnly() {
        withSharedAmyHome { home ->
            val minted = amyOk("key", "generate")
            val nsec = minted["nsec"].asText()
            val npub = minted["npub"].asText()

            val init = amy("--account", "a", "--secret-backend", "plaintext", "--json", "init", "--nsec", nsec)
            assertEquals(0, init.exit, init.stderr)
            assertFalse(init.stdout.contains(nsec) || init.stderr.contains(nsec))
            assertEquals(npub, amyOk("--account", "a", "whoami")["npub"].asText())

            val plain = amy("--account", "a", "--json", "key", "export", "--plain")
            assertEquals(0, plain.exit, plain.stderr)
            assertEquals(nsec, JsonNode.parse(plain.stdout.trim())["nsec"].asText())
            assertTrue(plain.stderr.isNotBlank(), "a plain export warns")

            val file = File(home, "key.txt")
            val saved = amy("--account", "a", "--json", "key", "export", "--password", "pw", "--out", file.path)
            assertEquals(0, saved.exit, saved.stderr)
            assertFalse(saved.stdout.contains("ncryptsec1"), saved.stdout)
            assertTrue(file.readText().trim().startsWith("ncryptsec1"))
            assertEquals(nsec, amyOk("key", "decrypt", file.readText().trim(), "--password", "pw")["nsec"].asText())

            val again = amy("--account", "a", "--json", "key", "export", "--password", "pw", "--out", file.path)
            assertEquals(1, again.exit, "an existing file is never overwritten")
        }
    }

    @Test
    fun initRefusesAnotherIdentity() {
        withSharedAmyHome {
            amyOk("--account", "a", "init")
            val npub = amyOk("--account", "a", "whoami")["npub"].asText()
            val other = amyOk("key", "generate")["nsec"].asText()
            val r = amy("--account", "a", "init", "--nsec", other)
            assertEquals(1, r.exit, r.stderr)
            assertTrue(r.stderr.contains("exists"), r.stderr)
            assertEquals(npub, amyOk("--account", "a", "whoami")["npub"].asText())
        }
    }

    @Test
    fun renameMovesTheDirectoryAndThePin() {
        withSharedAmyHome { home ->
            amyOk("--account", "a", "init")
            amyOk("--account", "taken", "init")
            amyOk("use", "a")
            assertEquals(1, amy("account", "rename", "a", "taken").exit)
            assertEquals(1, amy("account", "rename", "missing", "b").exit)
            val r = amyOk("account", "rename", "a", "b")
            assertTrue(r["pinned"].asBoolean())
            assertFalse(File(home, "a").exists() || File(home, ".amy/a").exists())
            assertEquals("b", amyOk("whoami")["name"].asText())
        }
    }

    @Test
    fun anAliasIsSetListedAndRemoved() {
        withSharedAmyHome {
            amyOk("--account", "a", "init")
            val bob = amyOk("key", "generate")["npub"].asText()
            amyOk("--account", "a", "alias", "set", "bob", bob)
            assertTrue(amy("--account", "a", "--json", "alias", "list").stdout.contains(bob))
            assertBadArgs("--account", "a", "alias", "set", "not a name", bob)
            amyOk("--account", "a", "alias", "remove", "bob")
            assertFalse(amy("--account", "a", "--json", "alias", "list").stdout.contains(bob))
            assertEquals(1, amy("--account", "a", "alias", "remove", "bob").exit)
        }
    }

    @Test
    fun aMistypedKeyIsNotEchoed() {
        withSharedAmyHome {
            val nsec = amyOk("key", "generate")["nsec"].asText()
            val typo = nsec.dropLast(3) + if (nsec.endsWith("qqq")) "ppp" else "qqq"
            for (argv in listOf(arrayOf("--account", "a", "init", "--nsec", typo), arrayOf("key", "public", typo))) {
                val r = amy(*argv)
                assertEquals(2, r.exit, r.stderr)
                assertFalse((r.stdout + r.stderr).contains(typo.take(20)), r.stderr)
            }
        }
    }

    @Test
    fun aMistypedAccountLeavesNothingBehind() {
        withSharedAmyHome { home ->
            amyOk("--account", "main", "init")
            assertEquals(1, amy("--account", "mian", "whoami").exit)
            assertEquals(0, amy("--account", "ghost", "login", "--help").exit)
            assertEquals(1, amy("--account", "ghost", "bunker", "forget", "abcdef").exit)
            assertEquals(1, amy("--account", "ghost", "bunker", "--timeout", "1").exit)
            assertEquals(listOf("main"), DataDir.listAccounts(File(home, ".amy")))
            assertTrue(File(home, ".amy/older").mkdirs())
            assertEquals("main", amyOk("whoami")["name"].asText(), "a directory with no identity is not a second account")
        }
    }

    @Test
    fun logoffKeepsWhatAnotherLocalAccountWrote() {
        withSharedAmyHome {
            amyOk("--account", "a", "init")
            amyOk("--account", "b", "init")
            val a = amyOk("--account", "a", "whoami")["hex"].asText()
            val file = File(it, "events.ndjson")
            for (account in listOf("a", "b")) {
                file.appendText(amyOk("--account", account, "event", "--kind", "1", "--content", account, "--tags", """[["p","$a"]]""")["event"].toString() + "\n")
            }
            assertEquals(2, amyOk("--account", "b", "store", "import", file.path)["imported"].asInt())
            val dry = amy("--account", "a", "--json", "logoff", "--offline")
            assertEquals(1, JsonNode.parse(dry.stdout.trim())["events_to_purge"].asInt(), dry.stdout)
            assertEquals(1, amyOk("--account", "a", "logoff", "--offline", "--yes")["events_purged"].asInt())
            assertEquals(1, amyOk("--account", "b", "store", "query", "--kind", "1", "--count")["count"].asInt())
        }
    }

    @Test
    fun logoffWithoutYesDeletesNothing() {
        withSharedAmyHome {
            amyOk("--account", "a", "init")
            assertEquals(2, amy("--account", "a", "logoff", "--offline").exit)
            amyOk("--account", "a", "whoami")
            assertEquals(0, amy("--account", "a", "logoff", "--offline", "--yes").exit)
            assertEquals(1, amy("--account", "a", "whoami").exit)
        }
    }
}
