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
package com.vitorpamplona.claudecode.process

import com.vitorpamplona.agents.AgentNotInstalledException
import com.vitorpamplona.agents.CommandGuard
import com.vitorpamplona.agents.ContainerExec
import com.vitorpamplona.agents.HostToolServer
import com.vitorpamplona.agents.PermissionMode
import com.vitorpamplona.agents.ProcessTransport
import com.vitorpamplona.agents.putPathFirst
import com.vitorpamplona.agents.start
import com.vitorpamplona.claudecode.mcp.SdkMcpDispatcher
import kotlinx.coroutines.CoroutineScope
import java.io.File
import java.io.IOException

/** How to start a session. */
data class ClaudeCodeOptions(
    /** The folder Claude Code works in. */
    val cwd: File,
    /** Continue this session instead of starting a new one. */
    val resumeSessionId: String? = null,
    /** With [resumeSessionId]: continue in a new session that starts as a copy of that one. */
    val forkSession: Boolean = false,
    /**
     * With [resumeSessionId]: keep the history only up to and including this assistant message
     * (its uuid), dropping what came after. With [forkSession] the source stays whole.
     */
    val resumeSessionAt: String? = null,
    /** A model alias (`opus`, `sonnet`) or full name; null for the user's default. */
    val model: String? = null,
    val permissionMode: PermissionMode? = null,
    /** Stream text as it is written, not only whole messages. */
    val includePartialMessages: Boolean = true,
    /** More folders the tools may read and write. */
    val addDirs: List<File> = emptyList(),
    /** Tool rules the session may never use, e.g. `Bash(git push:*)`; nothing can approve them. */
    val disallowedTools: List<String> = emptyList(),
    /** Asked about every Bash command before it runs, through a PreToolUse hook the host answers. */
    val commandGuard: CommandGuard? = null,
    /** Any other CLI flags, appended last. */
    val extraArgs: List<String> = emptyList(),
    /** Variables added to the process's environment, which every command it runs inherits. */
    val environment: Map<String, String> = emptyMap(),
    /** Folders put first on the process's PATH, after [environment] is applied. */
    val pathFirst: List<File> = emptyList(),
    /** Run the `claude` installed in this container instead; [cwd] and [addDirs] are its paths. */
    val container: ContainerExec? = null,
    /** Tools the host runs itself, over the session's own pipe ([HostToolServer]). */
    val sdkMcpServers: List<HostToolServer> = emptyList(),
    /** Only these MCP servers: none from the user's own config. */
    val strictMcpConfig: Boolean = false,
    /** The built-in tools the session has; null for all of them, empty for none. */
    val tools: List<String>? = null,
    /** Tool rules that run without asking, e.g. `mcp__amethyst-settings__search_settings`. */
    val allowedTools: List<String> = emptyList(),
    /** Added to Claude Code's own system prompt: what this session is for. */
    val appendSystemPrompt: String? = null,
    /** False: nothing of the session is written to disk; it can't be resumed or listed. */
    val persistSession: Boolean = true,
)

/** Starts sessions; [ClaudeCodeLauncher] in the app, a scripted one in tests. */
fun interface ClaudeCodeStarter {
    suspend fun start(
        options: ClaudeCodeOptions,
        scope: CoroutineScope,
    ): ClaudeCodeConnection
}

