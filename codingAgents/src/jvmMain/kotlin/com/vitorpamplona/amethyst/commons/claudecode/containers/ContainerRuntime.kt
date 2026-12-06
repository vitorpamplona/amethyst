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

import com.vitorpamplona.agents.ContainerExec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.io.IOException
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import java.util.concurrent.TimeUnit

/** What a `docker` command printed and how it ended. */
class DockerResult(
    val code: Int,
    val output: String,
) {
    val ok get() = code == 0
}

/** Runs one `docker` command; [ProcessDockerRunner] in the app, a recording one in tests. */
fun interface DockerRunner {
    fun run(
        args: List<String>,
        input: String?,
        timeoutSeconds: Long,
        onLine: ((String) -> Unit)?,
    ): DockerResult
}

/** The container runtime's own answer to `docker info`, the parts the app shows and checks. */
data class RuntimeInfo(
    val serverVersion: String,
    /** "Docker Desktop", "OrbStack", "Ubuntu 24.04"… */
    val operatingSystem: String,
    /** The runtime's architecture as Docker names it: `aarch64`, `x86_64`. */
    val architecture: String,
    val cpus: Int,
    val memoryBytes: Long,
)

/** One container the runtime has, as `docker ps -a` lists it. */
data class ContainerSummary(
    val name: String,
    val image: String,
    /** `running`, `exited`, `created`, `paused`… */
    val state: String,
    val labels: Map<String, String>,
)

/** A folder of this computer mounted into a container. */
data class BindMount(
    val host: File,
    val container: String,
    val readOnly: Boolean = false,
)

/** A named volume mounted into a container. */
data class VolumeMount(
    val volume: String,
    val container: String,
    val readOnly: Boolean = false,
)

/** How to start a long-lived container ([ContainerRuntime.create]). */
data class ContainerSpec(
    val name: String,
    val image: String,
    val labels: Map<String, String> = emptyMap(),
    val binds: List<BindMount> = emptyList(),
    val volumes: List<VolumeMount> = emptyList(),
    /** Set on the container itself; values a command line may show (no secrets). */
    val environment: Map<String, String> = emptyMap(),
    val network: String? = null,
    val cpus: Double? = null,
    val memoryBytes: Long? = null,
    /** `linux/arm64`, `linux/amd64`; null for the runtime's own. */
    val platform: String? = null,
    val workDir: String? = null,
    /** `name:address` entries for the container's hosts file, e.g. `host.docker.internal:host-gateway`. */
    val extraHosts: List<String> = emptyList(),
    val command: List<String> = listOf("sleep", "infinity"),
)

/**
 * The container runtime the user installed, through its `docker` command: Docker Desktop,
 * OrbStack, Colima, Rancher Desktop, or Podman's docker alias. Every call is one blocking command.
 */
