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

import com.vitorpamplona.amethyst.commons.claudecode.containers.ContainerFolders
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.File
import java.io.IOException

/**
 * The checks a repository gives its coding agents before code leaves the machine: the
 * `PreToolUse` command hooks of its `.claude/settings.json` (or, without those, its
 * `.codex/hooks.json`) that watch the shell tool, run as Claude Code would run them for a
 * `git push` of the branch.
 *
 * A workstream's agent works in the workstream's folder, above the clones, so the agent never
 * loads a clone's own settings and those hooks never fire on their own. When the app publishes
 * for the agent ([PublishToolServer.OPEN]) it runs them here, so the work goes out with the same
 * checks it would have met had the agent pushed it from inside the repository.
 *
 * Like Claude Code: exit code 2, or a `permissionDecision` of `deny`, blocks, with what the
 * hook said; any other failure is reported and does not block; `additionalContext` is passed on.
 */
object RepoAgentHooks {
    private const val TAG = "RepoAgentHooks"
    private const val DEFAULT_TIMEOUT_SECONDS = 60L
    private const val SHELL_TOOL = "Bash"
    private const val SAID_CHARS = 4_000

    data class Hook(
        val command: String,
        val timeoutSeconds: Long,
    )

    data class Outcome(
        /** Why a hook refused the push, in its words; null when none did. */
        val blocked: String?,
        /** What the hooks asked to pass on, and hooks that failed without blocking. */
        val notes: List<String>,
    )

    private val json = Json { ignoreUnknownKeys = true }

    /** The hooks [root] runs before its agent's shell commands, Claude Code's first. */
    fun prePushHooks(root: File): List<Hook> {
        // A container workstream's checkout is in its container: its settings are read there.
        val container = ContainerFolders.of(root)
        if (container != null) {
            fun read(path: String): List<Hook> {
                val text = container.runtime.exec(container.container, listOf("cat", File(root, path).path))
                if (!text.ok) return emptyList()
                val tmp = File.createTempFile("amethyst-hooks", ".json")
                return try {
                    tmp.writeText(text.output)
                    hooksIn(tmp)
                } finally {
                    if (!tmp.delete()) tmp.deleteOnExit()
                }
            }
            return read(".claude/settings.json").ifEmpty { read(".codex/hooks.json") }
        }
        val claude = hooksIn(File(root, ".claude/settings.json"))
        return claude.ifEmpty { hooksIn(File(root, ".codex/hooks.json")) }
    }

    internal fun hooksIn(file: File): List<Hook> {
        if (!file.isFile) return emptyList()
        val parsed =
            try {
                json.parseToJsonElement(file.readText()) as? JsonObject
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Could not read $file", e)
                null
            } ?: return emptyList()
        val groups = ((parsed["hooks"] as? JsonObject)?.get("PreToolUse") as? JsonArray).orEmpty()
        return groups.flatMap { group ->
            val obj = group as? JsonObject ?: return@flatMap emptyList()
            if (!matchesShell(obj["matcher"].string())) return@flatMap emptyList()
            (obj["hooks"] as? JsonArray).orEmpty().mapNotNull { hook ->
                val h = hook as? JsonObject ?: return@mapNotNull null
                if (h["type"].string() != "command") return@mapNotNull null
                val command = h["command"].string()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val timeout = (h["timeout"] as? JsonPrimitive)?.intOrNull?.toLong()?.takeIf { it > 0 } ?: DEFAULT_TIMEOUT_SECONDS
                Hook(command, timeout)
            }
        }
    }

    /** Claude Code's matcher rules: none, empty or `*` match every tool; otherwise a pattern. */
    internal fun matchesShell(matcher: String?): Boolean {
        if (matcher.isNullOrBlank() || matcher == "*") return true
        return try {
            Regex(matcher).containsMatchIn(SHELL_TOOL)
        } catch (e: IllegalArgumentException) {
            matcher == SHELL_TOOL
        }
    }

    /** What Claude Code hands a `PreToolUse` hook for the agent's `git push` of [branch]. */
    internal fun pushPayload(
        root: File,
        remote: String,
        branch: String,
    ): String =
        buildJsonObject {
            put("hook_event_name", "PreToolUse")
            put("cwd", root.absolutePath)
            put("tool_name", SHELL_TOOL)
            putJsonObject("tool_input") { put("command", "git push --set-upstream $remote $branch") }
        }.toString()

