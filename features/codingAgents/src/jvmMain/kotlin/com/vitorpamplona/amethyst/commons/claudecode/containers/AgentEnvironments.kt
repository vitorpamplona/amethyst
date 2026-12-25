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
import com.vitorpamplona.quartz.utils.Log
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.util.UUID

/** How much of the network an environment's containers reach, as on Claude Code on the web. */
enum class NetworkLevel {
    /** Only the agents' own APIs and GitHub through the app's proxy. */
    NONE,

    /** The package registries (when allowed) and the environment's own domains. */
    LIMITED,

    /** Anywhere. */
    FULL,
}

/**
 * A saved configuration container workstreams start from, like Claude Code on the web's cloud
 * environments: network access, environment variables, a setup script run as root before the
 * agent starts, and the architecture of its image.
 */
@Immutable
@Serializable
data class AgentEnvironment(
    val id: String,
    val name: String,
    val network: NetworkLevel = NetworkLevel.LIMITED,
    /** Under [NetworkLevel.LIMITED]: the package registries and toolchain hosts ([PackageManagers]). */
    val packageManagers: Boolean = true,
    /** Under [NetworkLevel.LIMITED]: more hosts, one per entry; `*.example.com` matches subdomains. */
    val allowedDomains: List<String> = emptyList(),
    /** `KEY=value` lines, as a `.env` file: every process in the container has them, the setup script doesn't. */
    val variables: String = "",
    /** Bash, run as root after the clones and before the agent, once per workstream. */
    val setupScript: String = "",
    /** `linux/arm64` or `linux/amd64`; null for this computer's own. */
    val platform: String? = null,
    /** CPUs each container may use; null for the default (4, or fewer when the runtime has fewer). */
    val cpus: Double? = null,
    /** Memory each container may use, in GB; null for the default (16, or less when the runtime has less). */
    val memoryGb: Int? = null,
    val archived: Boolean = false,
) {
    /** The variables as a map: blank lines and `#` comments skipped, `export` and quotes taken off. */
    fun variableMap(): Map<String, String> =
        variables
            .lines()
            .map { it.trim().removePrefix("export ").trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && '=' in it }
            .associate { line ->
                val key = line.substringBefore('=').trim()
                var value = line.substringAfter('=').trim()
                if (value.length >= 2 && ((value.first() == '"' && value.last() == '"') || (value.first() == '\'' && value.last() == '\''))) value = value.substring(1, value.length - 1)
                key to value
            }.filterKeys { it.matches(VARIABLE_NAME) }

    /** Whether a container of this environment may reach [host]. */
    fun allows(host: String): Boolean {
        val h = host.lowercase().trimEnd('.')
        return when (network) {
            NetworkLevel.FULL -> {
                true
            }

            NetworkLevel.NONE -> {
                PackageManagers.AGENTS.any { matches(it, h) }
            }

            NetworkLevel.LIMITED -> {
                PackageManagers.AGENTS.any { matches(it, h) } ||
                    (packageManagers && PackageManagers.hosts.any { matches(it, h) }) ||
                    allowedDomains.any { matches(it.trim().lowercase(), h) }
            }
        }
    }

    companion object {
        const val DEFAULT_ID = "default"
        private val VARIABLE_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")

        fun matches(
            pattern: String,
            host: String,
        ): Boolean =
            when {
                pattern.isEmpty() -> false
                pattern == "*" -> true
                pattern.startsWith("*.") -> host.endsWith(pattern.substring(1)) || host == pattern.substring(2)
                else -> host == pattern
            }
    }
}

/** The hosts "Allow package managers" opens, read from the app's resources. */
object PackageManagers {
    /** The agents' own APIs: reachable at every level, as on the web. */
    val AGENTS = listOf("api.anthropic.com", "*.anthropic.com", "claude.ai", "*.claude.ai", "api.openai.com", "*.openai.com", "chatgpt.com")

    val hosts: List<String> by lazy {
        PackageManagers::class.java
            .getResourceAsStream("/agent-network/package-managers.txt")
            ?.bufferedReader()
            ?.readLines()
            .orEmpty()
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
    }
}

/** The environments, kept in `~/.amethyst/agents/environments.json`. A **Default** one is made on first use. */
class AgentEnvironments(
    agentsRoot: File,
) {
    private val file = File(agentsRoot, "environments.json")
    private val json =
        Json {
            ignoreUnknownKeys = true
            prettyPrint = true
            encodeDefaults = true
        }

    @Synchronized
    fun list(): List<AgentEnvironment> {
        val saved =
            try {
                if (file.isFile) json.decodeFromString<List<AgentEnvironment>>(file.readText()) else emptyList()
            } catch (e: Exception) {
                Log.w(TAG, "Could not read $file", e)
                emptyList()
            }
        if (saved.any { it.id == AgentEnvironment.DEFAULT_ID }) return saved
        return listOf(AgentEnvironment(AgentEnvironment.DEFAULT_ID, "Default")) + saved
    }

    fun get(id: String?): AgentEnvironment = list().firstOrNull { it.id == id } ?: list().first { it.id == AgentEnvironment.DEFAULT_ID }

    /** Saves [environment], new or changed. A new one without an id gets one. */
    @Synchronized
    fun save(environment: AgentEnvironment): AgentEnvironment {
        val saved = if (environment.id.isBlank()) environment.copy(id = UUID.randomUUID().toString().take(8)) else environment
        val list = list().filter { it.id != saved.id } + saved
        file.parentFile?.let { if (!it.mkdirs() && !it.isDirectory) throw IOException("Could not create $it") }
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.encodeToString(list))
        if (!tmp.renameTo(file)) {
            file.writeText(tmp.readText())
            if (!tmp.delete()) Log.w(TAG) { "Could not remove $tmp" }
        }
        return saved
    }

    /** Puts [id] away: no new workstream starts in it; the running ones keep it. Default stays. */
    fun archive(id: String) {
        if (id == AgentEnvironment.DEFAULT_ID) return
        list().firstOrNull { it.id == id }?.let { save(it.copy(archived = true)) }
    }

    companion object {
        private const val TAG = "AgentEnvironments"
    }
}
