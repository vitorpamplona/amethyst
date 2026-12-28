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

import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.CliResult
import com.vitorpamplona.amethyst.cli.amy
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the working-copy verbs refuse before they reach a relay or a server. The rest is in cli/tests/git/git-grasp-e2e.sh. */
class GitCheckoutArgsTest {
    private val folder: File = Files.createTempDirectory("amy-git-args").toFile()
    private val npub = "npub180cvv07tjdrrgpa0j7j7tmnyl2yr6yr7l8j4s3evf6u64th6gkwsyjh6w6"

    @AfterTest
    fun cleanUp() {
        assertTrue(folder.deleteRecursively())
    }

    private fun assertBadArgs(
        result: CliResult,
        about: String,
    ) {
        assertEquals(2, result.exit, result.stderr)
        assertTrue(about in result.stderr, result.stderr)
        assertEquals("", result.stdout)
    }

    @Test
    fun aFolderNameComesFromTheIdentifierAndStaysOneFolder() {
        assertEquals("app", GitCheckoutCommands.folderFor("app"))
        assertEquals("app", GitCheckoutCommands.folderFor("app.git"))
        assertEquals("group-app", GitCheckoutCommands.folderFor("group/app"))
        assertEquals("etc-passwd", GitCheckoutCommands.folderFor("../../etc/passwd"))
        assertEquals("rf", GitCheckoutCommands.folderFor("-rf"))
        listOf("..", ".", "", "---", ".git").forEach { assertFailsWith<BadArgs>(it) { GitCheckoutCommands.folderFor(it) } }
        listOf("../x", "a/../../b", "..\\x", "/etc").forEach {
            val name = GitCheckoutCommands.folderFor(it)
            assertEquals(folder, File(folder, name).normalize().parentFile, name)
        }
    }

    @Test
    fun aCloneNeverTouchesAFolderWithFiles() {
        val file = File(folder, "notes").apply { writeText("mine") }
        assertBadArgs(amy("git", "clone", "$npub/app", folder.path), "not empty")
        assertBadArgs(amy("git", "clone", "$npub/app", file.path), "not empty")
        assertEquals("mine", file.readText())
    }

    @Test
    fun aCloneTakesOnlyPlainUrls() {
        val target = File(folder, "new")
        listOf("ext::sh -c id", "file:///etc", "ssh://git@h/a.git", "https://user:secret@h/a.git", "app").forEach {
            assertEquals(2, amy("git", "clone", it, target.path).exit, it)
            assertFalse(target.exists(), it)
        }
    }

    @Test
    fun oneStrategyOnly() {
        assertEquals(0, ProcessBuilder("git", "init", "-q", folder.path).start().waitFor())
        assertBadArgs(amy("git", "pull", "--repo", folder.path, "--repo-addr", "$npub/app", "--rebase", "--ff-only"), "exclude each other")
        assertBadArgs(amy("git", "pull", "main:--force", "--repo", folder.path, "--repo-addr", "$npub/app"), "not a branch name")
    }

    @Test
    fun outsideACheckoutTheRepositoryMustBeNamed() {
        assertBadArgs(amy("git", "fetch", "$npub/app", "--repo", folder.path), "not in a git checkout")
        assertBadArgs(amy("git", "show", "--repo", folder.path), "expected a repository")
    }

    /** One word is REPO or BODY: a mistyped address must not be published as an issue's text. */
    @Test
    fun aMistypedAddressIsNotPublishedAsText() {
        assertBadArgs(amy("git", "issue", "npub1typo/app", "--subject", "x"), "expected a repository")
    }

    @Test
    fun anUnknownFlagStopsEveryVerb() {
        listOf("status", "sync", "fetch", "show").forEach {
            assertBadArgs(amy("git", it, "$npub/app", "--repo", folder.path, "--nope"), if (it == "fetch") "checkout" else "--nope")
        }
    }
}
