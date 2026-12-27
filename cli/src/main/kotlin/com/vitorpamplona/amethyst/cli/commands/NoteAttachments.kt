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
import com.vitorpamplona.amethyst.commons.service.upload.FileUploader
import com.vitorpamplona.amethyst.commons.service.upload.MediaMetadataReader
import com.vitorpamplona.amethyst.commons.service.upload.MetadataStripping
import com.vitorpamplona.amethyst.commons.service.upload.StrippingFailedException
import com.vitorpamplona.amethyst.commons.service.upload.UploadResult
import com.vitorpamplona.amethyst.commons.service.uploads.UploadFailedException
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
        val servers = if (server != null) listOf(server) else ctx.accountBlossomServers()
        val first = servers.firstOrNull() ?: throw CliFailure("no_servers", "no Blossom server to upload to: pass --server URL or add one with `amy blossom servers add`")
        val uploader = FileUploader({ ctx.blossom })
        val results =
            files.mapIndexed { index, file ->
                val alt = alts.getOrNull(index)?.ifBlank { null }

                suspend fun send(ready: File) = uploader.upload(ready, alt ?: file.name, first, signer, stripExif = false, fallbackServerBaseUrls = servers.drop(1))

                try {
                    val mime = MediaMetadataReader.guessMimeType(file)
                    val sent = if (keepMetadata) send(file) else MetadataStripping.withStripped(file, mime) { send(it) }
                    imetaOf(sent, alt)
                } catch (e: StrippingFailedException) {
                    throw CliFailure("strip_failed", "${e.message}; nothing was posted. --keep-metadata uploads it as it is")
                } catch (e: UploadFailedException) {
                    throw CliFailure("upload_failed", "${file.name}: ${e.message}; nothing was posted")
                }
            }
        return Uploaded(results.map { it.url }, results)
    }

    private fun imetaOf(
        result: UploadResult,
        alt: String?,
    ): IMetaTag {
        val url = result.blossom.url ?: throw CliFailure("upload_failed", "${result.server} returned no URL; nothing was posted")
        val meta = result.metadata
        return IMetaTag(
            url,
            buildMap {
                put("m", listOf(meta.mimeType))
                put("x", listOf(meta.sha256))
                put("size", listOf(meta.size.toString()))
                if (meta.width != null && meta.height != null) put("dim", listOf("${meta.width}x${meta.height}"))
                meta.blurhash?.let { put("blurhash", listOf(it)) }
                meta.thumbhash?.let { put("thumbhash", listOf(it)) }
                alt?.let { put("alt", listOf(it)) }
            },
        )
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
