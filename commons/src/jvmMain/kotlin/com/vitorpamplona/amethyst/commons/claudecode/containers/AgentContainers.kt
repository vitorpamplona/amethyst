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
package com.vitorpamplona.amethyst.commons.claudecode.containers

import androidx.compose.runtime.Immutable
import com.vitorpamplona.agents.ContainerExec
import com.vitorpamplona.amethyst.commons.claudecode.AgentWorkspace
import com.vitorpamplona.amethyst.commons.claudecode.AgentWorkspaces
import com.vitorpamplona.amethyst.commons.claudecode.PushScope
import com.vitorpamplona.claudecode.session.ClaudeSessionStore
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.PosixFilePermissions
import java.security.SecureRandom
import java.time.Instant

/** The container a workstream runs in, as its record keeps it. */
@Immutable
@Serializable
data class WorkstreamContainer(
    /** The container's name, also its volume's. */
    val name: String,
    /** The image it was made from. */
    val image: String,
)

/**
 * The containers workstreams run in: one per workstream, made with it and removed with it. Its
 * volume holds the clones at the same path as the workstream's folder on this computer
 * ([ContainerFolders]), so the app's git and the agent's paths are the ones they are on the host.
 *
 * What the container sees of this computer:
 * - the mirrors, read-only, at their own path: clones are made from them as on the host;
 * - the workstream's own Claude Code history folder (`meta/<id>/claude-projects`, as its
 *   `/root/.claude/projects`), linked from `~/.claude/projects` so the session list shows it.
 * Nothing else: no home folder, no credentials but the agent's own token ([credentials]).
 */
