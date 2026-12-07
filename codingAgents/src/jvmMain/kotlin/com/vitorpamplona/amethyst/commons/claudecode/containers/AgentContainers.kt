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
import com.vitorpamplona.agents.start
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
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.concurrent.TimeUnit

/** The container a workstream runs in, as its record keeps it. */
@Immutable
@Serializable
data class WorkstreamContainer(
    /** The container's name, also its volume's. */
    val name: String,
    /** The image it was made from. */
    val image: String,
    /** The environment it started from ([AgentEnvironments]): its network level and variables apply as they are now. */
    val environment: String = AgentEnvironment.DEFAULT_ID,
    val setup: SetupState = SetupState.NONE,
    /** Where a successful setup is saved for the next workstreams of the same environment. */
    val setupImage: String? = null,
)

/** Where a workstream is with its environment's setup script. */
enum class SetupState {
    /** No script, or its saved result was the image. */
    NONE,

    /** Made, the script not run yet. */
    PENDING,
    DONE,
    FAILED,

    /** It failed and the user went on without it. */
    SKIPPED,
}

/** A setup script that ended badly; [log] is its output's end. */
class SetupFailedException(
    val log: String,
) : IOException("The environment's setup script failed")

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
    /** The CA the containers trust, which the egress proxy signs the GitHub API's names with. */
    val certificates: AgentCertificates = AgentCertificates(agentsRoot),
    /** The rest of the network, as each environment allows; `gh`'s calls with the user's token. */
    val egress: EgressProxy = EgressProxy(certificates = certificates, token = GhLogin::token, login = GhLogin::login),
    val environments: AgentEnvironments = AgentEnvironments(agentsRoot),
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

    /** The workstream's Codex home (threads, its login), on this computer; the host's session list reads it. */
    fun codexHomeOf(id: String): File = File(metaDir(id), "codex")

    private fun codexHome(id: String): File = codexHomeOf(id).also { if (!it.mkdirs() && !it.isDirectory) throw IOException("Could not create $it") }

    /** The memory a container of [env] may use. */
    fun memoryOf(env: AgentEnvironment): Long = env.memoryGb?.let { it.toLong() shl 30 } ?: DEFAULT_MEMORY

    /**
     * Whether one more container of [env] would let the running ones use more memory than the runtime
     * has: the number running, and the runtime's memory in GB, when it would; null when it fits.
     */
    fun memoryPressure(env: AgentEnvironment): Pair<Int, Int>? {
        val runtime = runtime() ?: return null
        val info = runtime.info() ?: return null
        val running = runtime.list(LABEL).count { it.state == "running" }
        val wanted = (running + 1) * memoryOf(env).coerceAtMost(info.memoryBytes)
        return if (wanted > info.memoryBytes) running to (info.memoryBytes shr 30).toInt() else null
    }

    /**
     * Makes workstream [id]'s container, with its volume at [dir]'s path, and binds [dir] to it, so
     * the clones made next go into it. [onLine] gets the image build's output, the first time.
     */
    suspend fun create(
        id: String,
        dir: File,
        environmentId: String? = null,
        onLine: ((String) -> Unit)? = null,
    ): WorkstreamContainer =
        lock.withLock {
            withContext(Dispatchers.IO) {
                val runtime = runtime() ?: throw IOException("No container runtime is installed")
                val info = runtime.info() ?: throw IOException("The container runtime is not running")
                val env = environments.get(environmentId)
                val arch = AgentImage.Arch.entries.firstOrNull { it.platform == env.platform } ?: AgentImage.Arch.native(info.architecture)
                val base = AgentImage.ensure(runtime, arch, onLine)
                ensureGateway(runtime, base)
                // A setup that ran before for this environment, unchanged and recent: its saved image, no script to run.
                val setupImage = setupImageTag(runtime, env, base)
                val cached = setupImage != null && (runtime.imageCreatedAt(setupImage)?.let { System.currentTimeMillis() - it < SETUP_CACHE_MS } == true)
                val image = if (cached) setupImage!! else base
                val setup =
                    when {
                        env.setupScript.isBlank() || cached -> SetupState.NONE
                        else -> SetupState.PENDING
                    }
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
                                BindMount(codexHome(id), "/root/.codex"),
                            ),
                        volumes = listOf(VolumeMount(name, dir.absolutePath)),
                        environment = environment(id),
                        network = NETWORK,
                        platform = arch.platform,
                        cpus = (env.cpus ?: DEFAULT_CPUS).coerceAtMost(info.cpus.toDouble().coerceAtLeast(1.0)),
                        memoryBytes = memoryOf(env).coerceAtMost(info.memoryBytes.takeIf { it > 0 } ?: DEFAULT_MEMORY),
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
                val container = WorkstreamContainer(name, image, env.id, setup, setupImage)
                grantNetwork(id, container)
                applyNetwork(runtime, name, env)
                configureGit(runtime, name, id)
                ContainerFolders.bind(dir, runtime, name) { appEnvironment(id, container.environment) }
                container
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
            ContainerFolders.bind(File(workspace.dir), runtime, container.name) { appEnvironment(workspace.id, container.environment) }
            when (runtime.state(container.name)) {
                "running" -> Unit
                null -> throw IOException("The workstream's container is gone")
                else -> runtime.start(container.name).let { if (!it.ok) throw IOException(it.output.trim()) }
            }
            ensureGateway(runtime, gatewayImage(runtime, container.image))
            applyNetwork(runtime, container.name, environments.get(container.environment))
            grant(workspace)
            grantNetwork(workspace.id, container)
            configureGit(runtime, container.name, workspace.id)
        }

    /**
     * Runs [workspace]'s environment script as root in its first clone, the way Claude Code on the
     * web does before the agent starts: the environment's network, none of its variables. Its
     * output goes to [onLine]. A run under [SETUP_CACHE_LIMIT_MS] is saved as the environment's
     * image, so the next workstream starts from it without running the script. Throws
     * [SetupFailedException] when the script fails.
     */
    suspend fun runSetup(
        workspace: AgentWorkspace,
        onLine: (String) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val container = workspace.container ?: return@withContext
        val runtime = runtime() ?: throw IOException("No container runtime is installed")
        val env = environments.get(container.environment)
        if (env.setupScript.isBlank()) return@withContext
        val folder = workspace.repos.firstOrNull()?.let { File(workspace.dir, it.name).path } ?: workspace.dir
        val log = StringBuilder()
        val started = System.currentTimeMillis()
        val proxy = proxyEnvironment(workspace.id)
        // Through ContainerExec: the proxy's credentials go by name, never on a command line, and
        // what the script leaves running ends with it.
        val process = runtime.execTarget(container.name, user = "0").start(folder, proxy, listOf("bash", "-e", "-c", "exec 2>&1; " + env.setupScript))
        process.outputStream.close()
        val reader =
            Thread({
                process.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        synchronized(log) {
                            log.appendLine(line)
                            if (log.length > SETUP_LOG_KEEP) log.delete(0, log.length - SETUP_LOG_KEEP)
                        }
                        onLine(line)
                    }
                }
            }, "setup-output").apply {
                isDaemon = true
                start()
            }
        val finished = process.waitFor(SETUP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (!finished) process.destroyForcibly()
        reader.join(5_000)
        File(metaDir(workspace.id), "setup.log").writeText(synchronized(log) { log.toString() })
        if (!finished || process.exitValue() != 0) throw SetupFailedException(synchronized(log) { log.toString() }.takeLast(SETUP_LOG_SHOWN))
        if (System.currentTimeMillis() - started < SETUP_CACHE_LIMIT_MS) {
            container.setupImage?.let { tag ->
                // The system as setup left it; the clones are in the volume, which a commit doesn't take.
                val saved = runtime.commit(container.name, tag, mapOf(AgentImage.LABEL to "environment", ENVIRONMENT_LABEL to env.id))
                if (!saved.ok) Log.w(TAG) { "Could not save ${env.name}'s setup: ${saved.output}" }
            }
        }
    }

    /** The end of [id]'s last setup output. */
    fun setupLog(id: String): String =
        File(metaDir(id), "setup.log")
            .takeIf { it.isFile }
            ?.readText()
            ?.takeLast(SETUP_LOG_SHOWN)
            .orEmpty()

    /** The variables a chat's agent starts with: the container's, the environment's, and the way out through the proxy. */
    fun execEnvironment(workspace: AgentWorkspace): Map<String, String> {
        val env = environments.get(workspace.container?.environment)
        return environment(workspace.id) + env.variableMap() + proxyEnvironment(workspace.id)
    }

    /** What the app's own processes in the container get (the build gate, hooks): the way out and the environment's variables. */
    private fun appEnvironment(
        id: String,
        environmentId: String,
    ): Map<String, String> = environments.get(environmentId).variableMap() + proxyEnvironment(id)

    /**
     * The image to make the gateway from: [preferred] when the runtime still has it (a saved setup
     * can be cleared), else any base image of the app's, else the base image built now.
     */
    private fun gatewayImage(
        runtime: ContainerRuntime,
        preferred: String,
    ): String {
        if (runtime.imageExists(preferred)) return preferred
        runtime.images("${AgentImage.LABEL}=base").firstOrNull()?.let { return it }
        val arch = runtime.info()?.let { AgentImage.Arch.native(it.architecture) } ?: AgentImage.Arch.ARM64
        return AgentImage.ensure(runtime, arch)
    }

    /** `HTTPS_PROXY` and friends: the egress proxy through the gateway, with the workstream's credentials. */
    private fun proxyEnvironment(id: String): Map<String, String> {
        val url = "http://$id:${secret(id)}@$GATEWAY:$GATEWAY_EGRESS_PORT"
        val noProxy = "localhost,127.0.0.1,::1,$GATEWAY"
        return mapOf(
            "HTTP_PROXY" to url,
            "HTTPS_PROXY" to url,
            "http_proxy" to url,
            "https_proxy" to url,
            "NO_PROXY" to noProxy,
            "no_proxy" to noProxy,
            // gh is logged in by the proxy, which adds the user's token: a placeholder, as on the web.
            "GH_TOKEN" to "proxy-injected",
            "GH_PROMPT_DISABLED" to "1",
            // Clients with their own CA bundles trust the app's CA too (the GitHub API is signed with it).
            "NODE_EXTRA_CA_CERTS" to CA_PATH,
            "REQUESTS_CA_BUNDLE" to SYSTEM_CA_BUNDLE,
            "SSL_CERT_FILE" to SYSTEM_CA_BUNDLE,
        )
    }

    private fun grantNetwork(
        id: String,
        container: WorkstreamContainer,
    ) {
        val secret = secret(id)
        egress.grant(secret, EgressProxy.Grant(id, { environments.get(container.environment) }, github = { github.grantOf(secret)?.repos }))
    }

    /** Full: the runtime's own network as well, as on the web. None and Limited: only the internal one, whose way out is the proxy. */
    private fun applyNetwork(
        runtime: ContainerRuntime,
        name: String,
        env: AgentEnvironment,
    ) {
        val on = runtime.networksOf(name)
        if (NETWORK !in on) runtime.connect(NETWORK, name)
        val direct = BRIDGE in on
        if (env.network == NetworkLevel.FULL && !direct) runtime.connect(BRIDGE, name)
        if (env.network != NetworkLevel.FULL && direct) runtime.disconnect(BRIDGE, name)
    }

    /**
     * The one container on both networks: it relays the internal network's two ports to the app's
     * proxies on this computer. Made again when the proxies' ports changed (a new app run).
     */
    @Synchronized
    private fun ensureGateway(
        runtime: ContainerRuntime,
        image: String,
    ) {
        runtime.ensureNetwork(NETWORK, internal = true).let { if (!it.ok) throw IOException(it.output.trim()) }
        val ports = "${egress.port()}-${github.port()}"
        val existing = runtime.list(GATEWAY_LABEL).firstOrNull { it.name == GATEWAY }
        if (existing != null && existing.labels[GATEWAY_LABEL] == ports) {
            if (existing.state != "running") runtime.start(GATEWAY)
            return
        }
        if (existing != null) runtime.remove(GATEWAY)
        val made =
            runtime.create(
                ContainerSpec(
                    name = GATEWAY,
                    image = image,
                    labels = mapOf(GATEWAY_LABEL to ports),
                    network = BRIDGE,
                    memoryBytes = 256L shl 20,
                    extraHosts = listOf("$PROXY_HOST:host-gateway"),
                    command =
                        listOf(
                            "python3",
                            "-c",
                            RELAY,
                            "$GATEWAY_EGRESS_PORT",
                            PROXY_HOST,
                            "${egress.port()}",
                            "$GATEWAY_GITHUB_PORT",
                            PROXY_HOST,
                            "${github.port()}",
                        ),
                ),
            )
        if (!made.ok) throw IOException("The network gateway did not start: ${made.output.trim()}")
        runtime.connect(NETWORK, GATEWAY).let { if (!it.ok) throw IOException(it.output.trim()) }
    }

    /** The tag a successful setup of [env] on [base] is saved as; null when it has no script. */
    private fun setupImageTag(
        runtime: ContainerRuntime,
        env: AgentEnvironment,
        base: String,
    ): String? {
        if (env.setupScript.isBlank()) return null
        val digest = MessageDigest.getInstance("SHA-256")
        listOf(runtime.imageId(base).orEmpty(), env.setupScript, env.network.name, env.packageManagers.toString(), env.allowedDomains.sorted().joinToString(",")).forEach {
            digest.update(it.toByteArray())
            digest.update(0)
        }
        val key = digest.digest().joinToString("") { "%02x".format(it) }.take(12)
        return "amethyst-env:${env.id.lowercase().replace(Regex("[^a-z0-9_.-]"), "-")}-$key"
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
        val base = "http://$GATEWAY:$GATEWAY_GITHUB_PORT/${secret(id)}/github.com/"
        val config =
            buildString {
                appendLine("# Written by Amethyst at each start: GitHub through the app's proxy, which holds the credential.")
                appendLine("[url \"$base\"]")
                GITHUB_URLS.forEach { appendLine("\tinsteadOf = $it") }
            }
        // The app's CA, trusted system-wide (and by the JDK, through ca-certificates-java): written again only when it changed.
        val ca =
            runtime.exec(
                container,
                listOf("sh", "-c", "cat > /tmp/amethyst-ca.pem && if ! cmp -s /tmp/amethyst-ca.pem $CA_PATH; then cp /tmp/amethyst-ca.pem $CA_PATH && update-ca-certificates >/dev/null 2>&1; fi; rm -f /tmp/amethyst-ca.pem"),
                user = "0",
                input = certificates.authorityPem,
                timeoutSeconds = 120,
            )
        if (!ca.ok) Log.w(TAG) { "Could not install the agents' CA in $container: ${ca.output}" }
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
        runtime()?.let { ContainerFolders.bind(dir, it, container.name) { appEnvironment(dir.name, container.environment) } }
    }

    /** The containers and volumes of workstreams that are gone (a crash, a folder removed by hand), by name. */
    fun leftovers(known: Set<String>): List<String> {
        val runtime = runtime() ?: return emptyList()
        val names = runtime.list(LABEL).map { it.name } + runtime.volumes(LABEL)
        return names.filter { it !in known }.distinct()
    }

    /** Removes what [leftovers] found: each name as a container and as a volume. */
    fun removeLeftovers(names: List<String>) {
        val runtime = runtime() ?: return
        names.forEach {
            runtime.remove(it)
            runtime.removeVolume(it)
        }
    }

    /** The saved setups ([runSetup]), as image tags. */
    fun setupImages(): List<String> = runtime()?.images("${AgentImage.LABEL}=environment").orEmpty()

    /** Removes the saved setups: the next workstream of each environment runs its script again. */
    fun clearSetupImages() {
        val runtime = runtime() ?: return
        setupImages().forEach { runtime.removeImage(it) }
    }

    /** Builds the base image again from scratch, for new CLI versions; [onLine] gets the build's output. */
    fun rebuildImage(onLine: (String) -> Unit): String {
        val runtime = runtime() ?: throw IOException("No container runtime is installed")
        val info = runtime.info() ?: throw IOException("The container runtime is not running")
        val arch = AgentImage.Arch.native(info.architecture)
        runtime.removeImage(AgentImage.tag(arch))
        return AgentImage.ensure(runtime, arch, onLine, noCache = true)
    }

    /** Stops [containers] and the gateway, and the proxies: the app is quitting. Their volumes and images stay. */
    fun stopAll(containers: List<WorkstreamContainer>) {
        val runtime = runtime()
        if (runtime != null) {
            (containers.map { it.name } + GATEWAY).forEach { name -> if (runtime.state(name) == "running") runtime.stop(name) }
        }
        github.stop()
        egress.stop()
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
        egress.revoke(secret(dir.name))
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

        /** The internal network workstream containers are on: no way out but the gateway. */
        const val NETWORK = "amethyst-agents"

        /** Where the app's CA is installed in containers. */
        const val CA_PATH = "/usr/local/share/ca-certificates/amethyst-agents-ca.crt"
        private const val SYSTEM_CA_BUNDLE = "/etc/ssl/certs/ca-certificates.crt"
        private const val BRIDGE = "bridge"
        const val GATEWAY = "amethyst-gateway"
        private const val GATEWAY_LABEL = "amethyst.gateway"
        const val GATEWAY_EGRESS_PORT = 3128
        const val GATEWAY_GITHUB_PORT = 3129
        const val ENVIRONMENT_LABEL = "amethyst.environment"

        private const val SETUP_TIMEOUT_SECONDS = 30 * 60L
        private const val SETUP_CACHE_LIMIT_MS = 5 * 60_000L
        private const val SETUP_CACHE_MS = 7 * 24 * 3_600_000L
        private const val SETUP_LOG_KEEP = 200_000
        private const val SETUP_LOG_SHOWN = 4_000

        /** The gateway's relay: each listening port to a host and port, both ways, a thread per direction. */
        private val RELAY =
            """
            import socket, sys, threading
            def pipe(a, b):
                try:
                    while True:
                        d = a.recv(65536)
                        if not d: break
                        b.sendall(d)
                except OSError: pass
                finally:
                    for s in (a, b):
                        try: s.shutdown(socket.SHUT_RDWR)
                        except OSError: pass
            def serve(port, host, target):
                s = socket.socket(); s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
                s.bind(("0.0.0.0", port)); s.listen(256)
                while True:
                    c, _ = s.accept()
                    try: u = socket.create_connection((host, target))
                    except OSError: c.close(); continue
                    threading.Thread(target=pipe, args=(c, u), daemon=True).start()
                    threading.Thread(target=pipe, args=(u, c), daemon=True).start()
            a = sys.argv[1:]
            for i in range(0, len(a), 3):
                threading.Thread(target=serve, args=(int(a[i]), a[i + 1], int(a[i + 2])), daemon=True).start()
            threading.Event().wait()
            """.trimIndent()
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
