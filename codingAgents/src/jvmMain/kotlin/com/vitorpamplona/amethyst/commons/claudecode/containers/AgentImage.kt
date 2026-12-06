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

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest

/**
 * The base image container workstreams start from, built on this computer from the Dockerfile the
 * app ships ([FILES], under `agent-image/` in the resources). Its tag names the files' hash and
 * the architecture, so a new app version with a changed Dockerfile builds a new image, and an
 * unchanged one is reused.
 */
object AgentImage {
    /** The files of the build context, read from the app's resources. */
    val FILES = listOf("Dockerfile", "check-tools")

    const val REPOSITORY = "amethyst-agent"

    /** On every image the app builds, so the storage dialog can list and remove them. */
    const val LABEL = "amethyst.image"

    /** The architectures an environment can pick, as Docker's platforms name them. */
    enum class Arch(
        val platform: String,
        val tagSuffix: String,
    ) {
        ARM64("linux/arm64", "arm64"),
        AMD64("linux/amd64", "amd64"),
        ;

        companion object {
            /** This runtime's own, from `docker info`'s architecture (`aarch64`, `x86_64`). */
            fun native(runtimeArchitecture: String) = if (runtimeArchitecture in setOf("aarch64", "arm64")) ARM64 else AMD64
        }
    }

    private fun resource(name: String): ByteArray =
        AgentImage::class.java.getResourceAsStream("/agent-image/$name")?.use { it.readBytes() }
            ?: throw IOException("The app is missing agent-image/$name")

    /** The first 12 hex digits of the build context's SHA-256. */
    fun contentHash(files: Map<String, ByteArray> = FILES.associateWith(::resource)): String {
        val digest = MessageDigest.getInstance("SHA-256")
        files.toSortedMap().forEach { (name, bytes) ->
            digest.update(name.toByteArray())
            digest.update(0)
            digest.update(bytes)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }.take(12)
    }

    fun tag(
        arch: Arch,
        hash: String = contentHash(),
    ) = "$REPOSITORY:$hash-${arch.tagSuffix}"

    /**
     * The tag of the base image for [arch], building it first when the runtime doesn't have it.
     * Each line of a build's output goes to [onLine]. Throws [IOException] when the build fails.
     */
    fun ensure(
        runtime: ContainerRuntime,
        arch: Arch,
        onLine: ((String) -> Unit)? = null,
        /** Download everything again: new versions of the agents and toolchains. */
        noCache: Boolean = false,
    ): String {
        val files = FILES.associateWith(::resource)
        val tag = tag(arch, contentHash(files))
        if (runtime.imageExists(tag)) return tag
        val context = Files.createTempDirectory("amethyst-agent-image").toFile()
        try {
            files.forEach { (name, bytes) -> File(context, name).writeBytes(bytes) }
            val result = runtime.build(context, tag, arch.platform, mapOf(LABEL to "base"), onLine, noCache)
            if (!result.ok) throw IOException("The agent image did not build:\n${result.output.takeLast(4_000)}")
        } finally {
            context.deleteRecursively()
        }
        return tag
    }
}