class AgentContainers(
    /** `~/.amethyst/agents`. */
    private val agentsRoot: File,
    /** The runtime, found on first use; null when none is installed. */
    private val findRuntime: () -> ContainerRuntime? = { ContainerRuntime.find() },
    /** Where Claude Code keeps its history on this computer. */
    private val claudeConfigDir: File = ClaudeSessionStore.defaultConfigDir(),
    /** The agent's login inside containers. */
    val credentials: ContainerCredentials = ContainerCredentials(agentsRoot),
    /** The bare mirror of a repository URL, brought up to date: what a push is checked against. */
    private val mirrorOf: (String) -> File? = { null },
    /** GitHub for the agents, with the user's `gh` login; never inside the containers. */
    val github: GitHubProxy = GitHubProxy(token = GhLogin::token, login = GhLogin::login, mirrorOf = mirrorOf),
) {
    private val lock = Mutex()

    @Volatile
    private var cached: ContainerRuntime? = null

    /** The runtime, or null when none is installed. Doesn't check that it is running ([info] does). */
    fun runtime(): ContainerRuntime? = cached ?: findRuntime()?.also { cached = it }

    /** The runtime's facts while it answers; null when it isn't installed or isn't running. */
    fun info(): RuntimeInfo? = runtime()?.info()

    private fun metaDir(id: String) = File(agentsRoot, "meta/$id")

    /** The workstream's Claude Code history, on this computer. */
    fun projectsDir(id: String) = File(metaDir(id), "claude-projects")

    /**
     * Makes workstream [id]'s container, with its volume at [dir]'s path, and binds [dir] to it, so
     * the clones made next go into it. [onLine] gets the image build's output, the first time.
     */
    suspend fun create(
        id: String,
        dir: File,
        onLine: ((String) -> Unit)? = null,
    ): WorkstreamContainer =
        lock.withLock {
            withContext(Dispatchers.IO) {
                val runtime = runtime() ?: throw IOException("No container runtime is installed")
                val info = runtime.info() ?: throw IOException("The container runtime is not running")
                val image = AgentImage.ensure(runtime, AgentImage.Arch.native(info.architecture), onLine)
                val name = containerName(id)
                val projects = projectsDir(id)
                if (!projects.mkdirs() && !projects.isDirectory) throw IOException("Could not create $projects")
                val mirrors = File(agentsRoot, "mirrors")
                if (!mirrors.mkdirs() && !mirrors.isDirectory) throw IOException("Could not create $mirrors")
                val labels = mapOf(LABEL to id)
                runtime.createVolume(name, labels).let { if (!it.ok) throw IOException(it.output.trim()) }
                val spec =
                    ContainerSpec(
                        name = name,
                        image = image,
                        labels = labels,
                        binds =
                            listOf(
                                BindMount(mirrors.absoluteFile, mirrors.absolutePath, readOnly = true),
                                BindMount(projects.absoluteFile, "/root/.claude/projects"),
                            ),
                        volumes = listOf(VolumeMount(name, dir.absolutePath)),
                        environment = environment(id),
                        cpus = DEFAULT_CPUS.coerceAtMost(info.cpus.toDouble().coerceAtLeast(1.0)),
                        memoryBytes = DEFAULT_MEMORY.coerceAtMost(info.memoryBytes.takeIf { it > 0 } ?: DEFAULT_MEMORY),
                        workDir = dir.absolutePath,
                        // The app's proxies, on this computer: Docker Desktop and OrbStack name it already, Linux runtimes need it.
                        extraHosts = listOf("$PROXY_HOST:host-gateway"),
                    )
                val made = runtime.create(spec)
                if (!made.ok) {
                    runtime.removeVolume(name)
                    throw IOException(made.output.trim().ifEmpty { "The container did not start" })
                }
                gitIdentity()?.let { (user, email) ->
                    runtime.exec(name, listOf("git", "config", "--global", "user.name", user))
                    runtime.exec(name, listOf("git", "config", "--global", "user.email", email))
                }
                linkHistory(id)
                configureGit(runtime, name, id)
                ContainerFolders.bind(dir, runtime, name)
                WorkstreamContainer(name, image)
            }
        }

    /**
     * Binds [workspace]'s folder to its container, starts the container when it is stopped, and
     * points its git at this run of the GitHub proxy. Throws [IOException] when it can't.
     */
    suspend fun ensureRunning(workspace: AgentWorkspace) =
        withContext(Dispatchers.IO) {
            val container = workspace.container ?: return@withContext
            val runtime = runtime() ?: throw IOException("No container runtime is installed")
            ContainerFolders.bind(File(workspace.dir), runtime, container.name)
            when (runtime.state(container.name)) {
                "running" -> Unit
                null -> throw IOException("The workstream's container is gone")
                else -> runtime.start(container.name).let { if (!it.ok) throw IOException(it.output.trim()) }
            }
            grant(workspace)
            configureGit(runtime, container.name, workspace.id)
        }

    /**
     * Lets [workspace]'s container reach its repositories on GitHub through the proxy, and push to
     * the branches the workstream made, under the push guard's rules.
     */
    fun grant(workspace: AgentWorkspace) {
        val repos =
            workspace.repos
                .map { it.url }
                .filter { isGitHub(it) }
                .map { AgentWorkspaces.ownerAndName(it).lowercase() }
                .toSet()
        val protected = linkedSetOf("main", "master") + workspace.repos.map { it.baseBranch }
        val scope =
            PushScope(
                urls = workspace.repos.map { it.url }.toSet(),
                ownBranches =
                    workspace.repos
                        .map { it.branch }
                        .filter { it !in protected }
                        .toSet(),
                protectedBranches = protected,
            )
        github.grant(secret(workspace.id), GitHubProxy.Grant(workspace.id, repos, scope) { push -> recordPush(workspace.id, push) })
    }

    /** Points git in [container] at the GitHub proxy for [id]: every github.com URL, https or ssh, goes there. */
    private fun configureGit(
        runtime: ContainerRuntime,
        container: String,
        id: String,
    ) {
        val base = "http://$PROXY_HOST:${github.port()}/${secret(id)}/github.com/"
        val config =
            buildString {
                appendLine("# Written by Amethyst at each start: GitHub through the app's proxy, which holds the credential.")
                appendLine("[url \"$base\"]")
                GITHUB_URLS.forEach { appendLine("\tinsteadOf = $it") }
            }
        val result =
            runtime.exec(
                container,
                listOf("sh", "-c", "cat > $PROXY_GITCONFIG && git config --system --replace-all include.path $PROXY_GITCONFIG"),
                user = "0",
                input = config,
            )
        if (!result.ok) Log.w(TAG) { "Could not point $container's git at the proxy: ${result.output}" }
    }

    /** Workstream [id]'s proxy secret, made on first use; kept on this computer only. */
    private fun secret(id: String): String {
        val file = File(metaDir(id), "proxy-secret")
        if (file.isFile) {
            file
                .readText()
                .trim()
                .takeIf { it.length >= 32 }
                ?.let { return it }
        }
        val bytes = ByteArray(24).also { SecureRandom().nextBytes(it) }
        val secret = bytes.joinToString("") { "%02x".format(it) }
        if (!metaDir(id).mkdirs() && !metaDir(id).isDirectory) throw IOException("Could not create ${metaDir(id)}")
        file.writeText(secret)
        try {
            Files.setPosixFilePermissions(file.toPath(), PosixFilePermissions.fromString("rw-------"))
        } catch (_: UnsupportedOperationException) {
        }
        return secret
    }

    /** The pushes the proxy saw for [id], newest last: what the Pull requests screen shows. */
    fun pushes(id: String): List<String> = File(metaDir(id), "pushes.log").takeIf { it.isFile }?.readLines().orEmpty()

    private fun recordPush(
        id: String,
        push: ProxiedPush,
    ) {
        val line =
            buildString {
                append(Instant.ofEpochMilli(push.at))
                append(' ')
                append(push.repo)
                push.updates.forEach { u ->
                    append(' ')
                    append(u.ref.removePrefix("refs/heads/"))
                    append(push.refusals[u.ref]?.let { " (refused: $it)" } ?: if (push.refusals.isEmpty()) " (pushed)" else " (not pushed)")
                }
            }
        try {
            File(metaDir(id), "pushes.log").appendText(line + "\n")
        } catch (e: IOException) {
            Log.w(TAG, "Could not record a push of $id", e)
        }
    }

    /** Binds the folders of workstreams that live in containers, without starting them: the app's git starts them on demand. */
    fun bind(
        dir: File,
        container: WorkstreamContainer,
    ) {
        runtime()?.let { ContainerFolders.bind(dir, it, container.name) }
    }

    /** How a chat starts its agent in [container]: as root, with the agent's login. */
    fun execTarget(container: WorkstreamContainer): ContainerExec {
        val runtime = runtime() ?: throw IOException("No container runtime is installed")
        return runtime.execTarget(container.name, credentials.environment())
    }

    /** Removes the container and its volume, clones included. The history folder stays, like a host workstream's. */
    suspend fun remove(
        dir: File,
        container: WorkstreamContainer,
    ) = withContext(Dispatchers.IO) {
        ContainerFolders.unbind(dir)
        github.revoke(secret(dir.name))
        val runtime = runtime() ?: return@withContext
        runtime.remove(container.name)
        runtime.removeVolume(container.name)
    }

    /** The variables every process in workstream [id]'s container has, as on Claude Code on the web. */
    fun environment(id: String) =
        mapOf(
            "CLAUDE_CODE_REMOTE" to "true",
            "CLAUDE_CODE_REMOTE_SESSION_ID" to "amethyst_$id",
            "AMETHYST_WORKSTREAM" to id,
        )

    /** `~/.claude/projects/amethyst-container-<id>` → the workstream's history, so the session list reads it. */
    private fun linkHistory(id: String) {
        val projects = File(claudeConfigDir, "projects")
        if (!projects.mkdirs() && !projects.isDirectory) return
        val link = File(projects, "amethyst-container-$id").toPath()
        try {
            if (!Files.exists(link, LinkOption.NOFOLLOW_LINKS)) Files.createSymbolicLink(link, projectsDir(id).absoluteFile.toPath())
        } catch (e: IOException) {
            Log.w(TAG, "Could not link $id's history into $projects", e)
        } catch (e: UnsupportedOperationException) {
            Log.w(TAG, "This file system has no links: $id's history stays out of the list", e)
        }
    }

    /** The user's git name and email on this computer, for the agent's commits. */
    private fun gitIdentity(): Pair<String, String>? {
        fun read(key: String) =
            try {
                val p = ProcessBuilder("git", "config", "--global", key).redirectErrorStream(true).start()
                p.inputStream
                    .bufferedReader()
                    .readText()
                    .trim()
                    .takeIf { p.waitFor() == 0 && it.isNotEmpty() }
            } catch (_: IOException) {
                null
            }
        val name = read("user.name") ?: return null
        val email = read("user.email") ?: return null
        return name to email
    }

    companion object {
        private const val TAG = "AgentContainers"

        /** On every workstream container and volume: its workstream's id. */
        const val LABEL = "amethyst.workstream"

        /** How containers name this computer. */
        const val PROXY_HOST = "host.docker.internal"
        private const val PROXY_GITCONFIG = "/etc/amethyst-proxy.gitconfig"
        private val GITHUB_URLS = listOf("https://github.com/", "git@github.com:", "ssh://git@github.com/")

        fun isGitHub(url: String) = GITHUB_URLS.any { url.startsWith(it) } || url.startsWith("http://github.com/")

        private const val DEFAULT_CPUS = 4.0
        private const val DEFAULT_MEMORY = 16L shl 30

        fun containerName(id: String) = "amethyst-ws-$id"
    }
}

