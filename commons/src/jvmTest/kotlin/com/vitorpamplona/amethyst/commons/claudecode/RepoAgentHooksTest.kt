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
package com.vitorpamplona.amethyst.commons.claudecode

import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RepoAgentHooksTest {
    private lateinit var root: File

    @BeforeTest
    fun setUp() {
        root = Files.createTempDirectory("repo-hooks").toFile()
    }

    @AfterTest
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun claudeSettings(vararg groups: Pair<String?, List<String>>) {
        val body =
            groups.joinToString(",") { (matcher, commands) ->
                val m = matcher?.let { "\"matcher\":\"$it\"," }.orEmpty()
                val hooks = commands.joinToString(",") { "{\"type\":\"command\",\"command\":\"$it\",\"timeout\":30}" }
                "{$m\"hooks\":[$hooks]}"
            }
        File(root, ".claude").mkdirs()
        File(root, ".claude/settings.json").writeText("{\"hooks\":{\"PreToolUse\":[$body],\"Stop\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"exit 2\"}]}]}}")
    }

    @Test
    fun onlyTheShellsPreToolUseCommandHooksAreRun() {
        claudeSettings(
            "Bash|mcp__github__create_pull_request" to listOf("a.sh"),
            "Edit|Write" to listOf("never.sh"),
            null to listOf("all.sh"),
            "*" to listOf("star.sh"),
        )
        assertEquals(listOf("a.sh", "all.sh", "star.sh"), RepoAgentHooks.prePushHooks(root).map { it.command })
        assertEquals(30L, RepoAgentHooks.prePushHooks(root).first().timeoutSeconds)
    }

    @Test
    fun codexHooksStandInWhenClaudeHasNone() {
        File(root, ".codex").mkdirs()
        File(root, ".codex/hooks.json").writeText("{\"hooks\":{\"PreToolUse\":[{\"matcher\":\"^Bash$\",\"hooks\":[{\"type\":\"command\",\"command\":\"codex.sh\"}]}]}}")
        assertEquals(listOf("codex.sh"), RepoAgentHooks.prePushHooks(root).map { it.command })
        claudeSettings("Bash" to listOf("claude.sh"))
        // Shared checks: run once, from Claude's settings.
        assertEquals(listOf("claude.sh"), RepoAgentHooks.prePushHooks(root).map { it.command })
    }

    @Test
    fun aHookSeesAGitPushOfTheBranchInTheRepository() =
        runBlocking {
            val hooks = listOf(RepoAgentHooks.Hook("cat > seen.json; echo \"\$CLAUDE_PROJECT_DIR\" > dir.txt", 30))
            val outcome = RepoAgentHooks.runBeforePush(root, "origin", "agent/x", hooks)
            assertNull(outcome.blocked)
            val seen = File(root, "seen.json").readText()
            assertTrue(seen.contains("\"tool_name\":\"Bash\""), seen)
            assertTrue(seen.contains("git push --set-upstream origin agent/x"), seen)
            assertEquals(root.canonicalPath, File(File(root, "dir.txt").readText().trim()).canonicalPath)
        }

    /**
     * Runs [script] in [dir] with git's pre-push arguments, `<remote> <url>`. Git itself runs it as
     * `sh -c '<script> "$@"'`, where the trailing comment eats the `"$@"`; read from a file here
     * instead, because on Windows the JVM would cut a script full of quotes passed as an argument.
     */
    private fun runAsGitHook(
        script: String,
        dir: File,
    ): GitWorkspace.Result {
        val file = File(root, "hook.sh").apply { writeText("$script \"\$@\"\n") }
        return GitWorkspace.run(dir, listOf("sh", file.absolutePath, "origin", "https://example.invalid/r.git"), input = "")
    }

    @Test
    fun theGitHookRunsTheHooksOfTheRepositoryThatPushes() {
        val app = File(root, "app").apply { mkdirs() }
        val lib = File(root, "lib").apply { mkdirs() }
        val plain = File(root, "plain").apply { mkdirs() }
        listOf(app, lib, plain).forEach { GitWorkspace.run(it, listOf("git", "init", "--quiet")) }
        // app's hook refuses while a BLOCK file is there and says what it saw; lib's passes and leaves a mark.
        File(app, ".claude").mkdirs()
        File(app, ".claude/settings.json").writeText(
            "{\"hooks\":{\"PreToolUse\":[{\"matcher\":\"Bash\",\"hooks\":[{\"type\":\"command\",\"command\":\"cat > seen.json; test ! -f BLOCK || { echo \\\"it's blocked\\\" >&2; exit 2; }\"}]}]}}",
        )
        File(lib, ".codex").mkdirs()
        File(lib, ".codex/hooks.json").writeText("{\"hooks\":{\"PreToolUse\":[{\"matcher\":\"^Bash$\",\"hooks\":[{\"type\":\"command\",\"command\":\"touch ran\"}]}]}}")
        assertNull(RepoAgentHooks.gitHookScript(listOf(plain)))
        val script = assertNotNull(RepoAgentHooks.gitHookScript(listOf(app, lib, plain)))

        File(app, "BLOCK").writeText("x")
        val blocked = runAsGitHook(script, app)
        assertEquals(1, blocked.code, blocked.output)
        assertTrue(blocked.output.contains("it's blocked"), blocked.output)
        val seen = File(app, "seen.json").readText()
        assertTrue(seen.contains("\"command\":\"git push origin\""), seen)
        assertTrue(seen.contains("\"tool_name\":\"Bash\""), seen)

        File(app, "BLOCK").delete()
        assertEquals(0, runAsGitHook(script, app).code)
        // Each repository its own hooks: lib's ran in lib, and a repository without any pushes untouched.
        assertEquals(0, runAsGitHook(script, lib).code)
        assertTrue(File(lib, "ran").exists())
        assertEquals(0, runAsGitHook(script, plain).code)

        // A block said in JSON, with exit 0, refuses the push too.
        File(lib, ".codex/hooks.json").writeText(
            "{\"hooks\":{\"PreToolUse\":[{\"matcher\":\"Bash\",\"hooks\":[{\"type\":\"command\",\"command\":\"echo '{\\\"decision\\\": \\\"block\\\", \\\"reason\\\": \\\"no\\\"}'\"}]}]}}",
        )
        assertEquals(1, runAsGitHook(assertNotNull(RepoAgentHooks.gitHookScript(listOf(lib))), lib).code)
    }

    @Test
    fun aHookNeverTravelsAsACommandLineArgument() {
        // On Windows the JVM doesn't escape `"` inside an argument: the hook goes in a file instead.
        val script = File(root, "h.sh")
        val line = RepoAgentHooks.hookCommandLine("bash", script)
        assertEquals(listOf("bash", script.absolutePath), line)
        assertTrue(line.none { '"' in it || '\'' in it }, line.toString())
    }

    @Test
    fun theGitHookFindsTheRepositoryUnderAnotherSpellingOfItsPath() {
        // Git may name the top level differently from the JVM (`C:/x` vs `C:\x`, a symlink, `..`).
        val app = File(root, "app").apply { mkdirs() }
        GitWorkspace.run(app, listOf("git", "init", "--quiet"))
        File(app, ".claude").mkdirs()
        File(app, ".claude/settings.json").writeText("{\"hooks\":{\"PreToolUse\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"exit 2\"}]}]}}")
        val link = File(root, "link")
        val linked =
            try {
                Files.createSymbolicLink(link.toPath(), app.toPath())
                true
            } catch (e: Exception) {
                false // Windows without the symlink privilege
            }
        val spelled = if (linked) File(link, "../link") else File(app, "../app")
        val script = assertNotNull(RepoAgentHooks.gitHookScript(listOf(spelled)))
        assertEquals(1, runAsGitHook(script, app).code)
    }

    @Test
    fun exitTwoOrADenyBlocksAndContextIsPassedOn() =
        runBlocking {
            val context = "echo '{\"hookSpecificOutput\":{\"hookEventName\":\"PreToolUse\",\"additionalContext\":\"maybe a plural\"}}'"
            val fails = "echo oops >&2; exit 1"
            val blocks = "echo 'BLOCKED: format first' >&2; exit 2"
            val after = "touch ran-after"
            val outcome = RepoAgentHooks.runBeforePush(root, "origin", "b", listOf(context, fails, blocks, after).map { RepoAgentHooks.Hook(it, 30) })
            assertEquals("BLOCKED: format first", outcome.blocked)
            assertEquals("maybe a plural", outcome.notes[0])
            assertTrue(outcome.notes[1].contains("oops"), outcome.notes[1])
            // The first block stops the rest.
            assertTrue(!File(root, "ran-after").exists())

            val deny = "echo '{\"hookSpecificOutput\":{\"permissionDecision\":\"deny\",\"permissionDecisionReason\":\"no secrets\"}}'"
            assertEquals("no secrets", RepoAgentHooks.runBeforePush(root, "origin", "b", listOf(RepoAgentHooks.Hook(deny, 30))).blocked)
            assertNotNull(RepoAgentHooks.runBeforePush(root, "origin", "b", listOf(RepoAgentHooks.Hook("exit 2", 30))).blocked)
            Unit
        }
}
