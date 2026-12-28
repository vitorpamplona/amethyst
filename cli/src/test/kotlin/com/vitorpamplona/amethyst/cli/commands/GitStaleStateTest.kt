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

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.CliResult
import com.vitorpamplona.amethyst.cli.JsonNode
import com.vitorpamplona.amethyst.cli.ServeOptions
import com.vitorpamplona.amethyst.cli.ServedRelay
import com.vitorpamplona.amethyst.cli.amy
import com.vitorpamplona.amethyst.cli.withSharedAmyHome
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the git verbs do while the relay that has a repository's state is down and another one answers. */
class GitStaleStateTest {
    private val folder: File = Files.createTempDirectory("amy-git-stale").toFile()
    private val relays = ArrayList<ServedRelay>()
    private val c1 = "1".repeat(40)
    private val c2 = "2".repeat(40)

    @AfterTest
    fun cleanUp() {
        relays.forEach { it.close() }
        assertTrue(folder.deleteRecursively())
    }

    private fun relay(port: Int = 0): ServedRelay = runBlocking { ServedRelay.start(ServeOptions.read(Args(arrayOf("--port", "$port"), booleanFlags = ServeOptions.SWITCHES)), emptySet(), emptySet(), null, null) }.also { relays += it }

    private fun git(vararg argv: String) = amy("--json", "--secret-backend", "plaintext", "git", *argv)

    private fun json(result: CliResult): JsonNode {
        assertEquals(0, result.exit, result.stderr)
        return JsonNode.parse(result.stdout)
    }

    private fun errorOf(result: CliResult): String = JsonNode.parse(result.stderr.lines().first { it.startsWith("{") })["error"].asText()

    private fun git(
        dir: File,
        vararg args: String,
    ) = assertEquals(0, ProcessBuilder("git", "-c", "user.name=t", "-c", "user.email=t@e.st", *args).directory(dir).start().waitFor())

    private fun checkout(): File =
        File(folder, "work").apply {
            assertTrue(mkdirs())
            git(this, "init", "-q", "-b", "main")
            File(this, "a").writeText("1")
            git(this, "add", "a")
            git(this, "commit", "-q", "-m", "one")
        }

    @Test
    fun aStateIsNotSignedOverOneThatMayBeNewer() =
        withSharedAmyHome {
            val outbox = relay().server.url
            val own = relay()
            val home = own.server.url
            assertEquals(0, amy("--account", "m", "--secret-backend", "plaintext", "init").exit)
            json(git("announce", "--name", "app", "--d", "app", "--clone", "http://127.0.0.1:1/app.git", "--relay", home))
            val first = json(git("state", "app", "--head", "main", "--branch", "main=$c1,dev=$c1", "--tag", "v1.0=$c1", "--relay", home))
            own.close()

            // The outbox answers that it knows no state, which says nothing.
            val refused = git("state", "app", "--branch", "main=$c2", "--relay", outbox)
            assertEquals(124, refused.exit, refused.stdout)
            assertEquals("timeout", errorOf(refused))
            assertTrue("--allow-stale" in refused.stderr)

            val forced = json(git("state", "app", "--branch", "main=$c2", "--relay", outbox, "--allow-stale"))
            assertEquals(first["event_id"].asText(), forced["previous_event_id"].asText())
            assertEquals("3", forced["refs"].asText())
            assertEquals("main", forced["head"].asText())
            assertEquals("true", forced["stale"].asText())

            // Back, and empty. `init` in a checkout with one branch would have dropped dev and v1.0.
            relay(own.port)
            val again = json(git("init", "--repo", checkout().path, "--d", "app", "--relay", outbox))
            assertFalse(again.has("state_event_id"))
            assertEquals("already_signed", again["state_skipped"].asText())
        }

    /** The same, on a machine that never saw the state: nothing is known, and that is not the same as there being none. */
    @Test
    fun aFirstStateNeedsEveryRelaysWord() =
        withSharedAmyHome {
            val outbox = relay().server.url
            val own = relay()
            assertEquals(0, amy("--account", "m", "--secret-backend", "plaintext", "init").exit)
            json(git("announce", "--name", "app", "--d", "app", "--clone", "http://127.0.0.1:1/app.git", "--relay", own.server.url))
            own.close()
            val refused = git("state", "app", "--branch", "main=$c1", "--relay", outbox)
            assertEquals(124, refused.exit, refused.stdout)
            assertEquals("timeout", errorOf(refused))
        }

    @Test
    fun aCloneWithoutASignedStateIsRefused() =
        withSharedAmyHome {
            val home = relay().server.url
            assertEquals(0, amy("--account", "m", "--secret-backend", "plaintext", "init").exit)
            val address = json(git("announce", "--name", "app", "--d", "app", "--clone", "http://127.0.0.1:1/app.git", "--relay", home))["address"].asText()
            val target = File(folder, "clone")
            val refused = git("clone", address, target.path, "--relay", home)
            assertEquals("no_signed_state", errorOf(refused))
            assertFalse(target.exists())
            // Asked for, it goes on to the servers.
            assertEquals("unreachable", errorOf(git("clone", address, target.path, "--relay", home, "--unverified")))
            assertFalse(target.exists())
        }

    /** Announcing on servers nobody named hands the code to strangers. */
    @Test
    fun initPicksNoPublicServerByItself() =
        withSharedAmyHome {
            val home = relay().server.url
            assertEquals(0, amy("--account", "m", "--secret-backend", "plaintext", "init").exit)
            val dir = checkout()
            val refused = git("init", "--repo", dir.path, "--relay", home)
            assertEquals("no_servers", errorOf(refused))
            listOf("--default-grasp", "--grasp", "--no-grasp").forEach { assertTrue(it in refused.stderr, it) }
            assertEquals("", refused.stdout)
            assertEquals(2, git("init", "--repo", dir.path, "--relay", home, "--no-grasp", "--default-grasp").exit)
            assertTrue(json(git("init", "--repo", dir.path, "--relay", home, "--no-grasp")).has("state_event_id"))
        }

    @Test
    fun aPullLeavesAnUnfinishedMergeAlone() {
        val dir = checkout()
        git(dir, "checkout", "-q", "-b", "other")
        File(dir, "a").writeText("other")
        git(dir, "commit", "-q", "-a", "-m", "other")
        git(dir, "checkout", "-q", "main")
        File(dir, "a").writeText("mine")
        git(dir, "commit", "-q", "-a", "-m", "mine")
        assertEquals(1, ProcessBuilder("git", "-c", "user.name=t", "-c", "user.email=t@e.st", "merge", "-q", "other").directory(dir).start().waitFor())
        val refused = git("pull", "--repo", dir.path, "--repo-addr", "npub180cvv07tjdrrgpa0j7j7tmnyl2yr6yr7l8j4s3evf6u64th6gkwsyjh6w6/app")
        assertEquals("merge_in_progress", errorOf(refused))
        assertFalse("--abort" in refused.stderr, refused.stderr)
        assertTrue(File(dir, ".git/MERGE_HEAD").exists())
    }
}
