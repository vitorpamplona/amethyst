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
import com.vitorpamplona.amethyst.cli.CliJson
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.InputReader
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.forEachInput
import com.vitorpamplona.amethyst.commons.service.upload.BlossomAuth
import com.vitorpamplona.quartz.nip56Reports.ReportType
import com.vitorpamplona.quartz.nipB7Blossom.BlossomReport
import com.vitorpamplona.quartz.nipB7Blossom.BlossomServerUrl
import com.vitorpamplona.quartz.nipB7Blossom.BlossomUploadResult
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.IOException

/**
 * `amy blossom <upload|media|download|list|delete|check|mirror|report>`: Blossom blob storage
 * (nak's `blossom`, but fuller). Auth'd operations use the active account (BUD-01/02/04/05/09
 * kind:24242 events); reads are public, signed only when a server insists.
 *
 * Thin assembly only: all HTTP + auth live in commons (`BlossomClient`, `BlossomAuth`, `BlossomFanOut`,
 * `BlossomUploadMirror`) and quartz; the verbs with more to them are in [BlossomUploadCommand],
 * [BlossomDownloadCommand] and [BlossomMirrorCommand]. Auth tokens name the server they are for, so
 * they can't be replayed elsewhere (BUD-11).
 */
object BlossomCommands {
    private const val PARALLEL_CHECKS = 8