class ContainerRuntime(
    /** The `docker` client to run. */
    val docker: String,
    /** The client's environment: this computer's, with the client's own folder on the PATH. */
    val clientEnvironment: Map<String, String>,
    private val runner: DockerRunner = ProcessDockerRunner(docker, clientEnvironment),
) {
    /** The daemon's facts, or null when it isn't answering (not started, starting, or gone). */
    fun info(): RuntimeInfo? {
        val result = runner.run(listOf("info", "--format", "{{json .}}"), null, 20, null)
        if (!result.ok) return null
        val json =
            parseObject(
                result.output
                    .trim()
                    .lineSequence()
                    .lastOrNull { it.startsWith("{") },
            ) ?: return null
        val version = json.text("ServerVersion") ?: return null
        return RuntimeInfo(
            serverVersion = version,
            operatingSystem = json.text("OperatingSystem").orEmpty(),
            architecture = json.text("Architecture").orEmpty(),
            cpus = json.long("NCPU")?.toInt() ?: 0,
            memoryBytes = json.long("MemTotal") ?: 0,
        )
    }

    fun imageExists(tag: String) = runner.run(listOf("image", "inspect", "--format", "{{.Id}}", tag), null, 20, null).ok

    /** The id of image [tag], or null when there is none. */
    fun imageId(tag: String): String? =
        runner
            .run(listOf("image", "inspect", "--format", "{{.Id}}", tag), null, 20, null)
            .takeIf { it.ok }
            ?.output
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    /** Builds the image in [context] as [tag]; each line of the build's output goes to [onLine]. */
    fun build(
        context: File,
        tag: String,
        platform: String? = null,
        labels: Map<String, String> = emptyMap(),
        onLine: ((String) -> Unit)? = null,
        noCache: Boolean = false,
    ): DockerResult =
        runner.run(
            buildList {
                add("build")
                add("--progress=plain")
                if (noCache) add("--no-cache")
                platform?.let {
                    add("--platform")
                    add(it)
                }
                labels.forEach { (k, v) ->
                    add("--label")
                    add("$k=$v")
                }
                add("-t")
                add(tag)
                add(context.absolutePath)
            },
            null,
            BUILD_TIMEOUT_SECONDS,
            onLine,
        )

    /** Creates and starts the container [spec] describes, with an init that reaps what ends. */
    fun create(spec: ContainerSpec): DockerResult = runner.run(runArguments(spec), null, 120, null)

    /** The `docker run` arguments for [spec]. Public for tests. */
    fun runArguments(spec: ContainerSpec): List<String> =
        buildList {
            add("run")
            add("-d")
            add("--init")
            add("--name")
            add(spec.name)
            spec.labels.forEach { (k, v) ->
                add("--label")
                add("$k=$v")
            }
            spec.binds.forEach {
                add("--mount")
                add("type=bind,source=${it.host.absolutePath},target=${it.container}" + if (it.readOnly) ",readonly" else "")
            }
            spec.volumes.forEach {
                add("--mount")
                add("type=volume,source=${it.volume},target=${it.container}" + if (it.readOnly) ",readonly" else "")
            }
            spec.environment.forEach { (k, v) ->
                add("-e")
                add("$k=$v")
            }
            spec.network?.let {
                add("--network")
                add(it)
            }
            spec.cpus?.let {
                add("--cpus")
                add(it.toString())
            }
            spec.memoryBytes?.let {
                add("--memory")
                add("${it}b")
            }
            spec.platform?.let {
                add("--platform")
                add(it)
            }
            spec.workDir?.let {
                add("-w")
                add(it)
            }
            spec.extraHosts.forEach {
                add("--add-host")
                add(it)
            }
            add(spec.image)
            addAll(spec.command)
        }

    fun start(name: String) = runner.run(listOf("start", name), null, 60, null)

    fun stop(name: String) = runner.run(listOf("stop", "-t", "5", name), null, 60, null)

    fun remove(name: String) = runner.run(listOf("rm", "-f", name), null, 60, null)

    /** `running`, `exited`…, or null when there is no such container. */
    fun state(name: String): String? =
        runner
            .run(listOf("inspect", "--format", "{{.State.Status}}", name), null, 20, null)
            .takeIf { it.ok }
            ?.output
            ?.trim()

    /** The containers carrying [label] (`key` or `key=value`), running or not. */
    fun list(label: String): List<ContainerSummary> {
        val result = runner.run(listOf("ps", "-a", "--filter", "label=$label", "--format", "{{json .}}"), null, 20, null)
        if (!result.ok) return emptyList()
        return result.output
            .lineSequence()
            .mapNotNull { line ->
                val json = parseObject(line.trim()) ?: return@mapNotNull null
                ContainerSummary(
                    name = json.text("Names") ?: return@mapNotNull null,
                    image = json.text("Image").orEmpty(),
                    state = json.text("State").orEmpty(),
                    labels = parseLabels(json.text("Labels").orEmpty()),
                )
            }.toList()
    }

    /** Joins container [name] to [network] while it runs, as [alias] there when given. */
    fun connect(
        network: String,
        name: String,
        alias: String? = null,
    ) = runner.run(listOf("network", "connect") + (alias?.let { listOf("--alias", it) } ?: emptyList()) + listOf(network, name), null, 30, null)

    fun disconnect(
        network: String,
        name: String,
    ) = runner.run(listOf("network", "disconnect", network, name), null, 30, null)

    /** The networks container [name] is on. */
    fun networksOf(name: String): Set<String> =
        runner
            .run(listOf("inspect", "--format", "{{range \$k, \$v := .NetworkSettings.Networks}}{{\$k}}\n{{end}}", name), null, 20, null)
            .takeIf { it.ok }
            ?.output
            ?.lines()
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            .orEmpty()

    /** When image [tag] was made, in milliseconds; null when there is no such image. */
    fun imageCreatedAt(tag: String): Long? =
        runner
            .run(listOf("image", "inspect", "--format", "{{.Created}}", tag), null, 20, null)
            .takeIf { it.ok }
            ?.output
            ?.trim()
            ?.let {
                try {
                    OffsetDateTime
                        .parse(it)
                        .toInstant()
                        .toEpochMilli()
                } catch (_: DateTimeParseException) {
                    null
                }
            }

    fun createVolume(
        name: String,
        labels: Map<String, String> = emptyMap(),
    ) = runner.run(listOf("volume", "create") + labels.flatMap { listOf("--label", "${it.key}=${it.value}") } + name, null, 30, null)

    /** The volumes carrying [label], by name. */
    fun volumes(label: String): List<String> =
        runner
            .run(listOf("volume", "ls", "--filter", "label=$label", "--format", "{{.Name}}"), null, 20, null)
            .takeIf { it.ok }
            ?.output
            ?.lines()
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()

    fun removeVolume(name: String) = runner.run(listOf("volume", "rm", "-f", name), null, 60, null)

    /** Creates network [name] when it isn't there; [internal] networks have no route out. */
    fun ensureNetwork(
        name: String,
        internal: Boolean,
    ): DockerResult {
        if (runner.run(listOf("network", "inspect", name), null, 20, null).ok) return DockerResult(0, "")
        return runner.run(listOf("network", "create") + (if (internal) listOf("--internal") else emptyList()) + name, null, 30, null)
    }

    /**
     * Runs [command] in the container and waits for it: for the app's own short commands (git,
     * reading a file), not for agents ([execTarget]). [input] goes to its standard input.
     */
    fun exec(
        name: String,
        command: List<String>,
        workDir: String? = null,
        user: String? = null,
        input: String? = null,
        timeoutSeconds: Long = 60,
        onLine: ((String) -> Unit)? = null,
    ): DockerResult =
        runner.run(
            buildList {
                add("exec")
                if (input != null) add("-i")
                user?.let {
                    add("-u")
                    add(it)
                }
                workDir?.let {
                    add("-w")
                    add(it)
                }
                add(name)
                addAll(command)
            },
            input,
            timeoutSeconds,
            onLine,
        )

    /** Copies [path] out of the container into [destination] on this computer. */
    fun copyOut(
        name: String,
        path: String,
        destination: File,
    ) = runner.run(listOf("cp", "$name:$path", destination.absolutePath), null, 300, null)

    /** Saves the container's filesystem (not its volumes) as image [tag]. */
    fun commit(
        name: String,
        tag: String,
        labels: Map<String, String> = emptyMap(),
    ) = runner.run(listOf("commit") + labels.flatMap { listOf("--change", "LABEL ${it.key}=\"${it.value}\"") } + listOf(name, tag), null, 600, null)

    fun removeImage(tag: String) = runner.run(listOf("image", "rm", "-f", tag), null, 120, null)

    /** The images carrying [label], as `repository:tag`. */
    fun images(label: String): List<String> =
        runner
            .run(listOf("images", "--filter", "label=$label", "--format", "{{.Repository}}:{{.Tag}}"), null, 20, null)
            .takeIf { it.ok }
            ?.output
            ?.lines()
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() && !it.contains("<none>") }
            .orEmpty()

    /** How an agent is started in container [name]: `docker exec -i` with [environment]. */
    fun execTarget(
        name: String,
        environment: Map<String, String> = emptyMap(),
        user: String? = null,
    ) = ContainerExec(docker = docker, container = name, user = user, environment = environment, clientEnvironment = clientEnvironment)

    companion object {
        /** A first build downloads toolchains for a while; past this it is stuck. */
        const val BUILD_TIMEOUT_SECONDS = 3_600L

        private val json = Json { ignoreUnknownKeys = true }

        private fun parseObject(text: String?): JsonObject? =
            try {
                text?.let { json.parseToJsonElement(it) as? JsonObject }
            } catch (_: IllegalArgumentException) {
                null
            }

        private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

        private fun JsonObject.long(key: String) = (this[key] as? JsonPrimitive)?.longOrNull

        /** `docker ps`'s labels: `a=1,b=2`. */
        fun parseLabels(text: String): Map<String, String> =
            text
                .split(',')
                .mapNotNull { pair ->
                    val i = pair.indexOf('=')
                    if (i <= 0) null else pair.substring(0, i) to pair.substring(i + 1)
                }.toMap()

        /**
         * Where `docker` usually is when an app started from the desktop doesn't have it on its
         * PATH: Homebrew, Docker Desktop's own folder, OrbStack, Rancher Desktop.
         */
        fun searchDirs(environment: Map<String, String> = System.getenv()): List<File> {
            val home = environment["HOME"] ?: System.getProperty("user.home")
            return listOf(
                "/usr/local/bin",
                "/opt/homebrew/bin",
                "/usr/bin",
                "$home/.docker/bin",
                "/Applications/Docker.app/Contents/Resources/bin",
                "$home/.orbstack/bin",
                "$home/.rd/bin",
            ).map(::File)
        }

        /** The runtime's client on this computer: `docker`, else `podman`; null when neither is installed. */
        fun find(environment: Map<String, String> = System.getenv()): ContainerRuntime? {
            val pathDirs =
                environment["PATH"]
                    .orEmpty()
                    .split(File.pathSeparator)
                    .filter { it.isNotBlank() }
                    .map(::File)
            val dirs = (pathDirs + searchDirs(environment)).distinct()
            val exe =
                sequenceOf("docker", "podman").firstNotNullOfOrNull { name ->
                    dirs.map { File(it, name) }.firstOrNull { it.isFile && it.canExecute() }
                } ?: return null
            // The client's own folder first: its credential helpers live beside it.
            val env = environment.toMutableMap()
            val path = (listOfNotNull(exe.parentFile?.path) + pathDirs.map { it.path }).distinct()
            env["PATH"] = path.joinToString(File.pathSeparator)
            return ContainerRuntime(exe.absolutePath, env)
        }
    }
}

