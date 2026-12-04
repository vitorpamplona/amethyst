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
package com.vitorpamplona.agents

import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Runs an agent inside a running container instead of on this machine: `docker exec -i` carries
 * the agent's stdin and stdout, so everything above the transport works as it does on the host.
 *
 * Paths ([AgentStartOptions.cwd], added folders) are the container's. Nothing of this machine's
 * environment goes in: only [environment] and the options' own variables, passed by name
 * (`-e NAME`) with their values in the docker client's environment, so a token never shows on a
 * command line another process can list.
 */
data class ContainerExec(
    /** The `docker` (or compatible) client to run. */
    val docker: String,
    /** The container's name or id. */
    val container: String,
    /** The user the agent runs as, when not the image's default. */
    val user: String? = null,
    /** Variables every process started in this container gets, before the options' own. */
    val environment: Map<String, String> = emptyMap(),
    /** The docker client's own environment (`PATH`, `HOME`, `DOCKER_HOST`…), without the agent's variables. */
    val clientEnvironment: Map<String, String> = emptyMap(),
) {
    /**
     * The command that runs [program] in [workDir] inside the container with [variables], as
     * run [runId]: in a process session of its own whose id is written to [runFile], so
     * [cleanupCommand] can end whatever it left behind.
     */
    fun command(
        workDir: String,
        variables: Map<String, String>,
        program: List<String>,
        runId: String,
    ): List<String> =
        buildList {
            add(docker)
            add("exec")
            add("-i")
            user?.let {
                add("-u")
                add(it)
            }
            add("-w")
            add(workDir)
            (environment + variables).keys.forEach {
                add("-e")
                add(it)
            }
            add(container)
            // -w: wait, so the agent stays on this pipe (setsid forks when it can't lead a session).
            add("setsid")
            add("-w")
            add("sh")
            add("-c")
            add("echo $$ > ${runFile(runId)}; exec \"$@\"")
            add("sh")
            addAll(program)
        }

    /**
     * Ends every process of run [runId] still in the container. Needed because ending the docker
     * client only closes the agent's stdin: the agent stops, but what it started that doesn't read
     * stdin (a build, a dev server) would run on.
     */
    fun cleanupCommand(runId: String): List<String> {
        val file = runFile(runId)
        return listOf(docker, "exec", "-u", "0", container, "sh", "-c", "[ -f $file ] && pkill -KILL -s \"$(cat $file)\"; rm -f $file")
    }

    /** The docker client's environment for [command]: its own, plus the values `-e NAME` reads. */
    fun processEnvironment(variables: Map<String, String>): Map<String, String> = clientEnvironment + environment + variables

    /**
     * Starts [program] inside the container. When the returned process ends, killed or not, what
     * it left running in the container is ended too.
     */
    fun start(
        workDir: String,
        variables: Map<String, String>,
        program: List<String>,
    ): Process {
        val runId = UUID.randomUUID().toString()
        val process =
            ProcessBuilder(command(workDir, variables, program, runId))
                .apply {
                    environment().clear()
                    environment().putAll(processEnvironment(variables))
                }.start()
        process.onExit().thenRunAsync { cleanup(runId) }
        return process
    }

    private fun cleanup(runId: String) {
        try {
            val cleanup =
                ProcessBuilder(cleanupCommand(runId))
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .apply {
                        environment().clear()
                        environment().putAll(clientEnvironment)
                    }.start()
            if (!cleanup.waitFor(CLEANUP_SECONDS, TimeUnit.SECONDS)) cleanup.destroyForcibly()
        } catch (_: IOException) {
            // The container is gone, or the client is: nothing of the run is left to end.
        }
    }

    companion object {
        private const val CLEANUP_SECONDS = 30L

        /** Where run [runId] keeps its session id inside the container. */
        fun runFile(runId: String) = "/tmp/amethyst-run-$runId"
    }
}