    val USAGE: String =
        """
        |Blossom blobs (NIP-B7 / BUD-01/02/04/05/09). HASH is a sha256, HASH.ext or a blob's URL:
        |  blossom upload [--server URL] FILE…          upload files as the apps do: to --server (default:
        |          [--mime-type M] [--mirror]            your first kind:10063 server), falling back through
        |                                                the rest of that list, checking what the server
        |                                                serves; --mirror then mirrors them to the others.
        |                                                FILE - is stdin. --server A,B sends the bytes to
        |                                                each of them, and to no other one.
        |  blossom media [--server URL] FILE…           the same through BUD-05 /media: the server may
        |          [--mime-type M] [--mirror]            optimize the media (transcode/strip).
        |  blossom download URL|HASH… [--server URL]    download blobs, checked against the hash in their
        |          [--out FILE|-] [--out-dir DIR]        name (a HASH needs --server); no argument: a list
        |                                                on stdin. --out - writes the bytes to stdout;
        |                                                --out-dir names each file by its hash.
        |  blossom list --server URL [USER]             list a user's blobs (defaults to self); with
        |                                                --jsonl, one descriptor per line
        |  blossom delete HASH… --server URL            delete blobs you own (no argument: from stdin)
        |  blossom check --server URL HASH…             HEAD-check blobs exist (fails if any missing)
        |  blossom mirror [--server URL[,URL]] SOURCE…  ask --server (default: every kind:10063 server
        |          (or --from URL [USER])                but the source's) to mirror blobs (BUD-04),
        |                                                downloading and re-uploading where /mirror is
        |                                                missing. SOURCE is a URL, a blob descriptor or a
        |                                                `blossom list` result (no argument: from stdin);
        |                                                --from mirrors all that a user has on a server.
        |  blossom report --server URL HASH             PUT a signed NIP-56 blob report (BUD-09);
        |          [--type T] [--comment C]              --type is a NIP-56 code (spam, illegal,
        |          [--uploader HEX]                      nudity, malware, …; default: other)
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "blossom",
            tail,
            "blossom <upload|media|download|list|delete|check|mirror|report>",
            help = USAGE,
            routes =
                mapOf(
                    "upload" to { rest -> BlossomUploadCommand.run(dataDir, rest, media = false) },
                    "media" to { rest -> BlossomUploadCommand.run(dataDir, rest, media = true) },
                    "download" to { rest -> BlossomDownloadCommand.run(dataDir, rest) },
                    "list" to { rest -> list(dataDir, rest) },
                    "delete" to { rest -> delete(dataDir, rest) },
                    "check" to { rest -> check(dataDir, rest) },
                    "mirror" to { rest -> BlossomMirrorCommand.run(dataDir, rest) },
                    "report" to { rest -> report(dataDir, rest) },
                ),
        )

    /**
     * `blossom check --server URL HASH…`: HEAD each blob; fail if any is missing (BUD-01). One result
     * for all of them, which is about the server: `found: false` with a `status` is its answer, and
     * with `unreachable` it gave none.
     */
    private suspend fun check(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val server = BlossomArgs.requireServer(args)
        val hashes =
            args
                .allPositionals(1, "blossom check --server URL HASH…")
                .flatMap { it.split(',') }
                .filter { it.isNotBlank() }
                .map(BlossomArgs::requireHash)
        args.rejectUnknown()
        if (hashes.isEmpty()) return Output.error("bad_args", "blossom check --server URL HASH…")

        Context.openOrAnonymous(dataDir).use { ctx ->
            val results =
                coroutineScope {
                    val slots = Semaphore(PARALLEL_CHECKS)
                    hashes.map { hash -> async { slots.withPermit { checkOne(ctx, server, hash) } } }.awaitAll()
                }
            val allFound = results.all { it["found"] == true }
            Output.emit(mapOf("server" to server, "all_found" to allFound, "results" to results))
            return if (allFound) 0 else 1
        }
    }

    private suspend fun checkOne(
        ctx: Context,
        server: String,
        hash: String,
    ): Map<String, Any?> =
        try {
            val answer = ctx.askSigned(hash, BlossomServerUrl.blob(server, hash)) { auth -> ctx.blossom.probe(hash, server, auth) }
            mapOf("sha256" to hash, "found" to answer.isSuccessful) + answer.fields()
        } catch (e: IOException) {
            mapOf("sha256" to hash, "found" to false, "unreachable" to true, "reason" to (e.message ?: e::class.simpleName))
        }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val server = BlossomArgs.requireServer(args)
        val user = args.positionalOrNull(0)
        args.rejectUnknown()

        // Someone else's list needs no account; one that can sign still does, since servers may ask for it.
        val open = if (user == null) Context.open(dataDir) else Context.openOrAnonymous(dataDir)
        open.use { ctx ->
            if (ctx.canSign) ctx.prepare()
            val pubkey = user?.let { ctx.requireUserHex(it) } ?: ctx.identity.pubKeyHex
            val auth = if (ctx.canSign) BlossomAuth.createListAuth("List blobs", ctx.signer, servers = listOf(server)) else null
            val blobs =
                try {
                    ctx.blossom.list(server, pubkey, auth)
                } catch (e: Exception) {
                    return blossomError(e, server)
                }
            if (Output.mode == Output.Mode.JSONL) {
                blobs.forEach { Output.bare(CliJson.encode(descriptor(it))) }
            } else {
                Output.emit(mapOf("server" to server, "pubkey" to pubkey, "count" to blobs.size, "blobs" to blobs.map(::descriptor)))
            }
            return 0
        }
    }

    /** A BUD-02 blob descriptor under its own names, so that it feeds `blossom mirror` and other tools as it is. */
    private fun descriptor(blob: BlossomUploadResult): Map<String, Any?> =
        mapOf(
            "url" to blob.url,
            "sha256" to blob.sha256,
            "size" to blob.size,
            "type" to blob.type,
            "uploaded" to blob.uploaded,
        ) +
            mapOf(
                "ox" to blob.ox,
                "magnet" to blob.magnet,
                "infohash" to blob.infohash,
                "ipfs" to blob.ipfs,
                "nip94" to blob.nip94,
            ).filterValues { it != null }

    private suspend fun delete(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val server = BlossomArgs.requireServer(args)
        val given = args.positionalCount
        val inputs = InputReader.lines(args, "sha256")
        // One typed hash that is none is refused before the account is opened.
        if (given == 1) args.positional.single().let { if (it != "-") BlossomArgs.requireHash(it) }
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            return forEachInput(inputs) { input ->
                val hash = BlossomArgs.requireHash(input)
                // One token per blob: a server must not take one `x` among several as leave to delete it.
                val auth = BlossomAuth.createDeleteAuth(hash, "Delete blob", ctx.signer, servers = listOf(server))
                try {
                    val answer = ctx.blossom.deleteAnswer(hash, server, auth)
                    Output.emit(mapOf("sha256" to hash, "server" to server, "deleted" to answer.isSuccessful) + answer.fields())
                    if (answer.isSuccessful) 0 else 1
                } catch (e: IOException) {
                    blossomError(e, server)
                }
            }
        }
    }

    /**
     * `blossom report --server URL HASH [--type T] [--comment C] [--uploader HEX]`: PUT a signed
     * NIP-56 (kind 1984) blob report to the server's /report endpoint (BUD-09). `--type` is a NIP-56
     * report code (spam, illegal, nudity, malware, …), defaulting to `other`.
     */
    private suspend fun report(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val server = BlossomArgs.requireServer(args)
        val hash = BlossomArgs.requireHash(args.positional(0, "sha256"))
        val type =
            args.flag("type")?.let { code ->
                ReportType.entries.firstOrNull { it.code.equals(code, ignoreCase = true) }
                    ?: return Output.error("bad_args", "unknown --type '$code' (use ${ReportType.entries.joinToString("|") { it.code }})")
            } ?: ReportType.OTHER
        val comment = args.flag("comment") ?: ""
        val uploader = args.flag("uploader")
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val event = ctx.signer.sign(BlossomReport.build(hash, type, uploader, comment))
            try {
                val answer = ctx.blossom.reportAnswer(server, event.toJson())
                Output.emit(mapOf("server" to server, "sha256" to hash, "type" to type.code, "reported" to answer.isSuccessful) + answer.fields())
                return if (answer.isSuccessful) 0 else 1
            } catch (e: IOException) {
                return blossomError(e, server)
            }
        }
    }
}