/** Starts the user's installed `claude` in stream-json mode. */
class ClaudeCodeLauncher(
    private val executable: () -> File? = { ClaudeExecutable.find() },
    private val environment: Map<String, String> = System.getenv(),
) : ClaudeCodeStarter {
    /** The command line [start] runs, without the executable. Public for tests and logs. */
    fun arguments(options: ClaudeCodeOptions): List<String> =
        buildList {
            add("--print")
            add("--input-format")
            add("stream-json")
            add("--output-format")
            add("stream-json")
            add("--verbose")
            // Without this the CLI denies anything that would ask, instead of asking the host.
            add("--permission-prompt-tool")
            add("stdio")
            if (options.includePartialMessages) add("--include-partial-messages")
            options.resumeSessionId?.let {
                add("--resume")
                add(it)
                if (options.forkSession) add("--fork-session")
                options.resumeSessionAt?.let { at ->
                    add("--resume-session-at")
                    add(at)
                }
            }
            options.model?.let {
                add("--model")
                add(it)
            }
            options.permissionMode?.let {
                add("--permission-mode")
                add(it.wire)
            }
            options.addDirs.forEach {
                add("--add-dir")
                // A container's paths are taken as they are: this machine has no say in them.
                add(if (options.container != null) it.path else it.absolutePath)
            }
            if (options.disallowedTools.isNotEmpty()) {
                add("--disallowedTools")
                add(options.disallowedTools.joinToString(","))
            }
            options.tools?.let {
                add("--tools")
                add(it.joinToString(","))
            }
            if (options.allowedTools.isNotEmpty()) {
                add("--allowedTools")
                add(options.allowedTools.joinToString(","))
            }
            if (options.sdkMcpServers.isNotEmpty()) {
                add("--mcp-config")
                add(SdkMcpDispatcher.mcpConfig(options.sdkMcpServers))
            }
            if (options.strictMcpConfig) add("--strict-mcp-config")
            if (!options.persistSession) add("--no-session-persistence")
            options.appendSystemPrompt?.let {
                add("--append-system-prompt")
                add(it)
            }
            addAll(options.extraArgs)
        }

    /**
     * Starts a session and returns its connection, already initialized. Throws
     * [ClaudeCodeNotFoundException] when no `claude` executable is found, and [IOException] when
     * it can't be started.
     */
    override suspend fun start(
        options: ClaudeCodeOptions,
        scope: CoroutineScope,
    ): ClaudeCodeConnection {
        val process = options.container?.let { startIn(it, options) } ?: startHere(options)
        val connection = ClaudeCodeConnection(ProcessTransport(process), scope, options.sdkMcpServers, options.commandGuard)
        try {
            connection.initialize()
        } catch (e: Throwable) {
            // Cancelled or failed while it says hello: no one holds the connection to end it.
            connection.kill()
            throw e
        }
        return connection
    }

    private fun startHere(options: ClaudeCodeOptions): Process {
        val exe = executable() ?: throw ClaudeCodeNotFoundException()
        if (!options.cwd.isDirectory) throw IOException("Not a folder: ${options.cwd}")
        return ProcessBuilder(listOf(exe.absolutePath) + arguments(options))
            .directory(options.cwd)
            .apply {
                environment().clear()
                environment().putAll(processEnvironment(exe, options))
            }.start()
    }

    /** The image's own `claude`, in the container's [ClaudeCodeOptions.cwd], with only the options' variables. */
    private fun startIn(
        container: ContainerExec,
        options: ClaudeCodeOptions,
    ): Process = container.start(options.cwd.path, options.environment, containerCommand(options))

    /** The program and arguments run inside the container. Public for tests and logs. */
    fun containerCommand(options: ClaudeCodeOptions): List<String> = listOf(CONTAINER_EXECUTABLE) + arguments(options)

    /** What the process for [options] runs with: [childEnvironment], then the options' variables and PATH folders. */
    fun processEnvironment(
        exe: File,
        options: ClaudeCodeOptions,
    ): Map<String, String> = (childEnvironment(exe) + options.environment).toMutableMap().apply { putPathFirst(options.pathFirst) }

    /**
     * The parent's environment with the folders Claude Code and its tools usually live in added
     * to PATH: an app started from a desktop launcher (macOS Finder, a .desktop file) gets a
     * minimal PATH that misses Homebrew, npm and ~/.local/bin.
     */
    fun childEnvironment(exe: File): Map<String, String> {
        val env = environment.toMutableMap()
        val pathKey = env.keys.firstOrNull { it.equals("PATH", ignoreCase = true) } ?: "PATH"
        val current = env[pathKey].orEmpty().split(File.pathSeparator).filter { it.isNotBlank() }
        val extra = listOfNotNull(exe.parentFile?.absolutePath) + ClaudeExecutable.searchDirs(environment).map { it.absolutePath }
        env[pathKey] = (current + extra).distinct().joinToString(File.pathSeparator)
        return env
    }

    companion object {
        /** The agent inside a container: the image's, found on its PATH. */
        const val CONTAINER_EXECUTABLE = "claude"
    }
}

class ClaudeCodeNotFoundException : AgentNotInstalledException("The claude executable was not found")
