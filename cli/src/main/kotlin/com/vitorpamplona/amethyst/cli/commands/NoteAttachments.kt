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

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag
import java.io.File

/**
 * `--attach FILE[|FILE…] [--alt TEXT[|TEXT…]] [--server URL] [--keep-metadata]`: files uploaded to a
 * Blossom server as the composer uploads them, their metadata removed first, each link added to
 * the text and described by an `imeta`.
 */
class NoteAttachments private constructor(
    private val files: List<File>,
    private val alts: List<String>,
    private val server: String?,
    private val keepMetadata: Boolean,
) {
    class Uploaded(
        val urls: List<String>,
        val imetas: List<IMetaTag>,
    ) {
        /** [text] with the links under it, each on its own line, as the composer places them. */
        fun appendTo(text: String): String = (listOf(text) + urls).filter { it.isNotBlank() }.joinToString("\n")
    }

    fun isEmpty() = files.isEmpty()

    suspend fun upload(
        ctx: Context,
        signer: NostrSigner,
    ): Uploaded {
        if (files.isEmpty()) return NOTHING
        // An explicit --server is the only one asked, as the composer's picker is.
        val options = MediaUploads.Options(server, mirror = false, keepMetadata = keepMetadata, quality = null, mimeType = null, fallback = server == null)
        val results =
            files.mapIndexed { index, file ->
                val alt = alts.getOrNull(index)?.ifBlank { null }
                try {
                    MediaUploads.upload(ctx, file, options, alt ?: file.name, signer = signer).imeta(alt)
                } catch (e: CliFailure) {
                    throw CliFailure(e.code, "${e.message}; nothing was posted")
                }
            }
        return Uploaded(results.map { it.url }, results)
    }

    companion object {
        const val USAGE = "[--attach FILE|… [--alt TEXT|…] [--server URL] [--keep-metadata]]"

        val NOTHING = Uploaded(emptyList(), emptyList())

        fun parse(args: Args): NoteAttachments {
            val files =
                args
                    .flag("attach")
                    ?.split('|')
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?.map { File(it) }
                    .orEmpty()
            require("attach" !in args.booleans) { "--attach needs a file" }
            files.firstOrNull { !it.isFile }?.let { throw IllegalArgumentException("--attach: no such file: $it") }
            val alts =
                args
                    .flag("alt")
                    ?.split('|')
                    ?.map { it.trim() }
                    .orEmpty()
            val server = args.flag("server")
            val keepMetadata = args.bool("keep-metadata")
            require(files.isNotEmpty() || (alts.isEmpty() && server == null && !keepMetadata)) { "--alt, --server and --keep-metadata go with --attach" }
            require(alts.size <= files.size) { "more --alt texts than --attach files" }
            return NoteAttachments(files, alts, server, keepMetadata)
        }
    }
}
