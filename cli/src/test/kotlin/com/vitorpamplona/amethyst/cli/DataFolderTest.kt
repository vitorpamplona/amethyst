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
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Where amy keeps its state: `--data-dir`, `AMY_HOME`, `~/.amy`, or nowhere (`AMY_STORE=memory`). */
class DataFolderTest {
    private val folder = Files.createTempDirectory("amy-folder-test").toFile()

    @AfterTest
    fun teardown() {
        folder.deleteRecursively()
    }

    @Test
    fun theFlagWinsOverTheVariableAndTheFolderIsTheRootItself() =
        withSharedAmyHome { home ->
            val flag = File(folder, "flag")
            val variable = File(folder, "variable")
            withEnv(Env.HOME to variable.path) {
                amyJson("--secret-backend", "plaintext", "--account", "a", "init")
                amyJson("--secret-backend", "plaintext", "--account", "b", "init", "--data-dir", flag.path)
                assertEquals("a", amyJson("whoami")["name"].asText(), "one run's flag does not reach the next")
            }
            assertEquals(listOf("a"), DataDir.listAccounts(variable))
            assertEquals(listOf("b"), DataDir.listAccounts(flag))
            assertFalse(File(home, ".amy").exists())
        }

    @Test
    fun onlyAFolderOfTheUsersFilesItsKeychainEntriesApart() {
        assertEquals(SecretStore.KEYCHAIN_SERVICE, SecretStore.keychainServiceOf(folder, custom = false))
        val apart = SecretStore.keychainServiceOf(folder, custom = true)
        assertNotEquals(SecretStore.KEYCHAIN_SERVICE, apart)
        assertNotEquals(apart, SecretStore.keychainServiceOf(File(folder, "other"), custom = true))
    }

    @Test
    fun anUnknownStoreIsAnError() = withEnv(StoreFactory.ENV to "mongo") { assertEquals(2, amy("fetch", "--kind", "1", "--relay", "ws://127.0.0.1:1").exit) }

    @Test
    fun aMemoryStoreLeavesNothingBehindAndHasNothingToMaintain() =
        withSharedAmyHome { home ->
            withEnv(StoreFactory.ENV to "memory") {
                fetchesANote()
                assertEquals("no_store", amy("--json", "store", "stat").error()["error"].asText())
            }
            assertFalse(File(home, ".amy").exists())
        }

    /** A regular file where the folder should be: unlike a read-only one, root can't write there either. */
    @Test
    fun withNowhereToWriteReadsGoOnAndAnAccountIsToldWhy() {
        val blocked = File(folder, "file").apply { writeText("") }
        withEnv(Env.HOME to File(blocked, "amy").path) {
            val stderr = fetchesANote()
            assertEquals(1, Regex("warning: amy can't write").findAll(stderr).count(), stderr)
        }
        val root = File(folder, "root")
        amyJson("--secret-backend", "plaintext", "--account", "me", "init", "--data-dir", root.path)
        assertTrue(File(root, "shared").deleteRecursively())
        File(root, "shared").writeText("")
        val r = amy("--json", "event", "--kind", "1", "--data-dir", root.path)
        assertEquals(1, r.exit)
        assertTrue(root.path in r.error()["detail"].asText(), r.stderr)
    }

    private fun fetchesANote(): String =
        OpenRelay().use { relay ->
            val note: Event = NostrSignerSync(KeyPair()).sign(TextNoteEvent.build("hi"))
            runBlocking { relay.engine.store.insert(note) }
            val r = amy("--json", "fetch", "--kind", "1", "--relay", relay.url)
            assertEquals(0, r.exit, r.stderr)
            assertEquals(1, JsonNode.parse(r.stdoutLines.single())["count"].asInt())
            r.stderr
        }
}
