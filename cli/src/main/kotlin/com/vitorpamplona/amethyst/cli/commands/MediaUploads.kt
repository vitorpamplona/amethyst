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
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerName
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerType
import com.vitorpamplona.amethyst.commons.notices.UploadNotice
import com.vitorpamplona.amethyst.commons.service.http.HttpBody
import com.vitorpamplona.amethyst.commons.service.upload.CompressionQuality
import com.vitorpamplona.amethyst.commons.service.upload.FileHeader
import com.vitorpamplona.amethyst.commons.service.upload.MediaMetadata
import com.vitorpamplona.amethyst.commons.service.upload.MediaMetadataReader
import com.vitorpamplona.amethyst.commons.service.upload.MetadataOutcome
import com.vitorpamplona.amethyst.commons.service.upload.blossom.BlossomUploadMirror
import com.vitorpamplona.amethyst.commons.service.upload.file
import com.vitorpamplona.amethyst.commons.service.upload.previewHashes
import com.vitorpamplona.amethyst.commons.service.upload.video.FfmpegLocator
import com.vitorpamplona.amethyst.commons.service.upload.video.FfmpegProbe
import com.vitorpamplona.amethyst.commons.service.upload.withPreparedMediaFile
import com.vitorpamplona.amethyst.commons.service.uploads.ServerUploader
import com.vitorpamplona.amethyst.commons.service.uploads.UploadAccount
import com.vitorpamplona.amethyst.commons.service.uploads.UploadBlob
import com.vitorpamplona.amethyst.commons.service.uploads.UploadError
import com.vitorpamplona.amethyst.commons.service.uploads.UploadOrchestrator
import com.vitorpamplona.amethyst.commons.service.uploads.UploadingState
import com.vitorpamplona.crypto.sha2.sha256StreamWithCount
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag
import com.vitorpamplona.quartz.nip94FileMetadata.tags.DimensionTag
import com.vitorpamplona.quartz.nipB7Blossom.BlossomServerUrl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files

/**
 * The apps' media upload for every verb that sends a file (`blossom upload|media`, `media post`,
 * `voice`): the camera metadata of a photo removed unless `--keep-metadata`, optionally re-encoded,
 * then [ServerUploader]: the chosen server, the rest of the kind:10063 list as fallbacks, the
 * served file checked.
 */
internal object MediaUploads {
    /** The flags those verbs share. */
    class Options(
        val server: String?,
        val mirror: Boolean,
        val keepMetadata: Boolean,
        val quality: CompressionQuality?,
        val mimeType: String?,
        /** BUD-05 `/media`: the server may transcode. */
        val optimize: Boolean = false,
    )

    class Uploaded(
        val url: String,
        val header: FileHeader,
        /** The hash of the bytes sent. */
        val sentHash: String,
        /** The hash of the file on disk. */
        val fileHash: String,
        val mimeType: String,
        val server: String,
        val metadata: MetadataOutcome,
        val reencoded: Boolean,
        val notices: List<UploadNotice>,
        val mirrored: List<BlossomUploadMirror.MirrorOutcome>,
    ) {
        /** The NIP-92 description of the file, as a note that links to it carries it. */
        fun imeta(alt: String?): IMetaTag =
            IMetaTag(
                url,
                buildMap {
                    put("m", listOf(mimeType))
                    put("x", listOf(header.hash))
                    put("size", listOf(header.size.toString()))
                    header.dim?.let { put("dim", listOf(it.toString())) }
                    header.blurHash?.let { put("blurhash", listOf(it.blurhash)) }
                    header.thumbHash?.let { put("thumbhash", listOf(it.thumbhash)) }
                    alt?.let { put("alt", listOf(it)) }
                },
            )

        fun fields(alt: String?): Map<String, Any?> {
            val imeta = imeta(alt)
            return mapOf(
                "url" to url,
                "sha256" to header.hash,
                "original_sha256" to fileHash,
                "size_bytes" to header.size,
                "type" to mimeType,
                "server" to server,
                "metadata" to metadata.code,
                "reencoded" to reencoded,
                "dim" to header.dim?.toString(),
                "blurhash" to header.blurHash?.blurhash,
                "thumbhash" to header.thumbHash?.thumbhash,
                "alt" to alt,
                "imeta" to imeta.toTagArray().toList(),
                // `notes post --imeta` splits on spaces, so an alt text with one stays out of it.
                "imeta_flag" to (listOf(url) + imeta.properties.flatMap { (key, values) -> values.filter { ' ' !in it }.map { "$key=$it" } }).joinToString(" "),
                "notices" to
                    notices.map { notice ->
                        when (notice) {
                            is UploadNotice.UploadedToAnotherServer -> mapOf("uploaded_to_another_server" to notice.usedServer, "chosen" to notice.chosenServer, "reason" to notice.reason)
                            else -> mapOf("notice" to notice.toString())
                        }
                    },
                "mirrored" to mirrored.filter { it.error == null }.map { it.server },
                "mirror_failed" to mirrored.filter { it.error != null }.map { mapOf("server" to it.server, "error" to it.error) },
            )
        }
    }

