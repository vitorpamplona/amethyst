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
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Input
import com.vitorpamplona.amethyst.cli.Inputs
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.Stdin
import com.vitorpamplona.amethyst.cli.forEachInput
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerName
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerType
import com.vitorpamplona.amethyst.commons.notices.UploadNotice
import com.vitorpamplona.amethyst.commons.service.http.HttpBody
import com.vitorpamplona.amethyst.commons.service.upload.BlossomAuth
import com.vitorpamplona.amethyst.commons.service.upload.BlossomBlob
import com.vitorpamplona.amethyst.commons.service.upload.BlossomDelivery
import com.vitorpamplona.amethyst.commons.service.upload.BlossomFanOut
import com.vitorpamplona.amethyst.commons.service.upload.BlossomUploadTokens
import com.vitorpamplona.amethyst.commons.service.upload.blossom.BlossomUploadMirror
import com.vitorpamplona.amethyst.commons.service.upload.blossomAuthority
import com.vitorpamplona.amethyst.commons.service.upload.file
import com.vitorpamplona.amethyst.commons.service.uploads.ServerUploader
import com.vitorpamplona.amethyst.commons.service.uploads.UploadAccount
import com.vitorpamplona.amethyst.commons.service.uploads.UploadBlob
import com.vitorpamplona.amethyst.commons.service.uploads.UploadError
import com.vitorpamplona.amethyst.commons.service.uploads.UploadOrchestrator
import com.vitorpamplona.amethyst.commons.service.uploads.UploadingState
import com.vitorpamplona.crypto.sha2.sha256StreamWithCount
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nipB7Blossom.BlossomServerUrl
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files

/**
 * `blossom upload|media FILE…`. With one server (or none named) each file goes up the way the apps
 * send one ([ServerUploader]): the chosen server, then the rest of the kind:10063 list, the served
 * file checked. With several named servers each gets the bytes directly ([BlossomFanOut]), and no
 * other server stands in for one that fails. The file goes up byte for byte.
 */
