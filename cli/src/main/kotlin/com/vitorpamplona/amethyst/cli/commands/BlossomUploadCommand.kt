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
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Input
import com.vitorpamplona.amethyst.cli.Inputs
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.Stdin
import com.vitorpamplona.amethyst.cli.forEachInput
import com.vitorpamplona.amethyst.commons.service.http.HttpBody
import com.vitorpamplona.amethyst.commons.service.upload.BlossomAuth
import com.vitorpamplona.amethyst.commons.service.upload.BlossomBlob
import com.vitorpamplona.amethyst.commons.service.upload.BlossomDelivery
import com.vitorpamplona.amethyst.commons.service.upload.BlossomFanOut
import com.vitorpamplona.amethyst.commons.service.upload.BlossomUploadTokens
import com.vitorpamplona.amethyst.commons.service.upload.FileHeader
import com.vitorpamplona.amethyst.commons.service.upload.MetadataStripping
import com.vitorpamplona.amethyst.commons.service.upload.StrippingFailedException
import com.vitorpamplona.amethyst.commons.service.upload.blossom.BlossomUploadMirror
import com.vitorpamplona.amethyst.commons.service.upload.blossomAuthority
import com.vitorpamplona.amethyst.commons.service.upload.file
import com.vitorpamplona.amethyst.commons.service.upload.previewHashes
import com.vitorpamplona.quartz.nip94FileMetadata.tags.DimensionTag
import com.vitorpamplona.quartz.nipB7Blossom.BlossomServerUrl
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files

/**
 * `blossom upload|media FILE…`. Each file is made ready by [MediaUploads]: its metadata removed unless
 * `--keep-metadata`, re-encoded with `--quality`. With one server (or none named) it goes up the way
 * the apps send one: the chosen server, then the rest of the kind:10063 list, the served file checked.
 * With several named servers each gets the bytes directly ([BlossomFanOut]), and no other server
 * stands in for one that fails.
 */