    fun options(
        args: Args,
        optimize: Boolean = false,
    ): Options =
        Options(
            server = args.flag("server"),
            mirror = args.bool("mirror"),
            keepMetadata = args.bool("keep-metadata"),
            quality =
                args.flag("quality")?.let { raw ->
                    CompressionQuality.entries.firstOrNull { it.name.equals(raw.replace('-', '_'), ignoreCase = true) }
                        ?: throw IllegalArgumentException("--quality expects ${CompressionQuality.entries.joinToString("|") { it.name.lowercase() }}, got '$raw'")
                },
            mimeType = args.flag("mime-type"),
            optimize = optimize,
        )

    fun requireFile(path: String): File {
        val file = File(path)
        require(file.isFile) { "no such file: $path" }
        return file
    }

    fun mimeTypeOf(file: File): String {
        val known = MediaMetadataReader.guessMimeType(file)
        return if (known != UploadBlob.OCTET_STREAM) known else runCatching { Files.probeContentType(file.toPath()) }.getOrNull() ?: known
    }

    /** `--dim WxH`, or null. */
    fun dimension(args: Args): DimensionTag? =
        args.flag("dim")?.let { raw ->
            val sides = raw.lowercase().split('x').map { it.toIntOrNull() ?: 0 }
            require(sides.size == 2 && sides.all { it > 0 }) { "--dim expects WIDTHxHEIGHT, got '$raw'" }
            DimensionTag(sides[0], sides[1])
        }

    /** The size of [file] as it plays, when it is a video and ffprobe is installed. */
    suspend fun videoDimension(
        file: File,
        mimeType: String,
    ): DimensionTag? {
        if (!mimeType.startsWith("video/")) return null
        return FfmpegProbe(FfmpegLocator.default.ffprobe).probe(file)?.displaySize?.let { (width, height) -> DimensionTag(width, height) }
    }