    /** Runs [root]'s hooks for a push of [branch]: the first to block stops the rest. */
    suspend fun runBeforePush(
        root: File,
        remote: String,
        branch: String,
        hooks: List<Hook> = prePushHooks(root),
    ): Outcome {
        val payload = pushPayload(root, remote, branch)
        val notes = mutableListOf<String>()
        for (hook in hooks) {
            val result =
                runInterruptible(Dispatchers.IO) {
                    val script =
                        try {
                            File.createTempFile("amethyst-hook", ".sh").apply { writeText(hook.command) }
                        } catch (e: IOException) {
                            return@runInterruptible GitWorkspace.Result(-1, "could not write ${hook.command} to a script: ${e.message}")
                        }
                    try {
                        GitWorkspace.run(
                            root,
                            hookCommandLine(BuildGate.bash(), script),
                            timeoutSeconds = hook.timeoutSeconds,
                            input = payload,
                            environment = AndroidSdk.environment() + ("CLAUDE_PROJECT_DIR" to root.absolutePath),
                        )
                    } finally {
                        if (!script.delete() && script.exists()) Log.w(TAG) { "could not delete $script" }
                    }
                }
            val said = result.output.trim().takeLast(SAID_CHARS)
            val answer = answerIn(said)
            val denied = answer?.let(::deniedBy)
            when {
                result.code == 2 -> return Outcome(said.ifEmpty { "${hook.command} refused the push" }, notes)
                denied != null -> return Outcome(denied, notes)
                result.code != 0 -> notes.add("${hook.command} failed (exit ${result.code}) without blocking: ${said.takeLast(500)}")
                else -> answer?.let(::contextOf)?.let(notes::add)
            }
        }
        return Outcome(null, notes)
    }

    /**
     * How a hook runs: [bash] reading the hook's command from [script], never `bash -c <command>`.
     * On Windows the JVM joins a process's arguments into one command line without escaping the
     * double quotes inside them, so a command holding `"` reached bash cut into pieces
     * ("unexpected EOF while looking for matching `'`") and its exit code 2 read as a block.
     */
    internal fun hookCommandLine(
        bash: String,
        script: File,
    ): List<String> = listOf(bash, script.absolutePath)

    /**
     * A git `pre-push` hook (run by git as `sh -c '<script> "$@"' <script> <remote> <url>`, like
     * [PushGuard.script]) that runs the agent push hooks of whichever of [repos] is pushing, as
     * [runBeforePush] does: so an agent's own `git push` from a clone it never loaded the settings
     * of meets the same checks. The hooks are read now, when the session starts, and written into
     * the script. Null when none of [repos] has any.
     */
    fun gitHookScript(repos: List<File>): String? {
        val withHooks = repos.map { it.absolutePath.replace(File.separatorChar, '/') to prePushHooks(it) }.filter { it.second.isNotEmpty() }
        if (withHooks.isEmpty()) return null
        // `-ef` (same file), not a string match: on Windows git names the top level `C:/x/y`, the JVM `C:\x\y`.
        val cases =
            withHooks.joinToString("\n") { (path, hooks) ->
                "if [ \"${'$'}top\" -ef " + shellWord(path) + " ]; then" + hooks.joinToString("") { " run ${it.timeoutSeconds} " + shellWord(it.command) + ";" } + " exit 0; fi"
            }
        return """
            |# Amethyst: the repository's own agent push hooks (RepoAgentHooks), as Claude Code would run them before a git push.
            |top=${'$'}(git rev-parse --show-toplevel 2>/dev/null)
            |payload=${'$'}(printf '{"hook_event_name":"PreToolUse","cwd":"%s","tool_name":"$SHELL_TOOL","tool_input":{"command":"git push %s"}}' "${'$'}top" "${'$'}1")
            |limit=
            |# Coreutils' timeout only: Windows' own timeout.exe, which can come first on the PATH, takes no command.
            |timeout 5 true > /dev/null 2>&1 && limit=timeout
            |run() {
            |    # As Claude Code: past its timeout a hook is stopped, and that doesn't block.
            |    out=${'$'}(printf '%s' "${'$'}payload" | (cd "${'$'}top" && CLAUDE_PROJECT_DIR="${'$'}top" ${'$'}{limit:+${'$'}limit "${'$'}1"} bash -c "${'$'}2") 2>&1)
            |    rc=${'$'}?
            |    [ -n "${'$'}out" ] && printf '%s\n' "${'$'}out" >&2
            |    if [ "${'$'}rc" -eq 2 ] || printf '%s' "${'$'}out" | grep -Eq '"permissionDecision" *: *"deny"|"decision" *: *"block"'; then
            |        echo "amethyst: not pushed: the repository's agent hook above refused it. Fix what it says, commit, and push again." >&2
            |        exit 1
            |    fi
            |}
            |[ -n "${'$'}top" ] || exit 0
            |$cases
            |exit 0
            |#
            """.trimMargin()
    }

    private fun shellWord(value: String) = "'" + value.replace("'", "'\\''") + "'"

    /** The JSON object a hook printed, if it printed one. */
    private fun answerIn(output: String): JsonObject? {
        val start = output.indexOf('{')
        val end = output.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return try {
            json.parseToJsonElement(output.substring(start, end + 1)) as? JsonObject
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    private fun specific(answer: JsonObject) = answer["hookSpecificOutput"] as? JsonObject

    private fun deniedBy(answer: JsonObject): String? {
        val out = specific(answer)
        if (out?.get("permissionDecision").string() == "deny") return out?.get("permissionDecisionReason").string() ?: "A hook refused the push"
        if (answer["decision"].string() == "block") return answer["reason"].string() ?: "A hook refused the push"
        return null
    }

    private fun contextOf(answer: JsonObject): String? = specific(answer)?.get("additionalContext").string()?.takeIf { it.isNotBlank() }

    private fun JsonElement?.string() = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
}