/** Runs `docker` as a process on this computer. */
class ProcessDockerRunner(
    private val docker: String,
    private val environment: Map<String, String>,
) : DockerRunner {
    override fun run(
        args: List<String>,
        input: String?,
        timeoutSeconds: Long,
        onLine: ((String) -> Unit)?,
    ): DockerResult {
        val process =
            try {
                ProcessBuilder(listOf(docker) + args)
                    .redirectErrorStream(true)
                    .apply {
                        environment().clear()
                        environment().putAll(this@ProcessDockerRunner.environment)
                    }.start()
            } catch (e: IOException) {
                return DockerResult(-1, e.message ?: "$docker could not run")
            }
        try {
            process.outputStream.use { stdin -> input?.let { stdin.write(it.toByteArray()) } }
        } catch (_: IOException) {
            // It ended without reading it all: the exit code says what happened.
        }
        val output = StringBuilder()
        val reader =
            Thread({
                try {
                    process.inputStream.bufferedReader().useLines { lines ->
                        lines.forEach { line ->
                            synchronized(output) {
                                output.appendLine(line)
                                if (output.length > OUTPUT_KEEP) output.delete(0, output.length - OUTPUT_KEEP)
                            }
                            onLine?.invoke(line)
                        }
                    }
                } catch (_: IOException) {
                    // Stopped: what it said so far is kept.
                }
            }, "docker-output").apply {
                isDaemon = true
                start()
            }
        if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
            process.descendants().forEach { it.destroyForcibly() }
            process.destroyForcibly()
            reader.join(1_000)
            return DockerResult(-1, "docker ${args.firstOrNull().orEmpty()} timed out after ${timeoutSeconds}s")
        }
        reader.join(5_000)
        return DockerResult(process.exitValue(), synchronized(output) { output.toString() })
    }

    companion object {
        /** Enough for any error and a build's tail; a build's full log goes to its onLine. */
        private const val OUTPUT_KEEP = 256_000
    }
}