    /**
     * Uploads [file] and returns what the server holds, with [label] naming it to the server.
     * [dimension] is what the caller knows of a video's size. Fails with [CliFailure].
     */
    suspend fun upload(
        ctx: Context,
        file: File,
        options: Options,
        label: String = file.name,
        dimension: DimensionTag? = null,
    ): Uploaded {
        val listed = ctx.accountBlossomServers()
        val chosen = options.server ?: listed.firstOrNull() ?: throw CliFailure("no_servers", "no --server given and no Blossom server in your kind:10063 list (see `amy blossom servers add`)")
        val account =
            object : UploadAccount {
                override val signer = ctx.signer
                override val offeredServers = listed.map { ServerName(it, it, ServerType.Blossom) }
                override val mirrorServers = listed
                override val optimizeMedia = options.optimize
                override val mirrorUploads = options.mirror
                override val mirrorScope: CoroutineScope? = null
            }
        val sourceType = options.mimeType ?: mimeTypeOf(file)
        val fileHash = withContext(Dispatchers.IO) { hashOf(file) }
        val stripExif = !options.keepMetadata

        return withPreparedMediaFile(file, stripExif, options.quality, readMetadata = { read(it, file, sourceType, dimension) }) { prepared, metadata ->
            val outcome = MetadataOutcome.of(file, prepared, stripExif)
            warn(outcome, file, sourceType)
            var mirrored: List<BlossomUploadMirror.MirrorOutcome> = emptyList()
            val state =
                ServerUploader(blossomFor = { ctx.blossom }).upload(
                    progress = UploadOrchestrator(),
                    blob = UploadBlob(HttpBody.file(prepared, metadata.mimeType), metadata.sha256, file.name, metadata.previewHashes()),
                    server = ServerName(chosen, chosen, ServerType.Blossom),
                    account = account,
                    alt = label,
                    onMirror = { mirrored = it },
                )
            when (state) {
                is UploadingState.Finished -> {
                    val result = state.result as UploadOrchestrator.OrchestratorResult.ServerResult
                    // After a fallback the file sits on another of the listed servers: name that one.
                    val used =
                        result.notices.filterIsInstance<UploadNotice.UploadedToAnotherServer>().firstOrNull()?.let { notice ->
                            listed.firstOrNull { BlossomServerUrl.domain(it) == notice.usedServer } ?: notice.usedServer
                        } ?: chosen
                    Uploaded(
                        url = result.url,
                        header = result.fileHeader,
                        sentHash = metadata.sha256,
                        fileHash = fileHash,
                        mimeType = result.fileHeader.mimeType ?: metadata.mimeType,
                        server = used,
                        metadata = outcome,
                        reencoded = options.quality != null && prepared != file && metadata.sha256 != fileHash,
                        notices = result.notices,
                        mirrored = mirrored,
                    )
                }

                is UploadingState.Error -> {
                    val code =
                        when (state.error) {
                            UploadError.BLOSSOM_PAYMENT_REQUIRED -> "payment_required"
                            UploadError.LOGIN_WITH_PRIVATE_KEY -> "read_only"
                            UploadError.SERVER_RETURNED_DIFFERENT_FILE -> "served_other_file"
                            else -> "upload_failed"
                        }
                    throw CliFailure(code, "upload of ${file.name} to $chosen failed (${state.error}): ${state.params.joinToString()}")
                }
            }
        }
    }

    /**
     * An image is decoded for its size and preview hashes. Anything else is only hashed, from the
     * disk: a video can be larger than the memory amy has.
     */
    private suspend fun read(
        prepared: File,
        source: File,
        sourceType: String,
        dimension: DimensionTag?,
    ): MediaMetadata =
        withContext(Dispatchers.IO) {
            val type = if (prepared == source) sourceType else MediaMetadataReader.guessMimeType(prepared)
            if (type.startsWith("image/")) {
                MediaMetadataReader.compute(prepared.readBytes(), type)
            } else {
                val size = dimension ?: videoDimension(prepared, type)
                MediaMetadata(hashOf(prepared), prepared.length(), type, size?.width, size?.height)
            }
        }

    private fun hashOf(file: File): String = file.inputStream().use { sha256StreamWithCount(it).first.toHexKey() }

    private fun warn(
        outcome: MetadataOutcome,
        file: File,
        type: String,
    ) {
        when (outcome) {
            // Nothing has left the machine yet, and a photo is not published with its GPS position by surprise.
            MetadataOutcome.FAILED -> {
                throw CliFailure("strip_failed", "could not remove the camera metadata of ${file.name}, so it was not uploaded; --keep-metadata sends it as it is")
            }

            MetadataOutcome.NOT_SUPPORTED -> {
                if (type.startsWith("image/") || type.startsWith("video/") || type.startsWith("audio/")) {
                    System.err.println("[upload] ${file.name} goes up as it is: only a JPEG's camera metadata can be removed, and this $type file may embed some (a location, a device)")
                }
            }

            else -> {}
        }
    }
}
