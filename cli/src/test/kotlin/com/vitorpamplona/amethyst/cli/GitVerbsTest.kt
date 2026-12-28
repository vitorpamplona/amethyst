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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The offline half of the `amy git` contract: argument errors exit 2 before any account or relay is
 * touched. The rules are tested in commons (`nip34Git`); the relay half lives in `cli/tests/git/`.
 */
class GitVerbsTest {
    private val repo = "30617:" + "1".repeat(64) + ":app"
    private val id = "a".repeat(64)

    @Test
    fun missingOrMalformedArgumentsExit2() {
        for (argv in listOf(
            listOf(),
            listOf("frobnicate"),
            listOf("announce"),
            listOf("update"),
            listOf("show", "not-a-repo"),
            listOf("refs"),
            listOf("push-ref", repo),
            listOf("tag", repo, "v1"),
            listOf("delete-branch", repo),
            listOf("explore", "extra"),
            listOf("explore", "--limit", "0"),
            listOf("follow"),
            listOf("follow", repo, "extra"),
            listOf("unfollow", "nope"),
            listOf("inbox", "--all", "--unread"),
            listOf("inbox", "extra"),
            listOf("browse", "nope"),
            listOf("cat", repo),
            listOf("log", repo, "--depth", "0"),
            listOf("blame", repo),
            listOf("show-commit", repo, "abc"),
            listOf("grep", repo, " "),
            listOf("find", repo, "a", "b"),
            listOf("issue", repo),
            listOf("issues", repo, "extra"),
            listOf("thread", "nope"),
            listOf("diff", "nope"),
            listOf("diff", id, "--revision", "0"),
            listOf("checks"),
            listOf("comment", id, "text", "extra"),
            listOf("comment", id, "text", "--line", "3"),
            listOf("comment", id, "text", "--path", "a.kt", "--line", "9-3"),
            listOf("resolve", id),
            listOf("unresolve"),
            listOf("review", id, "meh"),
            listOf("label", id),
            listOf("label", "remove", id),
            listOf("cover-note"),
            listOf("rename", id),
            listOf("checkout", "nope"),
            listOf("send", repo, "a..b"),
            listOf("send", repo, "main", "--revision-of", "nope"),
            listOf("grasp", "set"),
            listOf("grasp", "add"),
            listOf("close", id, "why", "extra"),
            // An unknown flag, or a switch given a value, is refused rather than dropped.
            listOf("show", repo, "--count"),
            listOf("show", repo, "--counts=yes"),
            listOf("inbox", "--mark-read=maybe"),
        )) {
            val r = amy("git", *argv.toTypedArray())
            assertEquals(2, r.exit, "amy git ${argv.joinToString(" ")} → ${r.stderr}")
            assertTrue(r.stderr.contains("bad_args"), r.stderr)
        }
    }

    @Test
    fun helpListsEveryVerb() {
        val r = amy("git", "--help")
        assertEquals(0, r.exit)
        for (verb in listOf(
            "init",
            "announce",
            "update",
            "list",
            "show",
            "explore",
            "following",
            "grasp list",
            "refs",
            "state",
            "push-ref",
            "tag",
            "delete-branch",
            "browse",
            "cat",
            "log",
            "blame",
            "show-commit",
            "grep",
            "find",
            "inbox",
            "issue",
            "thread",
            "diff",
            "checks",
            "pr",
            "pr-update",
            "edit",
            "send",
            "patch",
            "checkout",
            "apply",
            "merge",
            "comment",
            "resolve",
            "unresolve",
            "review",
            "label",
            "label remove",
            "rename",
            "cover-note",
        )) {
            assertTrue(r.stdout.contains("git $verb"), "help should mention git $verb")
        }
    }
}