/**
 * The agent's login inside containers, which can't reach this computer's keychain: a long-lived
 * Claude Code token (`claude setup-token`) or an API key, from this app's environment or from a
 * file only the user can read. Codex's key the same way.
 */
class ContainerCredentials(
    agentsRoot: File,
    private val hostEnvironment: Map<String, String> = System.getenv(),
) {
    val file = File(agentsRoot, "container-credentials.env")

    /** `KEY=value` lines from [file], then the variables this app was started with. */
    fun environment(): Map<String, String> {
        val fromFile =
            if (file.isFile) {
                file
                    .readLines()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && !it.startsWith("#") && '=' in it }
                    .associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }
                    .filterKeys { it in KEYS }
            } else {
                emptyMap()
            }
        return fromFile + hostEnvironment.filterKeys { it in KEYS }
    }

    /** Whether the agent inside can log in at all. */
    fun hasClaudeLogin() = environment().keys.any { it == CLAUDE_TOKEN || it == ANTHROPIC_KEY }

    /** Saves the Claude Code token, readable only by the user. */
    fun saveClaudeToken(token: String) {
        val lines = (if (file.isFile) file.readLines() else emptyList()).filterNot { it.startsWith("$CLAUDE_TOKEN=") } + "$CLAUDE_TOKEN=${token.trim()}"
        file.parentFile?.mkdirs()
        file.writeText(lines.joinToString("\n", postfix = "\n"))
        try {
            Files.setPosixFilePermissions(file.toPath(), PosixFilePermissions.fromString("rw-------"))
        } catch (_: UnsupportedOperationException) {
            // Not a POSIX file system: the user's own folder is what keeps it.
        }
    }

    companion object {
        const val CLAUDE_TOKEN = "CLAUDE_CODE_OAUTH_TOKEN"
        const val ANTHROPIC_KEY = "ANTHROPIC_API_KEY"
        const val OPENAI_KEY = "OPENAI_API_KEY"
        val KEYS = setOf(CLAUDE_TOKEN, ANTHROPIC_KEY, OPENAI_KEY)
    }
}

/** What a chat needs to start its agent in its workstream's container. */
class ContainerLaunch(
    val exec: ContainerExec,
    /** The workstream's clones, the agent's folders besides its own. */
    val clones: List<File>,
    /** The container's variables, as on Claude Code on the web. */
    val environment: Map<String, String>,
)