internal class BlossomUploadCommand private constructor(
    private val ctx: Context,
    private val verb: String,
    private val media: Boolean,
    private val servers: List<String>,
    private val listed: List<String>,
    private val mirror: Boolean,
    private val mimeType: String?,
) {
    /** A file ready to send, hashed. [name] is what the server and the error messages call it. */
    private class Ready(
        val file: File,
        val name: String,
        val hash: String,
        val size: Long,
        val type: String,
    )

    /** The token that covers the next files, signed for as many as one may name. */
    private val tokens = BlossomUploadTokens(ctx.signer, servers, "Upload files")
    private var batch: BlossomUploadTokens.Batch? = null
    private var batchHashes: Set<String> = emptySet()

    private suspend fun upload(ready: Ready): Int = if (servers.size > 1) toEach(ready) else asTheAppsDo(ready)

    private suspend fun asTheAppsDo(ready: Ready): Int {
        val chosen = servers.single()
        val account =
            object : UploadAccount {
                override val signer = ctx.signer
                override val offeredServers = listed.map { ServerName(it, it, ServerType.Blossom) }
                override val mirrorServers = listed
                override val optimizeMedia = media
                override val mirrorUploads = mirror
                override val mirrorScope: CoroutineScope? = null
            }
        var mirrored: List<BlossomUploadMirror.MirrorOutcome> = emptyList()
        var privateStatus: Int? = null
        val state =
            ServerUploader(blossomFor = { ctx.blossom }, contentDigest = true, onPrivateRead = { privateStatus = it }).upload(
                progress = UploadOrchestrator(),
                blob = UploadBlob(HttpBody.file(ready.file, ready.type), ready.hash, ready.name),
                server = ServerName(chosen, chosen, ServerType.Blossom),
                account = account,
                alt = ready.name,
                onMirror = { mirrored = it },
            )
        return when (state) {
            is UploadingState.Finished -> {
                val result = state.result as UploadOrchestrator.OrchestratorResult.ServerResult
                // After a fallback the file sits on another of the listed servers: name that one.
                val used =
                    result.notices.filterIsInstance<UploadNotice.UploadedToAnotherServer>().firstOrNull()?.let { notice ->
                        listed.firstOrNull { BlossomServerUrl.domain(it) == notice.usedServer } ?: notice.usedServer
                    } ?: chosen
                val notices =
                    result.notices.map { notice ->
                        when (notice) {
                            is UploadNotice.UploadedToAnotherServer -> mapOf("uploaded_to_another_server" to notice.usedServer, "chosen" to notice.chosenServer, "reason" to notice.reason)
                            else -> mapOf("notice" to notice.toString())
                        }
                    }
                Output.emit(
                    mapOf(
                        "url" to result.url,
                        "sha256" to result.fileHeader.hash,
                        "original_sha256" to ready.hash,
                        "size_bytes" to result.fileHeader.size,
                        "type" to (result.fileHeader.mimeType ?: ready.type),
                        "server" to used,
                        "notices" to notices + listOfNotNull(privateStatus?.let { mapOf("not_public" to used, "status" to it) }),
                    ) + mirrorFields(mirrored),
                )
                0
            }

            is UploadingState.Error -> {
                val code =
                    when (state.error) {
                        UploadError.BLOSSOM_PAYMENT_REQUIRED -> "payment_required"
                        UploadError.LOGIN_WITH_PRIVATE_KEY -> "read_only"
                        UploadError.SERVER_RETURNED_DIFFERENT_FILE -> "served_other_file"
                        else -> "upload_failed"
                    }
                Output.error(code, "blossom $verb of ${ready.name} to $chosen failed (${state.error}): ${state.params.joinToString()}")
            }
        }
    }

    private suspend fun toEach(ready: Ready): Int {
        val blob = BlossomBlob(ready.hash, ready.size, ready.type, HttpBody.file(ready.file, ready.type))
        val fanOut = BlossomFanOut { ctx.blossom }
        val deliveries =
            if (media) {
                fanOut.media(blob, servers, BlossomAuth.createMediaAuth(ready.hash, ready.size, "Upload ${ready.name}", ctx.signer, servers = servers))
            } else {
                fanOut.upload(blob, servers, tokens, batchFor(ready.hash))
            }
        val perServer = deliveries.map { it.fields(ready) }
        val held = deliveries.firstOrNull { it.stored != null }
        if (held == null) {
            val code = if (deliveries.all { it.status == 402 }) "payment_required" else "upload_failed"
            return Output.error(code, "blossom $verb: no server took ${ready.name}", mapOf("original_sha256" to ready.hash, "servers" to perServer))
        }
        val stored = held.stored!!
        val hash = stored.sha256?.lowercase() ?: ready.hash
        val url = stored.url ?: BlossomServerUrl.blob(held.server, hash)

        val taken = servers.map(::blossomAuthority).toSet()
        val others = if (mirror) listed.filter { blossomAuthority(it) !in taken }.distinct() else emptyList()
        val mirrored = BlossomUploadMirror.mirror(url, hash, stored.size ?: ready.size, stored.type ?: ready.type, others, ctx.signer) { ctx.blossom }

        val alsoStored = deliveries.filter { it.stored != null && it !== held }.map { it.server }
        val failed = deliveries.filter { it.stored == null }
        Output.emit(
            mapOf(
                "url" to url,
                "sha256" to hash,
                "original_sha256" to ready.hash,
                "size_bytes" to (stored.size ?: ready.size),
                "type" to (stored.type ?: ready.type),
                "server" to held.server,
                "servers" to perServer,
                "notices" to emptyList<Any>(),
                "mirrored" to alsoStored + mirrored.filter { it.error == null }.map { it.server },
                "mirror_failed" to
                    failed.map { mapOf("server" to it.server, "error" to it.error?.message, "status" to it.status).filterValues { v -> v != null } } +
                    mirrored.filter { it.error != null }.map { mapOf("server" to it.server, "error" to it.error) },
            ),
        )
        return if (failed.isEmpty()) 0 else 1
    }

    private fun BlossomDelivery.fields(ready: Ready): Map<String, Any?> {
        val blob = stored ?: return mapOf("server" to server, "stored" to false, "status" to status, "error" to error?.message).filterValues { it != null }
        val hash = blob.sha256?.lowercase() ?: ready.hash
        return mapOf("server" to server, "stored" to true, "url" to (blob.url ?: BlossomServerUrl.blob(server, hash)), "sha256" to hash)
    }

    private fun mirrorFields(outcomes: List<BlossomUploadMirror.MirrorOutcome>) =
        mapOf(
            "mirrored" to outcomes.filter { it.error == null }.map { it.server },
            "mirror_failed" to outcomes.filter { it.error != null }.map { mapOf("server" to it.server, "error" to it.error) },
        )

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

    /** The hash and size of [file], read once: a file that covers a token is not read again when its turn comes, unless it changed. */
    private suspend fun hashOnce(file: File): Hashed {
        hashed[file]?.takeIf { it.size == file.length() && it.modified == file.lastModified() }?.let { return it }
        val modified = file.lastModified()
        val (hash, size) = hashOf(file)
        return Hashed(hash, size, modified).also { hashed[file] = it }
    }

    private suspend fun batchFor(hash: String): BlossomUploadTokens.Batch {
        batch?.takeIf { hash in batchHashes }?.let { return it }
        // A regular file can be hashed ahead of its turn; stdin and pipes can't be read twice.
        val next =
            ahead.filter { it.isFile }.take(BlossomAuth.MAX_HASHES_PER_TOKEN - 1).mapNotNull { file ->
                try {
                    hashOnce(file).hash
                } catch (e: IOException) {
                    null.also { Log.d(TAG, "could not hash $file ahead", e) }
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
            val ready = if (spooled == null) hashOnce(file) else hashOf(file).let { (hash, size) -> Hashed(hash, size, 0) }
            val type = mimeType ?: (if (spooled == null) runCatching { Files.probeContentType(given.toPath()) }.getOrNull() else null) ?: UploadBlob.OCTET_STREAM
            return upload(Ready(file, name, ready.hash, ready.size, type))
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
            val mirror = args.bool("mirror")
            val mimeType = args.flag("mime-type")
            val paths = args.allPositionals(1, "blossom $verb FILE… (- for stdin)")
            args.rejectUnknown()

            // Before anything is sent: a typo in the last name must not leave half of them uploaded.
            if (paths.count { it == STDIN } > 1) return Output.error("bad_args", "stdin (-) can be uploaded once")
            if (STDIN in paths) Stdin.requirePiped("the bytes to upload")
            paths.filter { it != STDIN }.forEach { path ->
                val file = File(path)
                if (!file.exists()) return Output.error("bad_args", "no such file: $path")
                if (file.isDirectory) return Output.error("bad_args", "$path is a directory (nsite publish uploads one)")
            }

            Context.open(dataDir).use { ctx ->
                ctx.prepare()
                val listed = if (named.size > 1 && !mirror) emptyList() else ctx.accountBlossomServers()
                val servers = named.ifEmpty { listOfNotNull(listed.firstOrNull()) }
                if (servers.isEmpty()) return Output.error("no_servers", "blossom $verb: no --server given and no Blossom server in your kind:10063 list")
                val command = BlossomUploadCommand(ctx, verb, media, servers, listed, mirror, mimeType)
                var index = 0
                return forEachInput(Inputs("file", single = paths.size == 1, paths.map(Input::Value).asFlow())) { path -> command.send(path, paths.drop(++index)) }
            }
        }

        private suspend fun hashOf(file: File): Pair<String, Long> =
            withContext(Dispatchers.IO) {
                val (hash, size) = file.inputStream().use { sha256StreamWithCount(it) }
                hash.toHexKey() to size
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
