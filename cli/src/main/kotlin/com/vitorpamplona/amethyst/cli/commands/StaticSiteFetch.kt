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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.service.upload.BlossomClient
import com.vitorpamplona.amethyst.commons.service.upload.BlossomSaveException
import com.vitorpamplona.amethyst.commons.service.upload.PartialFiles
import com.vitorpamplona.amethyst.commons.service.upload.SiteBlobServers
import com.vitorpamplona.amethyst.commons.service.upload.SiteFileResult
import com.vitorpamplona.quartz.nip5aStaticWebsites.tags.PathTag
import com.vitorpamplona.quartz.utils.Log
import okio.Path.Companion.toOkioPath
import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * Shared Blossom resolve-and-emit used by both `amy nsite` (NIP-5A) and
 * `amy napplet` (NIP-5D): given a manifest's `path` tags and servers, download the
 * requested path's blob, verify its sha256 against the pin, and print the result.
 * Resolution and verification live in commons ([SiteBlobServers]), which streams the blob
 * to a file; this is thin glue around it.
 */
internal object StaticSiteFetch {
    /**
     * Resolves [requestPath] against the manifest's [paths]/[servers], emitting the
     * verified bytes (inlined for small text, or written to [outFile]) merged with
     * the caller's [manifestFields] (kind, ids, requires, aggregate, …), or a
     * structured `no_servers` / `path_not_found` / `unresolvable` error.
     */
    suspend fun resolveAndEmit(
        requestPath: String,
        paths: List<PathTag>,
        servers: SiteBlobServers,
        manifestFields: Map<String, Any?>,
        outFile: String?,
        maxInlineBytes: Long,
        blossom: BlossomClient,
    ): Int {
        val directory = Files.createTempDirectory("amy-site").toFile()
        PartialFiles.shared.track(directory.toOkioPath())
        return try {
            emit(servers.resolveInto(blossom, requestPath, paths, File(directory, "blob").toOkioPath()), requestPath, paths, servers, manifestFields, outFile, maxInlineBytes)
        } catch (e: BlossomSaveException) {
            writeFailed(directory.path, e.cause ?: e)
        } finally {
            if (!directory.deleteRecursively()) Log.w(TAG) { "could not delete $directory" }
            PartialFiles.shared.forget(directory.toOkioPath())
        }
    }

    private fun emit(
        resolution: SiteFileResult,
        requestPath: String,
        paths: List<PathTag>,
        servers: SiteBlobServers,
        manifestFields: Map<String, Any?>,
        outFile: String?,
        maxInlineBytes: Long,
    ): Int =
        when (resolution) {
            is SiteFileResult.PathNotInManifest -> {
                Output.error(
                    "path_not_found",
                    "manifest declares no such path",
                    mapOf("path" to requestPath, "available_paths" to paths.map { it.path }),
                )
            }

            is SiteFileResult.Unresolvable -> {
                if (servers.known.isEmpty()) {
                    noServers()
                } else {
                    Output.error(
                        "unresolvable",
                        "no server returned a blob matching the manifest hash",
                        mapOf("path" to requestPath, "sha256" to resolution.hash, "servers" to servers.known),
                    )
                }
            }

            is SiteFileResult.Found -> {
                emitResolved(resolution, requestPath, manifestFields, outFile, maxInlineBytes)
            }
        }

    fun noServers(): Int = Output.error("no_servers", "neither the manifest nor its author's kind:10063 list names a Blossom server; pass --server URL")

    private fun emitResolved(
        resolved: SiteFileResult.Found,
        requestPath: String,
        manifestFields: Map<String, Any?>,
        outFile: String?,
        maxInlineBytes: Long,
    ): Int {
        val blob = resolved.file.toFile()
        val base =
            linkedMapOf<String, Any?>(
                "found" to true,
                "verified" to true,
                "request_path" to requestPath,
                "manifest_path" to resolved.path,
                "sha256" to resolved.hash,
                "content_type" to resolved.contentType,
                "size_bytes" to resolved.size,
                "server" to resolved.server,
            )
        base.putAll(manifestFields)

        if (outFile != null) {
            try {
                blob.inputStream().use { from -> File(outFile).outputStream().use { from.copyTo(it) } }
            } catch (e: IOException) {
                return writeFailed(outFile, e)
            }
            base["out"] = outFile
        } else if (isTextual(resolved.contentType) && resolved.size <= maxInlineBytes) {
            base["content"] = blob.readBytes().decodeToString()
        } else {
            base["note"] = "binary or large blob not inlined; pass --out FILE to save it"
        }

        Output.emit(base)
        return 0
    }

    private fun isTextual(contentType: String): Boolean =
        contentType.startsWith("text/") ||
            contentType.startsWith("application/json") ||
            contentType.startsWith("application/xml") ||
            contentType.startsWith("image/svg")

    private const val TAG = "StaticSiteFetch"
}