internal class BlossomUploadCommand private constructor(
    private val ctx: Context,
    private val verb: String,
    private val options: MediaUploads.Options,
    private val servers: List<String>,
    private val listed: List<String>,
    private val alt: String?,
    private val dimension: DimensionTag?,
) {
    /** The token that covers the next files, signed for as many as one may name. */
    private val tokens = BlossomUploadTokens(ctx.signer, servers, "Upload files")
    private var batch: BlossomUploadTokens.Batch? = null
    private var batchHashes: Set<String> = emptySet()

    private suspend fun upload(ready: MediaUploads.Ready): Int {
        if (servers.size > 1) return toEach(ready)
        Output.emit(MediaUploads.upload(ctx, ready, options, alt ?: ready.name, servers = listed).fields(alt))
        return 0
    }

    private suspend fun toEach(ready: MediaUploads.Ready): Int {
        val sent = ready.metadata
        val blob = BlossomBlob(sent.sha256, sent.size, sent.mimeType, HttpBody.file(ready.file, sent.mimeType))
        val fanOut = BlossomFanOut { ctx.blossom }
        val deliveries =
            if (options.optimize) {
                fanOut.media(blob, servers, BlossomAuth.createMediaAuth(sent.sha256, sent.size, "Upload ${ready.name}", ctx.signer, servers = servers))
            } else {
                fanOut.upload(blob, servers, tokens, batchFor(sent.sha256))
            }
        val perServer = deliveries.map { it.fields(sent.sha256) }
        val held = deliveries.firstOrNull { it.stored != null }
        if (held == null) {
            val code = if (deliveries.all { it.status == 402 }) "payment_required" else "upload_failed"
            return Output.error(code, "blossom $verb: no server took ${ready.name}", mapOf("original_sha256" to ready.fileHash, "servers" to perServer))
        }
        val stored = held.stored!!
        val hash = stored.sha256?.lowercase() ?: sent.sha256
        val url = stored.url ?: BlossomServerUrl.blob(held.server, hash)
        val size = stored.size ?: sent.size
        val type = stored.type ?: sent.mimeType

        val taken = servers.map(::blossomAuthority).toSet()
        val others = if (options.mirror) listed.filter { blossomAuthority(it) !in taken }.distinct() else emptyList()
        val mirrored = BlossomUploadMirror.mirror(url, hash, size, type, others, ctx.signer) { ctx.blossom }

        // A server that changed the picture (`/media`) holds one these hashes and dimensions don't describe.
        val previews = if (hash == sent.sha256) sent.previewHashes() else null
        val uploaded =
            MediaUploads.Uploaded(
                url = url,
                header = FileHeader(type, hash, size.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), previews?.dim, previews?.blurhash, previews?.thumbhash),
                sentHash = sent.sha256,
                fileHash = ready.fileHash,
                mimeType = type,
                server = held.server,
                metadata = ready.outcome,
                reencoded = ready.reencoded,
                notices = emptyList(),
                mirrored = mirrored,
            )
        val alsoStored = deliveries.filter { it.stored != null && it !== held }.map { it.server }
        val failed = deliveries.filter { it.stored == null }
        Output.emit(
            uploaded.fields(alt) +
                mapOf(
                    "size_bytes" to size,
                    "servers" to perServer,
                    "mirrored" to alsoStored + mirrored.filter { it.error == null }.map { it.server },
                    "mirror_failed" to
                        failed.map { mapOf("server" to it.server, "error" to it.error?.message, "status" to it.status).filterValues { v -> v != null } } +
                        mirrored.filter { it.error != null }.map { mapOf("server" to it.server, "error" to it.error) },
                ),
        )
        return if (failed.isEmpty()) 0 else 1
    }

    private fun BlossomDelivery.fields(sentHash: String): Map<String, Any?> {
        val blob = stored ?: return mapOf("server" to server, "stored" to false, "status" to status, "error" to error?.message).filterValues { it != null }
        val hash = blob.sha256?.lowercase() ?: sentHash
        return mapOf("server" to server, "stored" to true, "url" to (blob.url ?: BlossomServerUrl.blob(server, hash)), "sha256" to hash)
    }

    // ── What to send ─────────────────────────────────────────────────────

    /** The files still to come, so that a token can cover several of them. */
    private var ahead: List<File> = emptyList()

    /** What a file hashed to ahead of its turn, and what it looked like then. */
    private class Hashed(
        val hash: String,
        val size: Long,
        val modified: Long,
    )

    private val hashed = HashMap<File, Hashed>()

    /** The hash of [file], read once: a file that covers a token is not read again when its turn comes, unless it changed. */
    private suspend fun hashOnce(file: File): String {
        hashed[file]?.takeIf { it.size == file.length() && it.modified == file.lastModified() }?.let { return it.hash }
        val size = file.length()
        val modified = file.lastModified()
        return MediaUploads.hashOf(file).also { hashed[file] = Hashed(it, size, modified) }
    }

    /**
     * The hash [file] will go up under, or null when it takes the real work to know: a re-encode, or a
     * video or a sound cleaned by ffmpeg. A wrong guess costs one signature, since its turn checks again.
     */
    private suspend fun hashAhead(file: File): String? {
        val type = options.mimeType ?: MediaUploads.mimeTypeOf(file)
        if (options.quality != null) return null
        if (!options.keepMetadata && (type.startsWith("video/") || type.startsWith("audio/"))) return null
        return MetadataStripping.withStripped(file, type, options.keepMetadata) { hashOnce(it.file) }
    }

    private suspend fun batchFor(hash: String): BlossomUploadTokens.Batch {
        batch?.takeIf { hash in batchHashes }?.let { return it }
        // A regular file can be hashed ahead of its turn; stdin and pipes can't be read twice.
        val next =
            ahead.filter { it.isFile }.take(BlossomAuth.MAX_HASHES_PER_TOKEN - 1).mapNotNull { file ->
                try {
                    hashAhead(file)
                } catch (e: IOException) {
                    null.also { Log.d(TAG, "could not hash $file ahead", e) }
                } catch (e: StrippingFailedException) {
                    null.also { Log.d(TAG, "could not clean $file ahead", e) }
                }
            }
        val hashes = (listOf(hash) + next).distinct()
        return tokens.batch(hashes).also {
            batch = it
            batchHashes = hashes.toSet()
        }
    }

    private suspend fun send(
        path: String,
        later: List<String>,
    ): Int {
        ahead = later.map(::File)
        val fromStdin = path == STDIN
        val given = File(path)
        val spooled = if (fromStdin || !given.isFile) spool(if (fromStdin) Stdin.bytes() else given.inputStream()) else null
        try {
            val file = spooled ?: given
            val name = if (fromStdin) "stdin" else given.name
            if (fromStdin && file.length() == 0L) return Output.error("bad_args", "stdin was empty: nothing to upload")
            return MediaUploads.withReady(file, options, name, dimension, ::hashOnce) { upload(it) }
        } catch (e: CliFailure) {
            return Output.error(e.code, e.message)
        } finally {
            if (spooled != null && !spooled.delete()) Log.w(TAG) { "could not delete $spooled" }
        }
    }

    companion object {
        private const val TAG = "BlossomUploadCommand"
        private const val STDIN = "-"

        suspend fun run(
            dataDir: DataDir,
            rest: Array<String>,
            media: Boolean,
        ): Int {
            val args = Args(rest)
            val verb = if (media) "media" else "upload"
            val named = BlossomArgs.servers(args)
            val options = MediaUploads.options(args, optimize = media, storeOnly = true, server = named.singleOrNull())
            val alt = args.flag("alt")
            val dimension = MediaUploads.dimension(args)
            val paths = args.allPositionals(1, "blossom $verb FILE… (- for stdin)")
            args.rejectUnknown()

            // Before anything is sent: a typo in the last name must not leave half of them uploaded.
            if (paths.size > 1 && (alt != null || dimension != null)) return Output.error("bad_args", "--alt and --dim describe one file: upload the ${paths.size} files one by one")
            if (paths.count { it == STDIN } > 1) return Output.error("bad_args", "stdin (-) can be uploaded once")
            if (STDIN in paths) Stdin.requirePiped("the bytes to upload")
            paths.filter { it != STDIN }.forEach { path ->
                val file = File(path)
                if (!file.exists()) return Output.error("bad_args", "no such file: $path")
                if (file.isDirectory) return Output.error("bad_args", "$path is a directory (nsite publish uploads one)")
            }

            Context.open(dataDir).use { ctx ->
                ctx.prepare()
                val listed = if (named.size > 1 && !options.mirror) emptyList() else ctx.accountBlossomServers()
                val servers = named.ifEmpty { listOfNotNull(listed.firstOrNull()) }
                if (servers.isEmpty()) return Output.error("no_servers", "blossom $verb: no --server given and no Blossom server in your kind:10063 list (see `amy blossom servers add`)")
                val command = BlossomUploadCommand(ctx, verb, options, servers, listed, alt, dimension)
                var index = 0
                return forEachInput(Inputs("file", single = paths.size == 1, paths.map(Input::Value).asFlow())) { path -> command.send(path, paths.drop(++index)) }
            }
        }

        /** [source] in a file only this user can read: an upload reads its body more than once. */
        private suspend fun spool(source: InputStream): File =
            withContext(Dispatchers.IO) {
                val file = Files.createTempFile("amy-upload", null).toFile()
                file.deleteOnExit()
                file.outputStream().use { out -> source.copyTo(out) }
                file
            }
    }
}
