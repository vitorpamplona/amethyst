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
package com.vitorpamplona.amethyst.commons.service.upload

import com.vitorpamplona.amethyst.commons.service.http.HttpBody
import com.vitorpamplona.crypto.sha2.sha256StreamWithCount
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip5aStaticWebsites.tags.PathTag
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.nio.file.Files

/**
 * Uploads a local directory (or single file) to Blossom servers and produces the NIP-5A
 * `path → sha256` tags a static-site / napplet manifest needs. Each file is content-addressed by its
 * own sha256 and mapped to an absolute web path (`/index.html`, `/assets/app.js`, …) so the same tree
 * resolves the same way the host serves it.
 *
 * Two steps, so a caller can look before anything leaves the machine: [plan] walks and hashes the
 * tree, [upload] sends it. The caller turns [Result.pathTags] into the actual NIP-5A/5D event (kind
 * 15128/35128 or 15129/35129), signs and broadcasts it. Lives next to [BlossomClient] in `jvmMain` so
 * the CLI and the desktop app share one upload path.
 */
class StaticSitePublisher(
    private val client: BlossomClient,
) {
    /** One file of the tree, hashed: what the manifest and the servers will call it. */
    class PlannedFile(
        val file: File,
        val path: String,
        val sha256: HexKey,
        val size: Long,
        val mimeType: String,
    )

    class Plan(
        val files: List<PlannedFile>,
    ) {
        /**
         * The files no one means to publish: `.env`, `.git/…`, anything with a dot segment, except
         * `/.well-known/`, which websites do serve.
         */
        val hidden: List<PlannedFile> get() = files.filter { isHidden(it.path) }
    }

    /** One uploaded file: its absolute web [path], content [sha256], byte [size], and Blossom [url]. */
    data class UploadedFile(
        val path: String,
        val sha256: String,
        val size: Long,
        val url: String?,
        /** The servers that hold it. */
        val servers: List<String> = emptyList(),
    )

    /** How [server] did over the whole tree: how many files it holds, and its last refusal. */
    class ServerResult(
        val server: String,
        val stored: Int,
        val failed: Int,
        val status: Int?,
        val error: String?,
    )

    data class Result(
        val uploaded: List<UploadedFile>,
        val servers: List<ServerResult> = emptyList(),
    ) {
        val pathTags: List<PathTag> get() = uploaded.map { PathTag(it.path, it.sha256) }

        /** The servers a manifest may name: the ones that hold something, the fullest first. */
        val holding: List<String> get() = servers.filter { it.stored > 0 }.sortedByDescending { it.stored }.map { it.server }
    }

    /** No server took [path]: the site would be published broken, so it isn't. */
    class FileRefusedException(
        val path: String,
        val deliveries: List<BlossomDelivery>,
    ) : RuntimeException("no server took $path: " + deliveries.joinToString("; ") { "${it.server}: ${it.error?.message}" })

    /**
     * Sends every file of [plan] to every server of [servers], [PARALLEL] files at a time. A file that no server takes stops the
     * run with a [FileRefusedException], so a manifest is never built with a hole in it.
     */
    suspend fun upload(
        plan: Plan,
        servers: List<String>,
        signer: NostrSigner,
    ): Result {
        val fanOut = BlossomFanOut { client }
        val tokens = BlossomUploadTokens(signer, servers, "Upload site files")
        // One blob may sit under several paths: it is sent once.
        val blobs = plan.files.distinctBy { it.sha256 }
        val deliveries = HashMap<HexKey, List<BlossomDelivery>>()
        for (group in blobs.chunked(BlossomAuth.MAX_HASHES_PER_TOKEN)) {
            val batch = tokens.batch(group.map { it.sha256 })
            val slots = Semaphore(PARALLEL)
            coroutineScope {
                deliveries +=
                    group
                        .map { planned ->
                            async {
                                slots.withPermit {
                                    val blob = BlossomBlob(planned.sha256, planned.size, planned.mimeType, HttpBody.file(planned.file, planned.mimeType))
                                    val answers = fanOut.upload(blob, servers, tokens, batch)
                                    if (answers.none { it.stored != null }) throw FileRefusedException(planned.path, answers)
                                    planned.sha256 to answers
                                }
                            }
                        }.awaitAll()
            }
        }
        val uploaded =
            plan.files.map { planned ->
                val stored = deliveries.getValue(planned.sha256).filter { it.stored != null }
                UploadedFile(planned.path, planned.sha256, planned.size, stored.first().stored?.url, stored.map { it.server })
            }
        val perServer =
            servers.map { server ->
                val answers = plan.files.map { planned -> deliveries.getValue(planned.sha256).first { it.server == server } }
                val refusal = answers.lastOrNull { it.stored == null }
                ServerResult(server, answers.count { it.stored != null }, answers.count { it.stored == null }, refusal?.status, refusal?.error?.message)
            }
        return Result(uploaded, perServer)
    }

    /** [plan] and [upload] to one [server]. Throws if [source] has no files or any upload fails. */
    suspend fun uploadTree(
        source: File,
        server: String,
        signer: NostrSigner,
    ): Result = upload(plan(source), listOf(server), signer)

    companion object {
        private const val PARALLEL = 4
        private const val WELL_KNOWN = ".well-known"
        private const val OCTET_STREAM = "application/octet-stream"

        /**
         * Every file under [source] (recursively; or [source] itself if it is a single file), hashed as
         * it is read, in path order. Throws if there is none.
         */
        fun plan(source: File): Plan {
            val root = source.canonicalFile
            val files =
                when {
                    root.isFile -> {
                        listOf(root)
                    }

                    root.isDirectory -> {
                        root
                            .walkTopDown()
                            // Never follow a link out of the published tree: a symlink
                            // to ~ would publish the home directory to a Blossom server.
                            .onEnter { !Files.isSymbolicLink(it.toPath()) }
                            .filter { it.isFile && !Files.isSymbolicLink(it.toPath()) && it.canonicalFile.startsWith(root) }
                            .sortedBy { it.invariantPath() }
                            .toList()
                    }

                    else -> {
                        throw IllegalArgumentException("No such file or directory: ${root.path}")
                    }
                }
            require(files.isNotEmpty()) { "No files to upload under ${root.path}" }
            return Plan(
                files.map { file ->
                    val (hash, size) = file.inputStream().use { sha256StreamWithCount(it) }
                    PlannedFile(file, webPath(root, file), hash.toHexKey(), size, mimeTypeOf(file))
                },
            )
        }

        private fun mimeTypeOf(file: File) = runCatching { Files.probeContentType(file.toPath()) }.getOrNull() ?: OCTET_STREAM

        fun isHidden(webPath: String): Boolean {
            val segments = webPath.removePrefix("/").split('/')
            return segments.withIndex().any { (i, segment) -> segment.startsWith(".") && !(i == 0 && segment == WELL_KNOWN && segments.size > 1) }
        }

        /** The absolute web path a [file] is served under, relative to the published [root]. */
        fun webPath(
            root: File,
            file: File,
        ): String {
            if (root.isFile) return "/" + root.name
            val rel =
                root
                    .toPath()
                    .relativize(file.toPath())
                    .toString()
                    .replace(File.separatorChar, '/')
            return "/" + rel.removePrefix("/")
        }

        private fun File.invariantPath() = path.replace(File.separatorChar, '/')
    }
}
